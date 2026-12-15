package gregochr.homecontrol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import au.com.dius.pact.consumer.MockServer;
import au.com.dius.pact.consumer.dsl.DslPart;
import au.com.dius.pact.consumer.dsl.LambdaDsl;
import au.com.dius.pact.consumer.dsl.PactDslResponse;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.MockServerConfig;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * What CineLight sends to and reads from hue-service. The one test writes {@code target/pacts/cinelight-hue-service
 * .json} through Pact's mock server and makes every call through {@link HomeControlHue}, the client the app uses;
 * home-control commits the file under {@code pacts/external} and its hue-service verifies it against the running
 * service.
 */
@Tag("pact")
@ExtendWith(PactConsumerTestExt.class)
class HueServicePactTest {

    static final String PROVIDER = "hue-service";
    static final String CONSUMER = "cinelight";

    private static final String GROUP = "rooms/lounge";
    private static final String START = "lounge_scene_1";
    private static final String STOP = "lounge_scene_2";
    private static final String BRIDGE_ANSWERS = "room lounge is on the bridge and the bridge answers commands";
    private static final String JSON_ID = "[0-9a-f]{16}";
    private static final String EXAMPLE_ID = "0123456789abcdef";
    private static final Map<String, String> CLIENT = Map.of("X-Client-Id", CONSUMER);
    private static final Map<String, String> CLIENT_WAITING = Map.of("X-Client-Id", CONSUMER, "Prefer", "wait=10");
    private static final Map<String, String> CLIENT_WAITING_WITH_BODY = Map.of("X-Client-Id", CONSUMER,
            "Prefer", "wait=10", "Content-Type", "application/json");
    private static final String PROBLEM_JSON = "application/problem\\+json.*";

    @Pact(consumer = CONSUMER, provider = PROVIDER)
    V4Pact cineLightPact(PactDslWithProvider builder) {
        PactDslResponse catalogue = builder.given("the bridge's catalogue is known")
                .uponReceiving("a read of the catalogue")
                .method("GET").path("/v1/catalogue").headers(CLIENT)
                .willRespondWith().status(200).body(catalogueBody());
        PactDslResponse state = catalogue.given("room lounge shows scene " + START + " and the bridge is online")
                .uponReceiving("a read of the state of the room and the bridge")
                .method("GET").path("/v1/state").headers(CLIENT)
                .willRespondWith().status(200).body(stateBody());
        PactDslResponse recalls = recall(recall(state, "a recall of the start scene", START, 200),
                "a recall of the stop scene", STOP, 200);
        PactDslResponse snapshot = recalls.given(BRIDGE_ANSWERS)
                .uponReceiving("a snapshot of the room")
                .method("POST").path("/v1/" + GROUP + "/snapshot").headers(CLIENT_WAITING)
                .willRespondWith().status(200).body(succeeded());
        PactDslResponse restore = snapshot.given("room lounge has a snapshot")
                .uponReceiving("a restore over what is left of the film")
                .method("POST").path("/v1/" + GROUP + "/snapshot/restore").headers(CLIENT_WAITING_WITH_BODY)
                .body(restoreBody(6_624_000L)).willRespondWith().status(200).body(succeeded());
        PactDslResponse noSnapshot = restore.given("room lounge has no snapshot")
                .uponReceiving("a restore when there is no snapshot")
                .method("POST").path("/v1/" + GROUP + "/snapshot/restore").headers(CLIENT_WAITING_WITH_BODY)
                .body(restoreBody(7_000_000L)).willRespondWith().status(409)
                .matchHeader("Content-Type", PROBLEM_JSON, "application/problem+json")
                .body(problem("conflict", "no-snapshot"));
        PactDslResponse offline = noSnapshot.given("the bridge is offline")
                .uponReceiving("a recall while the bridge is offline")
                .method("POST").path("/v1/scenes/lounge_scene_3/recall").headers(CLIENT_WAITING_WITH_BODY)
                .body(recallBody()).willRespondWith().status(503)
                .matchHeader("Content-Type", PROBLEM_JSON, "application/problem+json")
                .body(problem("device-offline", null));
        return offline.given(BRIDGE_ANSWERS)
                .uponReceiving("a recall of a scene that does not exist")
                .method("POST").path("/v1/scenes/no_such_scene/recall").headers(CLIENT_WAITING_WITH_BODY)
                .body(recallBody()).willRespondWith().status(404)
                .matchHeader("Content-Type", PROBLEM_JSON, "application/problem+json")
                .body(problem("unknown-resource", null)).toPact(V4Pact.class);
    }

