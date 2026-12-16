package gregochr.services.config;

import gregochr.services.config.view.ClientConfig;
import gregochr.services.config.view.ClientConfigService;
import gregochr.services.config.view.ConfigurationViewService;
import gregochr.controllers.ConfigController;
import gregochr.services.sse.SseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Config Controller Tests")
public class ConfigControllerTest {

    private ConfigService configService;
    private SseService sseService;
    private ConfigurationViewService configurationViewService;
    private ClientConfigService clientConfigService;
    private ConfigController controller;
    private final ArgumentCaptor<ClientConfig> clientConfigCaptor = ArgumentCaptor.forClass(ClientConfig.class);
    private final ArgumentCaptor<Map<String, String>> updatesCaptor = ArgumentCaptor.captor();

    private static final ClientConfig SNAPSHOT = new ClientConfig(true,
            new ClientConfig.Scenes("start-id", "stop-id"),
            Map.of("movie", Map.of("plex.movie-play-enabled", true)),
            new ClientConfig.Daylight(false, "", "", "", "", "off", null, null));

    /** The configuration is as expected, and carries a revision. */
    private static void assertUnstampedEquals(ClientConfig expected, ClientConfig actual) {
        assertNotNull(actual.revision());
        assertEquals(expected, actual.withRevision(null));
    }

    @BeforeEach
    public void setUp() {
        configService = mock(ConfigService.class);
        sseService = mock(SseService.class);
        configurationViewService = mock(ConfigurationViewService.class);
        clientConfigService = mock(ClientConfigService.class);
        when(clientConfigService.snapshot()).thenReturn(SNAPSHOT);
        controller = new ConfigController(configService, sseService, configurationViewService,
                clientConfigService);
    }

    @DisplayName("Get config returns the shared client configuration snapshot")
    @Test
    public void testGetConfigReturnsSnapshot() {
        assertUnstampedEquals(SNAPSHOT, controller.getConfig());
    }

    @DisplayName("Set hue enabled to true updates the service and returns the snapshot")
    @Test
    public void testSetHueEnabledTrue() {
        ClientConfig result = controller.setHueEnabled(Map.of("enabled", true));

        verify(configService).setHueIntegrationEnabled(true);
        assertUnstampedEquals(SNAPSHOT, result);
    }

    @DisplayName("Set hue enabled to false updates the service")
    @Test
    public void testSetHueEnabledFalse() {
        controller.setHueEnabled(Map.of("enabled", false));

        verify(configService).setHueIntegrationEnabled(false);
    }

    @DisplayName("Set hue enabled defaults to true when key missing")
    @Test
    public void testSetHueEnabledDefaultsToTrue() {
        controller.setHueEnabled(Map.of());

        verify(configService).setHueIntegrationEnabled(true);
    }

    @DisplayName("Set hue enabled broadcasts the full snapshot via SSE, after the change is made")
    @Test
    public void testSetHueEnabledBroadcastsConfig() {
        controller.setHueEnabled(Map.of("enabled", true));

        InOrder order = inOrder(configService, clientConfigService, sseService);
        order.verify(configService).setHueIntegrationEnabled(true);
        order.verify(clientConfigService).snapshot();
        order.verify(sseService).broadcastConfig(clientConfigCaptor.capture());
        assertUnstampedEquals(SNAPSHOT, clientConfigCaptor.getValue());
    }

    @DisplayName("Saving plex commands broadcasts the config snapshot after saving")
    @Test
    public void testSavePlexCommandsBroadcastsConfig() throws Exception {
        when(configurationViewService.isValidMediaType("movie")).thenReturn(true);

        controller.savePlexCommands("movie", Map.of("plex.movie-play-enabled", true));

        InOrder order = inOrder(configurationViewService, sseService);
        order.verify(configurationViewService).saveProperties(Map.of("plex.movie-play-enabled", "true"));
        order.verify(sseService).broadcastConfig(clientConfigCaptor.capture());
        assertUnstampedEquals(SNAPSHOT, clientConfigCaptor.getValue());
    }

    @DisplayName("An unknown media type broadcasts nothing")
    @Test
    public void testUnknownMediaTypeBroadcastsNothing() throws Exception {
        when(configurationViewService.isValidMediaType("unknown")).thenReturn(false);

        controller.savePlexCommands("unknown", Map.of());

        verify(sseService, never()).broadcastConfig(clientConfigCaptor.capture());
    }

