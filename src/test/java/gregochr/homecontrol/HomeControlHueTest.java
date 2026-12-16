package gregochr.homecontrol;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client's own behaviour on answers the pact does not cover, against a hue-service stand-in on loopback. The
 * pact ({@link HueServicePactTest}) proves the calls themselves.
 */
@DisplayName("HomeControlHue")
public class HomeControlHueTest {

    /** One canned answer, and what the stand-in saw. */
    private record Answer(int status, String contentType, String body) {
    }

    private HttpServer server;
    private volatile Answer answer = new Answer(200, "application/json", "{}");
    private final List<String> seen = new CopyOnWriteArrayList<>();
    /** Answers to give before falling back to {@link #answer}, one per request. */
    private final ConcurrentLinkedQueue<Answer> script = new ConcurrentLinkedQueue<>();
    private volatile String retryAfter;
    /** The pauses the client asked for before a retry; the tests never really sleep. */
    private final List<Long> pauses = new CopyOnWriteArrayList<>();
    /** A socket that accepts connections in the kernel but never answers: a hung service. */
    private ServerSocket hung;

    @BeforeEach
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seen.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " client="
                    + exchange.getRequestHeaders().getFirst("X-Client-Id") + " prefer="
                    + exchange.getRequestHeaders().getFirst("Prefer"));
            Answer now = script.isEmpty() ? answer : script.poll();
            byte[] body = now.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", now.contentType());
            if (retryAfter != null) {
                exchange.getResponseHeaders().add("Retry-After", retryAfter);
            }
            exchange.sendResponseHeaders(now.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        server.stop(0);
        if (hung != null) {
            hung.close();
        }
    }

    /** A client with a short read timeout and a sleeper that only records the pause. */
    private HomeControlHue fastClient(String url) {
        return new HomeControlHue(url, Duration.ofMillis(300), pauses::add);
    }

    private void scripted(Answer... answers) {
        script.addAll(List.of(answers));
    }

    private static Answer problem(int status, String slug) {
        return new Answer(status, "application/problem+json", "{\"type\":\"urn:home-control:problem:" + slug + "\"}");
    }

    private String hungUrl() throws IOException {
        hung = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        return "http://127.0.0.1:" + hung.getLocalPort();
    }

    private HomeControlHue client() {
        return new HomeControlHue("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private void answering(int status, String body) {
        answer = new Answer(status, "application/json", body);
    }

    @DisplayName("Every call names cinelight, and a command asks to wait up to ten seconds")
    @Test
    public void callsCarryTheClientIdAndWait() {
        client().recallScene("lounge_film", 10_000);
        client().bridgeStatus();

        assertEquals(List.of("POST /v1/scenes/lounge_film/recall client=cinelight prefer=wait=10",
                "GET /v1/state client=cinelight prefer=null"), seen);
    }

    @DisplayName("The base URL is the one given")
    @Test
    public void baseUrl() {
        assertEquals("http://127.0.0.1:" + server.getAddress().getPort(), client().baseUrl());
    }

    @DisplayName("A 202, a command still running when the wait ran out, counts as accepted")
    @Test
    public void acceptedStillRunning() {
        answering(202, "{\"commandId\":\"x\",\"status\":\"queued\"}");

        assertEquals(HueResult.success(202), client().snapshot("rooms/lounge"));
    }

    @DisplayName("A problem answer gives its status, the problem's last segment and its reason")
    @Test
    public void problemAnswer() {
        answer = new Answer(409, "application/problem+json",
                "{\"type\":\"urn:home-control:problem:conflict\",\"reason\":\"no-snapshot\"}");

        HueResult result = client().restore("rooms/lounge", 1, 2);

        assertEquals(HueResult.failure(409, "conflict", "no-snapshot"), result);
        assertTrue(result.isNoSnapshot());
        assertFalse(result.ok());
    }

    @DisplayName("A failure whose body is not a problem still reports its status")
    @Test
    public void unparseableProblem() {
        answer = new Answer(502, "text/html", "<html>bad gateway</html>");

        assertEquals(HueResult.failure(502, null, null), client().recallScene("lounge_film", 10_000));
    }

    @DisplayName("A problem type that is not one of home-control's has no slug")
    @Test
    public void foreignProblemType() {
        answer = new Answer(500, "application/problem+json", "{\"type\":\"about:blank\"}");

        assertEquals(HueResult.failure(500, null, null), client().recallScene("lounge_film", 10_000));
    }

    @DisplayName("A service that never answers is unreachable once the read times out, for commands and reads alike")
    @Test
    public void unreachableService() throws IOException {
        HomeControlHue client = fastClient(hungUrl());
        long started = System.nanoTime();

        assertEquals(HueResult.unreachable(), client.recallScene("lounge_film", 10_000));
        assertEquals(Optional.empty(), client.catalogue());
        assertEquals(Optional.empty(), client.activeScene("rooms/lounge"));
        assertEquals(Optional.empty(), client.bridgeStatus());

        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(30)) < 0);
        assertEquals(List.of(), pauses);
    }

    @DisplayName("A hung command gives up at the read timeout, with no retry, and a hung snapshot too")
    @Test
    public void hungServiceTimesOutWithinTheReadTimeout() throws IOException {
        HomeControlHue client = fastClient(hungUrl());
        long started = System.nanoTime();

        assertEquals(HueResult.unreachable(), client.snapshot("rooms/lounge"));
        assertEquals(HueResult.unreachable(), client.restore("rooms/lounge", 1, 2));

        // Two timeouts of 300 ms each; the bound is generous so a slow machine cannot fail it.
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(10)) < 0);
        assertEquals(List.of(), pauses);
    }

    @DisplayName("A recall answered 409 stale is retried once after a short pause, and the retry's answer is used")
    @Test
    public void staleIsRetriedOnce() {
        scripted(problem(409, "stale"), new Answer(200, "application/json", "{}"));

        HueResult result = fastClient(url()).recallScene("lounge_film", 10_000);

        assertEquals(HueResult.success(200), result);
        assertEquals(2, seen.size());
        assertEquals(List.of(250L), pauses);
    }

    @DisplayName("A second 409 stale is not retried again")
    @Test
    public void staleTwiceGivesUp() {
        scripted(problem(409, "stale"), problem(409, "stale"), new Answer(200, "application/json", "{}"));

        HueResult result = fastClient(url()).recallScene("lounge_film", 10_000);

        assertEquals(HueResult.failure(409, "stale", null), result);
        assertEquals(2, seen.size());
        assertEquals(List.of(250L), pauses);
    }

    @DisplayName("A restore is retried too, and a 429 queue-full waits for the Retry-After seconds")
    @Test
    public void queueFullHonoursRetryAfter() {
        retryAfter = "2";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));

        HueResult result = fastClient(url()).restore("rooms/lounge", 1, 2);

        assertEquals(HueResult.success(200), result);
        assertEquals(List.of(2000L), pauses);
    }

    @DisplayName("A Retry-After beyond five seconds is cut to five, and one that is missing, negative or not a number "
            + "waits one second")
    @Test
    public void retryAfterIsBounded() {
        retryAfter = "99";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        retryAfter = null;
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        retryAfter = "-3";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        retryAfter = "soon";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        retryAfter = "99999999999999999999";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        retryAfter = "9223372036854775807";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));
        fastClient(url()).recallScene("lounge_film", 10_000);

        assertEquals(List.of(5000L, 1000L, 1000L, 1000L, 1000L, 1000L), pauses);
    }

    @DisplayName("A snapshot is never retried, and neither is a conflict or another 429")
    @Test
    public void onlyRecallAndRestoreRetryOnlyStaleAndQueueFull() {
        scripted(problem(409, "stale"));
        assertEquals(HueResult.failure(409, "stale", null), fastClient(url()).snapshot("rooms/lounge"));

        scripted(problem(409, "conflict"));
        assertEquals(HueResult.failure(409, "conflict", null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(problem(429, "rate-limited"));
        assertEquals(HueResult.failure(429, "rate-limited", null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(problem(503, "stale"));
        assertEquals(HueResult.failure(503, "stale", null), fastClient(url()).recallScene("lounge_film", 1));

        assertEquals(4, seen.size());
        assertEquals(List.of(), pauses);
    }

    @DisplayName("A Retry-After of zero seconds retries at once, not after the default")
    @Test
    public void retryAfterZero() {
        retryAfter = "0";
        scripted(problem(429, "queue-full"), new Answer(200, "application/json", "{}"));

        fastClient(url()).recallScene("lounge_film", 10_000);

        assertEquals(List.of(0L), pauses);
    }

    @DisplayName("A queue-full on a status other than 429, and a stale on one other than 409, are not retried")
    @Test
    public void problemAndStatusMustMatch() {
        scripted(problem(409, "queue-full"));
        assertEquals(HueResult.failure(409, "queue-full", null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(problem(503, "queue-full"));
        assertEquals(HueResult.failure(503, "queue-full", null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(problem(429, "stale"));
        assertEquals(HueResult.failure(429, "stale", null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(new Answer(409, "application/json", "{}"));
        assertEquals(HueResult.failure(409, null, null), fastClient(url()).recallScene("lounge_film", 1));

        scripted(new Answer(429, "application/json", "{}"));
        assertEquals(HueResult.failure(429, null, null), fastClient(url()).recallScene("lounge_film", 1));

        assertEquals(5, seen.size());
        assertEquals(List.of(), pauses);
    }

    @DisplayName("An interrupted pause gives up on the retry, keeps the first answer and keeps the interrupt")
    @Test
    public void interruptedRetry() {
        scripted(problem(409, "stale"), new Answer(200, "application/json", "{}"));
        HomeControlHue client = new HomeControlHue(url(), Duration.ofSeconds(5), millis -> {
            throw new InterruptedException("stop");
        });

        HueResult result = client.recallScene("lounge_film", 10_000);

        assertTrue(Thread.interrupted());
        assertEquals(HueResult.failure(409, "stale", null), result);
        assertEquals(1, seen.size());
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @DisplayName("A read that answers an error or a body that is not JSON is an empty read")
    @Test
    public void unreadableState() {
        answering(503, "{\"type\":\"urn:home-control:problem:device-offline\"}");
        assertEquals(Optional.empty(), client().bridgeStatus());

        answering(200, "not json");
        assertEquals(Optional.empty(), client().bridgeStatus());
    }

    @DisplayName("A group's active scene is its key, an empty string when none is active or the member is null")
    @Test
    public void activeScene() {
        answering(200, "{\"resources\":{\"rooms/lounge\":{\"reported\":{\"activeScene\":\"lounge_film\"}},"
                + "\"rooms/den\":{\"reported\":{\"activeScene\":null}},\"rooms/hall\":{\"reported\":{}}}}");

        assertEquals(Optional.of("lounge_film"), client().activeScene("rooms/lounge"));
        assertEquals(Optional.of(""), client().activeScene("rooms/den"));
        assertEquals(Optional.of(""), client().activeScene("rooms/hall"));
        assertEquals(Optional.empty(), client().activeScene("rooms/missing"));
    }

    @DisplayName("The bridge status reads online, id and keyRejected, with null for an id it does not have yet")
    @Test
    public void bridgeStatus() {
        answering(200, "{\"resources\":{\"bridge/home\":{\"reported\":{\"online\":false,\"id\":null,"
                + "\"keyRejected\":true}}}}");

        assertEquals(new BridgeStatus(false, null, true), client().bridgeStatus().orElseThrow());
    }

    @DisplayName("A state with no bridge/home is an empty read")
    @Test
    public void noBridgeHome() {
        answering(200, "{\"resources\":{}}");

        assertEquals(Optional.empty(), client().bridgeStatus());
    }

    @DisplayName("The catalogue gives rooms, zones and scenes, with a null level when a scene has none")
    @Test
    public void catalogue() {
        answering(200, "{\"rooms\":[{\"key\":\"lounge\",\"name\":\"Lounge\"}],"
                + "\"zones\":[{\"key\":\"guest_room\",\"name\":\"Guest room\"}],"
                + "\"scenes\":[{\"key\":\"lounge_film\",\"name\":\"Film\",\"group\":\"rooms/lounge\",\"level\":22.5},"
                + "{\"key\":\"lounge_off\",\"name\":\"Off\",\"group\":\"rooms/lounge\",\"level\":null}]}");

        assertEquals(new HueCatalogue(List.of(new HueCatalogue.Group("lounge", "Lounge")),
                List.of(new HueCatalogue.Group("guest_room", "Guest room")),
                List.of(new HueCatalogue.Scene("lounge_film", "Film", "rooms/lounge", 22.5),
                        new HueCatalogue.Scene("lounge_off", "Off", "rooms/lounge", null))),
                client().catalogue().orElseThrow());
    }

    @DisplayName("A catalogue answered before the service has read the bridge (503) is an empty read")
    @Test
    public void catalogueNotReady() {
        answering(503, "{\"type\":\"urn:home-control:problem:device-offline\"}");

        assertEquals(Optional.empty(), client().catalogue());
    }
}
