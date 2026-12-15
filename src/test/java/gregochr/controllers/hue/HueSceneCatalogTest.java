package gregochr.controllers.hue;

import gregochr.homecontrol.HomeControlHue;
import gregochr.homecontrol.HueCatalogue;
import gregochr.lights.LightingSettings;
import gregochr.services.config.ConfigService;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.support.LogCapture;
import gregochr.support.TaskSchedulers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.TaskScheduler;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

import static gregochr.support.TestClocks.FIXED;
import static gregochr.support.TestClocks.INSTANT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Hue Scene Catalog Tests")
public class HueSceneCatalogTest {

    private final ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);

    private static final HueCatalogue CATALOGUE = new HueCatalogue(
            List.of(new HueCatalogue.Group("lounge", "Lounge")),
            List.of(new HueCatalogue.Group("guest_room", "Guest room")),
            List.of(new HueCatalogue.Scene("lounge_film", "Film", "rooms/lounge", 22.5),
                    new HueCatalogue.Scene("lounge_bright", "Bright", "rooms/lounge", 100.0),
                    new HueCatalogue.Scene("guest_room_relax", "Relax", "zones/guest_room", null),
                    new HueCatalogue.Scene("orphan_scene", "Orphan", "rooms/missing", 0.0)));

    private HomeControlHue homeControlHue;
    private ConfigService configService;
    private LightingSettings lightingSettings;
    private ScheduledFuture<Object> intervalFuture;
    private TaskScheduler scheduler;
    private HueSceneCatalog catalog;

    @BeforeEach
    public void setUp() {
        homeControlHue = mock(HomeControlHue.class);
        configService = new ConfigService();
        lightingSettings = mock(LightingSettings.class);
        when(lightingSettings.getStartScene()).thenReturn("lounge_film");
        when(lightingSettings.getStopScene()).thenReturn("lounge_bright");
        intervalFuture = TaskSchedulers.future();
        scheduler = TaskSchedulers.returning(intervalFuture, TaskSchedulers.future(), TaskSchedulers.future());
        catalog = new HueSceneCatalog(homeControlHue, configService, lightingSettings, 300_000L, scheduler, FIXED);
    }

    private void refreshWith(HueCatalogue read) {
        when(homeControlHue.catalogue()).thenReturn(Optional.of(read));
        catalog.refresh();
    }

    @DisplayName("Each scene gets its key as id, its group's path, name and type, and its level rounded")
    @Test
    public void scenesAreSummarised() {
        refreshWith(CATALOGUE);

        assertEquals(List.of(
                new HueSceneSummary("lounge_film", "Film", "rooms/lounge", "Lounge", "room", 23),
                new HueSceneSummary("lounge_bright", "Bright", "rooms/lounge", "Lounge", "room", 100),
                new HueSceneSummary("guest_room_relax", "Relax", "zones/guest_room", "Guest room", "zone", null),
                new HueSceneSummary("orphan_scene", "Orphan", "rooms/missing", null, "room", 0)),
                catalog.view().scenes());
    }

    @DisplayName("A scene whose group is neither a room nor a zone has no group type")
    @Test
    public void unknownGroupKindHasNoType() {
        refreshWith(new HueCatalogue(List.of(), List.of(),
                List.of(new HueCatalogue.Scene("odd_scene", "Odd", "", null))));

        assertEquals(new HueSceneSummary("odd_scene", "Odd", "", null, null, null), catalog.view().scenes().get(0));
    }

    @DisplayName("The view carries the configured start and stop scenes with their catalog entries")
    @Test
    public void viewSelectsStartAndStop() {
        refreshWith(CATALOGUE);

        HueSceneCatalog.View view = catalog.view();

        assertEquals("lounge_film", view.start().id());
        assertEquals("Film", view.start().summary().name());
        assertEquals("lounge_bright", view.stop().id());
        assertEquals(100, view.stop().summary().level());
    }

    @DisplayName("A configured scene that is not in the catalog has a null summary, and hue-service is not called")
    @Test
    public void unknownSceneHasNullSummaryAndNoServiceCall() {
        when(lightingSettings.getStartScene()).thenReturn("scene_unknown");

        HueSceneCatalog.Selection start = catalog.view().start();

        assertEquals("scene_unknown", start.id());
        assertNull(start.summary());
        verifyNoInteractions(homeControlHue);
    }

    @DisplayName("Reading the view never calls hue-service")
    @Test
    public void viewDoesNotCallService() {
        catalog.view();

        verifyNoInteractions(homeControlHue);
    }

    @DisplayName("Before the first refresh the catalog is empty and there are no resources")
    @Test
    public void emptyBeforeFirstRefresh() {
        assertEquals(List.of(), catalog.view().scenes());
        assertEquals(Optional.empty(), catalog.resources());
    }

    @DisplayName("The resource list has the rooms, zones and scenes with their keys as ids")
    @Test
    public void resourcesListsRoomsZonesAndScenes() {
        refreshWith(new HueCatalogue(List.of(new HueCatalogue.Group("lounge", "Lounge")),
                List.of(new HueCatalogue.Group("guest_room", "Guest room")),
                List.of(new HueCatalogue.Scene("lounge_film", "Film", "rooms/lounge", 22.5))));

        assertEquals(Map.of("data", List.of(
                Map.of("id", "rooms/lounge", "type", "room", "metadata", Map.of("name", "Lounge")),
                Map.of("id", "zones/guest_room", "type", "zone", "metadata", Map.of("name", "Guest room")),
                Map.of("id", "lounge_film", "type", "scene", "metadata", Map.of("name", "Film")))),
                catalog.resources().orElseThrow());
    }

    @DisplayName("An unreachable hue-service keeps the last good catalog and logs a warning")
    @Test
    public void unreachableServiceKeepsLastGood() {
        refreshWith(CATALOGUE);

        try (LogCapture log = new LogCapture(HueSceneCatalog.class)) {
            when(homeControlHue.catalogue()).thenReturn(Optional.empty());
            catalog.refresh();

            assertEquals(4, catalog.view().scenes().size());
            assertEquals(List.of("hue-service unreachable, keeping the last scene catalog (4 scenes)"),
                    log.warnings());
        }
    }

    @DisplayName("An exception from the client never escapes the refresh and keeps the last catalog")
    @Test
    public void clientExceptionKeepsLastGood() {
        refreshWith(CATALOGUE);

        when(homeControlHue.catalogue()).thenThrow(new IllegalStateException("boom"));
        catalog.refresh();

        assertEquals(4, catalog.view().scenes().size());
    }

    @DisplayName("A refresh before any success leaves the catalog empty")
    @Test
    public void failedFirstRefreshStaysEmpty() {
        when(homeControlHue.catalogue()).thenReturn(Optional.empty());

        catalog.refresh();

        assertEquals(List.of(), catalog.view().scenes());
    }

    @DisplayName("Nothing is fetched while Hue integration is off")
    @Test
    public void skippedWhileHueDisabled() {
        configService.setHueIntegrationEnabled(false);

        catalog.refresh();

        verify(homeControlHue, never()).catalogue();
    }

    @DisplayName("A later refresh replaces the catalog")
    @Test
    public void laterRefreshReplaces() {
        refreshWith(CATALOGUE);
        refreshWith(new HueCatalogue(List.of(), List.of(new HueCatalogue.Group("downstairs", "Downstairs")),
                List.of(new HueCatalogue.Scene("downstairs_evening", "Evening", "zones/downstairs", 33.6))));

        assertEquals(List.of(new HueSceneSummary("downstairs_evening", "Evening", "zones/downstairs", "Downstairs",
                "zone", 34)), catalog.view().scenes());
    }

    @DisplayName("Starting schedules the refresh at the configured interval and one refresh now")
    @Test
    @SuppressWarnings("unchecked")
    public void initSchedulesIntervalAndImmediateRefresh() {
        catalog.init();

        verify(scheduler).scheduleAtFixedRate(task.capture(), eq(INSTANT.plusMillis(300_000L)),
                eq(Duration.ofMillis(300_000L)));
        ArgumentCaptor<Runnable> now = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(now.capture(), eq(INSTANT));
        when(homeControlHue.catalogue()).thenReturn(Optional.of(CATALOGUE));
        now.getValue().run();
        verify(homeControlHue).catalogue();
    }

    @DisplayName("Destroying cancels the scheduled refresh")
    @Test
    public void destroyCancels() {
        catalog.init();

        catalog.destroy();

        verify(intervalFuture).cancel(false);
    }

    @DisplayName("Changing the start scene schedules a refresh now")
    @Test
    public void startSceneChangeRefreshes() {
        catalog.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("hue.start-scene", "x")));

        verify(scheduler).schedule(task.capture(), eq(INSTANT));
    }

    @DisplayName("Changing the stop scene schedules a refresh now")
    @Test
    public void stopSceneChangeRefreshes() {
        catalog.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("hue.stop-scene", "x")));

        verify(scheduler).schedule(task.capture(), eq(INSTANT));
    }

    @DisplayName("An unrelated property change neither refreshes nor reschedules")
    @Test
    public void unrelatedChangeDoesNothing() {
        catalog.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("sse.heartbeat-interval", "20000")));

        verifyNoInteractions(scheduler);
    }

    @DisplayName("A new hue.scene-catalog-interval reschedules at the new interval and does not refresh")
    @Test
    public void intervalChangeReschedules() {
        catalog.init();

        catalog.onPropertiesUpdated(new PropertiesUpdatedEvent(this, Map.of("hue.scene-catalog-interval", "60000")));

        verify(scheduler).scheduleAtFixedRate(task.capture(), eq(INSTANT.plusMillis(60_000L)),
                eq(Duration.ofMillis(60_000L)));
        verify(scheduler, org.mockito.Mockito.times(1)).schedule(task.capture(), eq(INSTANT));
    }

    @DisplayName("A start or stop scene of another group, or not in the catalogue, is warned about once")
    @Test
    public void warnsOnScenesOutsideTheGroup() {
        when(lightingSettings.getGroup()).thenReturn("rooms/lounge");
        when(lightingSettings.getStartScene()).thenReturn("guest_room_relax");
        when(lightingSettings.getStopScene()).thenReturn("no_such_scene");

        try (LogCapture log = new LogCapture(HueSceneCatalog.class)) {
            refreshWith(CATALOGUE);
            refreshWith(CATALOGUE);

            assertEquals(1, log.warnings().size());
            assertTrue(log.warnings().get(0).contains("guest_room_relax belongs to zones/guest_room"));
            assertTrue(log.warnings().get(0).contains("no_such_scene is not in hue-service's catalogue"));
        }
    }

    @DisplayName("Scenes of the dimmed group raise no warning; a fixed mistake can be warned about again")
    @Test
    public void quietWhenScenesBelongToTheGroup() {
        when(lightingSettings.getGroup()).thenReturn("rooms/lounge");

        try (LogCapture log = new LogCapture(HueSceneCatalog.class)) {
            refreshWith(CATALOGUE);
            when(lightingSettings.getStartScene()).thenReturn("guest_room_relax");
            refreshWith(CATALOGUE);
            when(lightingSettings.getStartScene()).thenReturn("lounge_film");
            refreshWith(CATALOGUE);
            when(lightingSettings.getStartScene()).thenReturn("guest_room_relax");
            refreshWith(CATALOGUE);

            assertEquals(2, log.warnings().size());
        }
    }
}
