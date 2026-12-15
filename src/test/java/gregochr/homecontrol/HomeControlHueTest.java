package gregochr.homecontrol;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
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

    @BeforeEach
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            seen.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " client="
                    + exchange.getRequestHeaders().getFirst("X-Client-Id") + " prefer="
                    + exchange.getRequestHeaders().getFirst("Prefer"));
            byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", answer.contentType());
            exchange.sendResponseHeaders(answer.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    public void stopServer() {
        server.stop(0);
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

    @DisplayName("A service that cannot be reached is reported, not thrown")
    @Test
    public void unreachableService() {
        int port = server.getAddress().getPort();
        server.stop(0);

        HomeControlHue client = new HomeControlHue("http://127.0.0.1:" + port);

        assertEquals(HueResult.unreachable(), client.recallScene("lounge_film", 10_000));
        assertEquals(Optional.empty(), client.catalogue());
        assertEquals(Optional.empty(), client.activeScene("rooms/lounge"));
        assertEquals(Optional.empty(), client.bridgeStatus());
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
