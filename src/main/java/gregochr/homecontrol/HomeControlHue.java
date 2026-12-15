package gregochr.homecontrol;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CineLight's client for hue-service's {@code /v1} API (docs/API.md in home-control). It sends only the calls
 * CineLight needs, with {@code X-Client-Id: cinelight}, and never throws: every failure is a {@link HueResult} or an
 * empty read, so a lighting fault can never fail the Plex webhook.
 */
@Component
public class HomeControlHue {
    private static final Logger LOGGER = LogManager.getLogger(HomeControlHue.class);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String CLIENT_ID = "cinelight";
    private static final String PROBLEM_PREFIX = "urn:home-control:problem:";
    /** Longest the service holds a {@code Prefer: wait}, in seconds. */
    private static final int WAIT_SECONDS = 10;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    /** The wait plus a margin, so a held request is answered before the read times out. */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(WAIT_SECONDS + 5);

    private final RestClient client;
    private final String baseUrl;

    public HomeControlHue(@Value("${hue.service-url:http://127.0.0.1:8782}") String baseUrl) {
        this.baseUrl = baseUrl;
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(READ_TIMEOUT);
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("X-Client-Id", CLIENT_ID)
                .build();
    }

    /** The service's base URL, for the status screen. */
    public String baseUrl() {
        return baseUrl;
    }

    /**
     * Recalls a scene and waits for the outcome.
     *
     * @param sceneKey     the scene's key
     * @param transitionMs the fade into the scene
     * @return the result
     */
    public HueResult recallScene(String sceneKey, int transitionMs) {
        return post("/v1/scenes/" + sceneKey + "/recall", Map.of("transitionMs", transitionMs));
    }

    /**
     * Snapshots a room or zone and waits for the outcome.
     *
     * @param group the group's path, such as {@code rooms/lounge}
     * @return the result
     */
    public HueResult snapshot(String group) {
        return post("/v1/" + group + "/snapshot", null);
    }

    /**
     * Fades a group back to its snapshot over what is left of the film, and waits for the outcome.
     *
     * @param group      the group's path
     * @param positionMs the playback position in ms
     * @param durationMs the length in ms
     * @return the result
     */
    public HueResult restore(String group, long positionMs, long durationMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("positionMs", positionMs);
        body.put("durationMs", durationMs);
        return post("/v1/" + group + "/snapshot/restore", body);
    }

    /** The service's catalogue, or empty when it cannot be read. */
    public Optional<HueCatalogue> catalogue() {
        return read("/v1/catalogue").map(HomeControlHue::parseCatalogue);
    }

    /**
     * The key of the scene active in a group.
     *
     * @param group the group's path, such as {@code rooms/lounge}
     * @return empty when the state cannot be read or has no such group; otherwise the key, or an empty string when
     *         no scene is active
     */
    public Optional<String> activeScene(String group) {
        return resource("/v1/state", group)
                .map(node -> text(node.path("reported").path("activeScene"), ""));
    }

    /** The service's own status ({@code bridge/home}), or empty when the state cannot be read. */
    public Optional<BridgeStatus> bridgeStatus() {
        return resource("/v1/state", "bridge/home")
                .map(node -> node.path("reported"))
                .map(reported -> new BridgeStatus(reported.path("online").asBoolean(false),
                        text(reported.path("id"), null), reported.path("keyRejected").asBoolean(false)));
    }

    /** A string member's value, or the fallback for a missing, null or non-string member. */
    private static String text(JsonNode node, String fallback) {
        return node.isString() ? node.asString() : fallback;
    }

    private Optional<JsonNode> resource(String path, String resource) {
        return read(path).map(state -> state.path("resources").path(resource))
                .filter(node -> !node.isMissingNode());
    }

    private HueResult post(String path, Map<String, Object> body) {
        try {
            RestClient.RequestBodySpec spec = client.post().uri(path).header("Prefer", "wait=" + WAIT_SECONDS);
            if (body != null) {
                spec.contentType(MediaType.APPLICATION_JSON).body(body);
            }
            return spec.exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (response.getStatusCode().is2xxSuccessful()) {
                    return HueResult.success(status);
                }
                return problem(status, new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8));
            });
        } catch (RestClientException e) {
            LOGGER.warn("[ hue-service unreachable for POST {}: {} ]", path, e.getMessage());
            return HueResult.unreachable();
        }
    }

    private static HueResult problem(int status, String body) {
        try {
            JsonNode node = MAPPER.readTree(body);
            String type = text(node.path("type"), "");
            String slug = type.startsWith(PROBLEM_PREFIX) ? type.substring(PROBLEM_PREFIX.length()) : null;
            return HueResult.failure(status, slug, text(node.path("reason"), null));
        } catch (JacksonException e) {
            return HueResult.failure(status, null, null);
        }
    }

    private Optional<JsonNode> read(String path) {
        try {
            String body = client.get().uri(path).header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .retrieve().body(String.class);
            return Optional.ofNullable(body).map(MAPPER::readTree);
        } catch (RestClientException | JacksonException e) {
            LOGGER.warn("[ hue-service read of {} failed: {} ]", path, e.getMessage());
            return Optional.empty();
        }
    }

    private static HueCatalogue parseCatalogue(JsonNode root) {
        return new HueCatalogue(groups(root.path("rooms")), groups(root.path("zones")), scenes(root.path("scenes")));
    }

    private static List<HueCatalogue.Group> groups(JsonNode array) {
        List<HueCatalogue.Group> groups = new ArrayList<>();
        for (JsonNode node : array) {
            groups.add(new HueCatalogue.Group(text(node.path("key"), ""), text(node.path("name"), "")));
        }
        return groups;
    }

    private static List<HueCatalogue.Scene> scenes(JsonNode array) {
        List<HueCatalogue.Scene> scenes = new ArrayList<>();
        for (JsonNode node : array) {
            JsonNode level = node.path("level");
            scenes.add(new HueCatalogue.Scene(text(node.path("key"), ""), text(node.path("name"), ""),
                    text(node.path("group"), ""), level.isNumber() ? level.asDouble() : null));
        }
        return scenes;
    }
}
