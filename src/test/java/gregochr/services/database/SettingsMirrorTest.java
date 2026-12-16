package gregochr.services.database;

import gregochr.support.TestClocks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@DisplayName("SettingsMirror: what it copies and when")
public class SettingsMirrorTest extends SettingsMirrorTestBase {

    @DisplayName("The mirror is named for the log")
    @Test
    public void name() {
        assertEquals("settings mirror", mirror.name());
    }

    @DisplayName("Becoming ready starts the 5-second check, running at once")
    @Test
    public void readyStartsTheCheck() {
        mirror.onDatabaseReady();

        verify(scheduler).scheduleAtFixedRate(checkTask.capture(), eq(TestClocks.INSTANT), eq(Duration.ofSeconds(5)));
    }

    @DisplayName("stop cancels the 5-second check")
    @Test
    public void stopCancelsTheCheck() {
        mirror.onDatabaseReady();

        mirror.stop();

        verify(future).cancel(false);
    }

    @DisplayName("Before the database is ready nothing is read or written, even after a save")
    @Test
    public void nothingBeforeReady() {
        mirror.onPropertiesUpdated(saved("sse.heartbeat-interval", "25000"));

        mirror.reconcile();

        assertEquals(List.of(), repository.calls);
        verify(transactionManager, never()).getTransaction(transaction);
    }

    @DisplayName("Once ready, the first reconcile copies every non-credential key as 'initial', stamped from the "
            + "injected clock, in one transaction")
    @Test
    public void firstReconcileIsInitial() {
        mirror.onDatabaseReady();

        mirror.reconcile();

        assertEquals(Map.of("hue.hub-address", "1.1.1.1", "sse.heartbeat-interval", "10000",
                "plex.movie-play-enabled", "true"), repository.settings);
        assertEquals(List.of(new SettingChange("hue.hub-address", null, "1.1.1.1", "initial"),
                new SettingChange("plex.movie-play-enabled", null, "true", "initial"),
                new SettingChange("sse.heartbeat-interval", null, "10000", "initial")), repository.changes());
        assertEquals(TestClocks.INSTANT, repository.updatedAt.get("hue.hub-address"));
        assertTrue(repository.log.stream().allMatch(row -> row.at().equals(TestClocks.INSTANT)));
        verify(transactionManager, times(1)).getTransaction(transaction);
        verify(transactionManager, times(1)).commit(status);
        verify(transactionManager, never()).rollback(status);
    }

    @DisplayName("Credentials and spring.datasource keys never reach either table: not their keys, not their values")
    @Test
    public void credentialsNeverReachTheDatabase() throws IOException {
        write("hue.hub-address=1.1.1.1", "hue.application-key=" + HUE_KEY, "app.admin.password=" + ADMIN_PASSWORD,
                "spring.datasource.url=" + DATASOURCE_URL, "dirigera.access-token=FAKE-TOKEN-0a1b",
                "foo.api-key=FAKE-APIKEY-2c3d", "x.client-secret=FAKE-SECRET-4e5f",
                "spring.datasource.password=FAKE-DSPW-6a7b");
        mirror.onDatabaseReady();

        mirror.reconcile();
        mirror.onPropertiesUpdated(saved("hue.application-key", "FAKE-NEWKEY-8c9d"));
        edit("1.1.1.1", "2.2.2.2");
        mirror.reconcile();

        String everything = repository.settings + " " + repository.changes();
        for (String forbidden : List.of("hue.application-key", "app.admin.password", "spring.datasource",
                "dirigera.access-token", "foo.api-key", "x.client-secret", HUE_KEY, ADMIN_PASSWORD, "FAKE-DS",
                "FAKE-TOKEN-0a1b", "FAKE-APIKEY-2c3d", "FAKE-SECRET-4e5f", "FAKE-DSPW-6a7b", "FAKE-NEWKEY-8c9d")) {
            assertFalse(everything.contains(forbidden), forbidden + " reached the database: " + everything);
        }
        assertEquals(Map.of("hue.hub-address", "2.2.2.2"), repository.settings);
    }

    @DisplayName("A reconcile with nothing dirty does not touch the database")
    @Test
    public void cleanMeansNoWork() {
        mirror.onDatabaseReady();
        mirror.reconcile();
        repository.calls.clear();

        mirror.reconcile();

        assertEquals(List.of(), repository.calls);
    }