    @DisplayName("Saving a hue scene broadcasts the config snapshot after saving")
    @Test
    public void testSaveHueSceneBroadcastsConfig() throws Exception {
        when(configurationViewService.isValidSceneKey("hue.start-scene")).thenReturn(true);
        when(configurationViewService.isValidSceneId("abc")).thenReturn(true);

        controller.saveHueScene(Map.of("key", "hue.start-scene", "sceneId", "abc"));

        InOrder order = inOrder(configurationViewService, sseService);
        order.verify(configurationViewService).saveProperties(Map.of("hue.start-scene", "abc"));
        order.verify(sseService).broadcastConfig(clientConfigCaptor.capture());
        assertUnstampedEquals(SNAPSHOT, clientConfigCaptor.getValue());
    }

    @DisplayName("A rejected hue scene save broadcasts nothing")
    @Test
    public void testRejectedHueSceneBroadcastsNothing() throws Exception {
        controller.saveHueScene(Map.of("sceneId", "abc"));

        verify(sseService, never()).broadcastConfig(clientConfigCaptor.capture());
    }

    @DisplayName("Saving properties (intervals) does not broadcast the config")
    @Test
    public void testSavePropertiesDoesNotBroadcast() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));
        when(configurationViewService.isValidPropertyValue("sse.heartbeat-interval", "5000")).thenReturn(true);

        controller.saveProperties(Map.of("sse.heartbeat-interval", "5000"));

        verify(sseService, never()).broadcastConfig(clientConfigCaptor.capture());
    }

    @DisplayName("PUT plex-commands saves to disk and returns values")
    @Test
    public void testSavePlexCommands() throws Exception {
        when(configurationViewService.isValidMediaType("movie")).thenReturn(true);

        Map<String, Boolean> body = new LinkedHashMap<>();
        body.put("plex.movie-play-enabled", true);
        body.put("plex.movie-stop-enabled", false);

        ResponseEntity<Map<String, Boolean>> response = controller.savePlexCommands("movie", body);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(body, response.getBody());
        verify(configurationViewService).saveProperties(
                Map.of("plex.movie-play-enabled", "true", "plex.movie-stop-enabled", "false"));
    }

    @DisplayName("PUT plex-commands saves only keys that start with the media type's prefix")
    @Test
    public void testSavePlexCommandsFiltersByPrefix() throws Exception {
        when(configurationViewService.isValidMediaType("movie")).thenReturn(true);
        Map<String, Boolean> body = new LinkedHashMap<>();
        body.put("plex.movie-play-enabled", true);
        body.put("plex.episode-play-enabled", true);
        body.put("plex.movie", true);
        body.put("hue.application-key", true);

        controller.savePlexCommands("movie", body);

        verify(configurationViewService).saveProperties(Map.of("plex.movie-play-enabled", "true"));
    }

    @DisplayName("PUT plex-commands returns 404 for unknown media type")
    @Test
    public void testSavePlexCommandsUnknownType() throws Exception {
        when(configurationViewService.isValidMediaType("unknown")).thenReturn(false);
        Map<String, Boolean> body = Map.of("plex.unknown-play-enabled", true);

        ResponseEntity<Map<String, Boolean>> response = controller.savePlexCommands("unknown", body);

        assertEquals(404, response.getStatusCode().value());
    }

    @DisplayName("PUT hue-scene saves start scene to disk")
    @Test
    public void testSaveHueSceneStart() throws Exception {
        when(configurationViewService.isValidSceneKey("hue.start-scene")).thenReturn(true);
        when(configurationViewService.isValidSceneId("abc-123")).thenReturn(true);

        Map<String, String> body = Map.of("key", "hue.start-scene", "sceneId", "abc-123");

        ResponseEntity<Map<String, String>> response = controller.saveHueScene(body);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("hue.start-scene", response.getBody().get("key"));
        assertEquals("abc-123", response.getBody().get("sceneId"));
        verify(configurationViewService).saveProperties(Map.of("hue.start-scene", "abc-123"));
    }

    @DisplayName("PUT hue-scene saves stop scene to disk")
    @Test
    public void testSaveHueSceneStop() throws Exception {
        when(configurationViewService.isValidSceneKey("hue.stop-scene")).thenReturn(true);
        when(configurationViewService.isValidSceneId("xyz-456")).thenReturn(true);

        Map<String, String> body = Map.of("key", "hue.stop-scene", "sceneId", "xyz-456");

        ResponseEntity<Map<String, String>> response = controller.saveHueScene(body);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("hue.stop-scene", response.getBody().get("key"));
        verify(configurationViewService).saveProperties(Map.of("hue.stop-scene", "xyz-456"));
    }

    @DisplayName("PUT hue-scene returns 400 for invalid key")
    @Test
    public void testSaveHueSceneInvalidKey() throws Exception {
        when(configurationViewService.isValidSceneKey("hue.invalid-key")).thenReturn(false);
        Map<String, String> body = Map.of("key", "hue.invalid-key", "sceneId", "abc-123");

        ResponseEntity<Map<String, String>> response = controller.saveHueScene(body);

        assertEquals(400, response.getStatusCode().value());
    }

    @DisplayName("PUT hue-scene returns 400 when key is missing")
    @Test
    public void testSaveHueSceneMissingKey() throws Exception {
        Map<String, String> body = Map.of("sceneId", "abc-123");

        ResponseEntity<Map<String, String>> response = controller.saveHueScene(body);

        assertEquals(400, response.getStatusCode().value());
    }

    @DisplayName("PUT properties saves valid key to disk")
    @Test
    public void testSaveProperties() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));
        when(configurationViewService.isValidPropertyValue("sse.heartbeat-interval", "5000")).thenReturn(true);

        Map<String, String> body = Map.of("sse.heartbeat-interval", "5000");

        ResponseEntity<Map<String, String>> response = controller.saveProperties(body);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("5000", response.getBody().get("sse.heartbeat-interval"));
        verify(configurationViewService).saveProperties(Map.of("sse.heartbeat-interval", "5000"));
    }

    @DisplayName("PUT properties returns 400 for invalid key")
    @Test
    public void testSavePropertiesInvalidKey() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));
        Map<String, String> body = Map.of("hue.application-key", "stolen");

        ResponseEntity<Map<String, String>> response = controller.saveProperties(body);

        assertEquals(400, response.getStatusCode().value());
    }

    @DisplayName("PUT properties ignores invalid keys and saves valid ones")
    @Test
    public void testSavePropertiesFiltersKeys() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));
        when(configurationViewService.isValidPropertyValue("sse.heartbeat-interval", "8000")).thenReturn(true);

        Map<String, String> body = new LinkedHashMap<>();
        body.put("sse.heartbeat-interval", "8000");
        body.put("hue.application-key", "stolen");

        ResponseEntity<Map<String, String>> response = controller.saveProperties(body);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(1, response.getBody().size());
        assertEquals("8000", response.getBody().get("sse.heartbeat-interval"));
        verify(configurationViewService).saveProperties(Map.of("sse.heartbeat-interval", "8000"));
    }

    @DisplayName("PUT properties returns 400 and saves nothing when the value is invalid")
    @Test
    public void testSavePropertiesInvalidValue() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));
        when(configurationViewService.isValidPropertyValue("sse.heartbeat-interval", "abc")).thenReturn(false);

        ResponseEntity<Map<String, String>> response =
                controller.saveProperties(Map.of("sse.heartbeat-interval", "abc"));

        assertEquals(400, response.getStatusCode().value());
        verify(configurationViewService, never()).saveProperties(updatesCaptor.capture());
    }

    @DisplayName("PUT properties with a valid and an invalid value returns 400 and saves nothing at all")
    @Test
    public void testSavePropertiesMixedBodySavesNothing() throws Exception {
        when(configurationViewService.getValidPropertyKeys())
                .thenReturn(Set.of("sse.heartbeat-interval", "hue.status-interval"));
        when(configurationViewService.isValidPropertyValue("sse.heartbeat-interval", "8000")).thenReturn(true);
        when(configurationViewService.isValidPropertyValue("hue.status-interval", "0")).thenReturn(false);
        Map<String, String> body = new LinkedHashMap<>();
        body.put("sse.heartbeat-interval", "8000");
        body.put("hue.status-interval", "0");

        ResponseEntity<Map<String, String>> response = controller.saveProperties(body);

        assertEquals(400, response.getStatusCode().value());
        verify(configurationViewService, never()).saveProperties(updatesCaptor.capture());
    }

    @DisplayName("PUT properties with no keys returns 400 and saves nothing")
    @Test
    public void testSavePropertiesEmptyBody() throws Exception {
        when(configurationViewService.getValidPropertyKeys()).thenReturn(Set.of("sse.heartbeat-interval"));

        ResponseEntity<Map<String, String>> response = controller.saveProperties(Map.of());

        assertEquals(400, response.getStatusCode().value());
        verify(configurationViewService, never()).saveProperties(Map.of());
    }

    @DisplayName("PUT hue-scene returns 400 when the scene id is missing")
    @Test
    public void testSaveHueSceneMissingSceneId() throws Exception {
        Map<String, String> body = Map.of("key", "hue.start-scene");

        ResponseEntity<Map<String, String>> response = controller.saveHueScene(body);

        assertEquals(400, response.getStatusCode().value());
        verify(configurationViewService, never()).saveProperties(Map.of());
    }

    @DisplayName("PUT hue-scene returns 400 for a valid key with an invalid scene id, saving and broadcasting nothing")
    @Test
    public void testSaveHueSceneInvalidSceneId() throws Exception {
        when(configurationViewService.isValidSceneKey("hue.start-scene")).thenReturn(true);
        when(configurationViewService.isValidSceneId("bad id")).thenReturn(false);

        ResponseEntity<Map<String, String>> response =
                controller.saveHueScene(Map.of("key", "hue.start-scene", "sceneId", "bad id"));

        assertEquals(400, response.getStatusCode().value());
        verify(configurationViewService, never()).saveProperties(Map.of("hue.start-scene", "bad id"));
        verifyNoInteractions(sseService);
    }

    @DisplayName("PUT hue-scene with no key is refused without asking the service to validate anything")
    @Test
    public void testSaveHueSceneMissingKeyAsksNothing() throws Exception {
        controller.saveHueScene(Map.of("sceneId", "abc"));

        verifyNoInteractions(configurationViewService);
    }

    @DisplayName("PUT hue-scene with no scene id is refused without asking the service to validate anything")
    @Test
    public void testSaveHueSceneMissingSceneIdAsksNothing() throws Exception {
        controller.saveHueScene(Map.of("key", "hue.start-scene"));

        verifyNoInteractions(configurationViewService);
    }

    @DisplayName("PUT hue-scene validates the scene id only after the key is accepted")
    @Test
    public void testSaveHueSceneInvalidKeyDoesNotValidateSceneId() throws Exception {
        controller.saveHueScene(Map.of("key", "hue.nope", "sceneId", "abc"));

        verify(configurationViewService).isValidSceneKey("hue.nope");
        verify(configurationViewService, never()).isValidSceneId("abc");
    }

    @DisplayName("PUT daylight saves all five settings in ONE save, then broadcasts, and returns the new config")
    @Test
    public void testSaveDaylightSavesTogetherThenBroadcasts() throws Exception {
        ResponseEntity<Object> response = controller.saveDaylight(
                new ConfigController.DaylightRequest(true, "10.5", "-20.5", "30", "Asia/Tokyo"));

        assertEquals(200, response.getStatusCode().value());
        assertUnstampedEquals(SNAPSHOT, (ClientConfig) response.getBody());
        InOrder order = inOrder(configurationViewService, sseService);
        order.verify(configurationViewService).saveProperties(Map.of("daylight.enabled", "true",
                "daylight.latitude", "10.5", "daylight.longitude", "-20.5", "daylight.offset-minutes", "30",
                "daylight.zone", "Asia/Tokyo"));
        order.verify(sseService).broadcastConfig(clientConfigCaptor.capture());
        assertUnstampedEquals(SNAPSHOT, clientConfigCaptor.getValue());
        verifyNoMoreInteractions(configurationViewService);
    }

    @DisplayName("PUT daylight saves the values trimmed")
    @Test
    public void testSaveDaylightTrims() throws Exception {
        controller.saveDaylight(new ConfigController.DaylightRequest(true, " 10.5 ", " -20.5", "30 ", " UTC "));

        verify(configurationViewService).saveProperties(Map.of("daylight.enabled", "true",
                "daylight.latitude", "10.5", "daylight.longitude", "-20.5", "daylight.offset-minutes", "30",
                "daylight.zone", "UTC"));
    }

    @DisplayName("PUT daylight switching it off needs no coordinates, and saves what was typed")
    @Test
    public void testSaveDaylightOffNeedsNothing() throws Exception {
        ResponseEntity<Object> response =
                controller.saveDaylight(new ConfigController.DaylightRequest(false, null, "", null, null));

        assertEquals(200, response.getStatusCode().value());
        verify(configurationViewService).saveProperties(Map.of("daylight.enabled", "false",
                "daylight.latitude", "", "daylight.longitude", "", "daylight.offset-minutes", "",
                "daylight.zone", ""));
    }

    @DisplayName("PUT daylight switching it on with a bad or missing value is a 400 naming the field, saving "
            + "and broadcasting nothing")
    @ParameterizedTest(name = "{5}")
    @CsvSource(value = {
        "true, , 20.5, 0, UTC, daylight.latitude, is required",
        "true, 10.5, , 0, UTC, daylight.longitude, is required",
        "true, north, 20.5, 0, UTC, daylight.latitude, is not a number",
        "true, 65.5, 20.5, 0, UTC, daylight.latitude, must be between",
        "true, 10.5, -180.5, 0, UTC, daylight.longitude, must be between",
        "true, 10.5, 20.5, 181, UTC, daylight.offset-minutes, must be a whole number",
        "true, 10.5, 20.5, 1.5, UTC, daylight.offset-minutes, must be a whole number",
        "true, 10.5, 20.5, 0, Nowhere/Land, daylight.zone, is not a time zone"})
    public void testSaveDaylightInvalidIsRefused(Boolean enabled, String latitude, String longitude, String offset,
            String zone, String field, String problem) throws Exception {
        ResponseEntity<Object> response = controller.saveDaylight(
                new ConfigController.DaylightRequest(enabled, latitude, longitude, offset, zone));

        assertEquals(400, response.getStatusCode().value());
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertEquals(field, body.get("field"));
        assertEquals(true, body.get("message").toString().startsWith(field + " " + problem), body.toString());
        assertEquals(2, body.size());
        verifyNoInteractions(configurationViewService, sseService);
    }

    @DisplayName("PUT daylight with no switch is refused, naming the switch")
    @Test
    public void testSaveDaylightMissingSwitch() throws Exception {
        ResponseEntity<Object> response =
                controller.saveDaylight(new ConfigController.DaylightRequest(null, "10.5", "20.5", "0", "UTC"));

        assertEquals(400, response.getStatusCode().value());
        assertEquals("daylight.enabled", ((Map<?, ?>) response.getBody()).get("field"));
        verifyNoInteractions(configurationViewService, sseService);
    }

    @DisplayName("PUT daylight never echoes a bad value back in the 400")
    @Test
    public void testSaveDaylightErrorDoesNotEchoTheValue() throws Exception {
        ResponseEntity<Object> response = controller.saveDaylight(
                new ConfigController.DaylightRequest(true, "BAD-VALUE-CANARY", "20.5", "0", "UTC"));

        assertEquals(400, response.getStatusCode().value());
        assertEquals(false, response.getBody().toString().contains("BAD-VALUE-CANARY"), response.getBody().toString());
    }

    @DisplayName("PUT daylight refuses a value with a line break, even while switched off, and writes nothing")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"45\nhue.application-key=x", "45\rapp.admin.password=x", "a\u0000b", "a\tb"})
    public void testSaveDaylightRefusesLineBreaks(String value) throws Exception {
        for (ConfigController.DaylightRequest request : List.of(
                new ConfigController.DaylightRequest(false, value, "", "", ""),
                new ConfigController.DaylightRequest(false, "", value, "", ""),
                new ConfigController.DaylightRequest(false, "", "", value, ""),
                new ConfigController.DaylightRequest(false, "", "", "", value))) {
            ResponseEntity<Object> response = controller.saveDaylight(request);

            assertEquals(400, response.getStatusCode().value());
            assertEquals(true, ((Map<?, ?>) response.getBody()).get("message").toString()
                    .endsWith("must be a single line"));
        }
        verifyNoInteractions(configurationViewService, sseService);
    }
}