    private static PactDslResponse recall(PactDslResponse builder, String description, String scene, int status) {
        return builder.given(BRIDGE_ANSWERS)
                .uponReceiving(description)
                .method("POST").path("/v1/scenes/" + scene + "/recall").headers(CLIENT_WAITING_WITH_BODY)
                .body(recallBody()).willRespondWith().status(status).body(succeeded());
    }

    private static DslPart recallBody() {
        return LambdaDsl.newJsonBody(body -> body.integerType("transitionMs", 10_000)).build();
    }

    private static DslPart restoreBody(long positionMs) {
        return LambdaDsl.newJsonBody(body -> {
            body.numberValue("positionMs", positionMs);
            body.numberValue("durationMs", 7_200_000L);
        }).build();
    }

    private static DslPart succeeded() {
        return LambdaDsl.newJsonBody(body -> body.stringValue("status", "succeeded")).build();
    }

    private static DslPart problem(String slug, String reason) {
        return LambdaDsl.newJsonBody(body -> {
            body.stringValue("type", "urn:home-control:problem:" + slug);
            if (reason != null) {
                body.stringValue("reason", reason);
            }
        }).build();
    }

    private static DslPart catalogueBody() {
        return LambdaDsl.newJsonBody(body -> {
            body.eachLike("rooms", room -> {
                room.stringType("key", "lounge");
                room.stringType("name", "Lounge");
                room.stringMatcher("id", JSON_ID, EXAMPLE_ID);
            });
            body.eachLike("zones", zone -> {
                zone.stringType("key", "guest_room");
                zone.stringType("name", "Guest room");
                zone.stringMatcher("id", JSON_ID, EXAMPLE_ID);
            });
            body.eachLike("scenes", scene -> {
                scene.stringType("key", START);
                scene.stringType("name", "Scene 1");
                scene.stringMatcher("group", "(rooms|zones)/[a-z][a-z0-9_]*", GROUP);
                scene.decimalType("level", 35.5);
            });
        }).build();
    }

    private static DslPart stateBody() {
        return LambdaDsl.newJsonBody(body -> body.object("resources", resources -> {
            resources.object("bridge/home", home -> home.object("reported", reported -> {
                reported.booleanValue("online", true);
                reported.stringMatcher("id", JSON_ID, EXAMPLE_ID);
                reported.booleanValue("keyRejected", false);
            }));
            resources.object(GROUP, room -> room.object("reported", reported -> {
                reported.booleanValue("online", true);
                reported.stringValue("activeScene", START);
            }));
        })).build();
    }

    @Test
    @PactTestFor(providerName = PROVIDER, pactMethod = "cineLightPact", pactVersion = PactSpecVersion.V4)
    @MockServerConfig(hostInterface = "127.0.0.1", port = "0")
    void cineLightMakesEveryCallItNeeds(MockServer server) {
        HomeControlHue client = new HomeControlHue(server.getUrl());

        HueCatalogue catalogue = client.catalogue().orElseThrow();
        assertEquals("lounge", catalogue.rooms().get(0).key());
        assertEquals("guest_room", catalogue.zones().get(0).key());
        assertEquals(new HueCatalogue.Scene(START, "Scene 1", GROUP, 35.5), catalogue.scenes().get(0));

        assertEquals(Optional.of(START), client.activeScene(GROUP));
        assertEquals(new BridgeStatus(true, EXAMPLE_ID, false), client.bridgeStatus().orElseThrow());

        assertTrue(client.recallScene(START, 10_000).ok());
        assertTrue(client.recallScene(STOP, 10_000).ok());
        assertTrue(client.snapshot(GROUP).ok());
        assertTrue(client.restore(GROUP, 6_624_000L, 7_200_000L).ok());

        HueResult noSnapshot = client.restore(GROUP, 7_000_000L, 7_200_000L);
        assertTrue(noSnapshot.isNoSnapshot());
        assertEquals(409, noSnapshot.status());

        HueResult offline = client.recallScene("lounge_scene_3", 10_000);
        assertEquals(HueResult.failure(503, "device-offline", null), offline);

        HueResult unknown = client.recallScene("no_such_scene", 10_000);
        assertEquals(HueResult.failure(404, "unknown-resource", null), unknown);
    }
}