    @DisplayName("A dashboard save is recorded as 'dashboard' with the old and new value; saving the same value "
            + "again records nothing")
    @Test
    public void dashboardSaveThenSameValue() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        clock.advance(Duration.ofMinutes(10));
        edit("sse.heartbeat-interval=10000", "sse.heartbeat-interval=25000");
        mirror.onPropertiesUpdated(saved("sse.heartbeat-interval", "25000"));

        mirror.reconcile();

        assertEquals(new SettingChange("sse.heartbeat-interval", "10000", "25000", "dashboard"),
                repository.changes().get(3));
        assertEquals(4, repository.changes().size());
        assertEquals(TestClocks.INSTANT.plus(Duration.ofMinutes(10)),
                repository.updatedAt.get("sse.heartbeat-interval"));

        mirror.onPropertiesUpdated(saved("sse.heartbeat-interval", "25000"));
        mirror.reconcile();

        assertEquals(4, repository.changes().size());
    }

    @DisplayName("A hand edit is recorded as 'sync' for a changed, an added and a removed key; a second reconcile "
            + "records none")
    @Test
    public void handEditIsSync() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        write("hue.hub-address=9.9.9.9", "plex.movie-play-enabled=true", "brand.new-setting=1");
        mirror.onPropertiesUpdated(saved("plex.movie-play-enabled", "true"));

        mirror.reconcile();

        List<SettingChange> afterInitial = repository.changes().subList(3, repository.changes().size());
        assertEquals(List.of(new SettingChange("brand.new-setting", null, "1", "sync"),
                new SettingChange("hue.hub-address", "1.1.1.1", "9.9.9.9", "sync"),
                new SettingChange("sse.heartbeat-interval", "10000", null, "sync")), afterInitial);
        assertEquals(Map.of("hue.hub-address", "9.9.9.9", "plex.movie-play-enabled", "true", "brand.new-setting", "1"),
                repository.settings);

        mirror.onPropertiesUpdated(saved("plex.movie-play-enabled", "true"));
        mirror.reconcile();

        assertEquals(6, repository.changes().size());
    }

    @DisplayName("Every key of a save made before the database was ready is caught up by the first reconcile")
    @Test
    public void savesBeforeReadyAreCaughtUp() throws IOException {
        edit("sse.heartbeat-interval=10000", "sse.heartbeat-interval=30000");
        mirror.onPropertiesUpdated(saved("sse.heartbeat-interval", "30000"));
        mirror.reconcile();
        assertEquals(Map.of(), repository.settings);

        mirror.onDatabaseReady();
        mirror.reconcile();

        assertEquals("30000", repository.settings.get("sse.heartbeat-interval"));
    }

    @DisplayName("A save that lands during a reconcile is not lost: the next run picks it up as 'dashboard'")
    @Test
    public void saveDuringReconcileIsPickedUpNextRun() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        repository.onLoadAll = () -> {
            repository.onLoadAll = () -> { };
            try {
                edit("hue.hub-address=1.1.1.1", "hue.hub-address=3.3.3.3");
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            mirror.onPropertiesUpdated(saved("hue.hub-address", "3.3.3.3"));
        };
        mirror.onPropertiesUpdated(saved("plex.movie-play-enabled", "true"));

        mirror.reconcile();
        assertEquals("1.1.1.1", repository.settings.get("hue.hub-address"));
        mirror.reconcile();

        assertEquals("3.3.3.3", repository.settings.get("hue.hub-address"));
        assertEquals(new SettingChange("hue.hub-address", "1.1.1.1", "3.3.3.3", "dashboard"),
                repository.changes().get(repository.changes().size() - 1));
    }

    @DisplayName("On a database error the reconcile is rolled back, the saved keys are kept and the next run "
            + "records them as 'dashboard'")
    @Test
    public void errorKeepsSavedKeysForTheNextRun() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        edit("sse.heartbeat-interval=10000", "sse.heartbeat-interval=45000");
        mirror.onPropertiesUpdated(saved("sse.heartbeat-interval", "45000"));
        repository.failure = new IllegalStateException("connection reset");

        mirror.reconcile();

        verify(transactionManager).rollback(status);
        assertEquals("10000", repository.settings.get("sse.heartbeat-interval"));
        repository.failure = null;

        mirror.reconcile();

        assertEquals(new SettingChange("sse.heartbeat-interval", "10000", "45000", "dashboard"),
                repository.changes().get(repository.changes().size() - 1));
        assertEquals(0, restarts.get());
    }
}
