package gregochr.services.database;

import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.support.FakeSettingsRepository;
import gregochr.support.TestClocks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.BadSqlGrammarException;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("SettingsMirror: failures, warnings and housekeeping")
public class SettingsMirrorFailureTest extends SettingsMirrorTestBase {

    @DisplayName("Repeated database errors log at most one warning a minute, and a later one after the minute")
    @Test
    public void errorWarningsAreRateLimited() {
        mirror.onDatabaseReady();
        repository.failure = new IllegalStateException("connection reset");

        mirror.reconcile();
        mirror.reconcile();
        mirror.reconcile();

        assertEquals(1, log.warnings().size());
        assertEquals("Settings not copied to the database (IllegalStateException: connection reset); it is "
                + "retried every 5 s (0 similar warnings suppressed since the last)", log.warnings().get(0));

        clock.advance(Duration.ofMillis(SettingsMirror.WARN_INTERVAL_MS - 1));
        mirror.reconcile();
        assertEquals(1, log.warnings().size());

        clock.advance(Duration.ofMillis(1));
        mirror.reconcile();
        assertEquals(2, log.warnings().size());
        assertTrue(log.warnings().get(1).endsWith("(3 similar warnings suppressed since the last)"),
                log.warnings().get(1));
    }

    @DisplayName("A missing table (42P01) stops reconciling, asks for the schema to be recreated, and the copy "
            + "catches up once the database is ready again")
    @Test
    public void missingTableRestartsTheMigration() {
        mirror.onDatabaseReady();
        repository.failure = new BadSqlGrammarException("select", "select 1", new SQLException("gone", "42P01"));

        mirror.reconcile();

        assertEquals(1, restarts.get());
        assertEquals(1, log.warnings().size());
        repository.failure = null;
        repository.calls.clear();
        mirror.reconcile();
        assertEquals(List.of(), repository.calls);
        assertEquals(1, restarts.get());

        mirror.onDatabaseReady();
        mirror.reconcile();

        assertEquals("1.1.1.1", repository.settings.get("hue.hub-address"));
    }

    @DisplayName("An unreadable settings file leaves the copy alone (it is not mistaken for an empty file) and is "
            + "retried")
    @Test
    public void unreadableFileDoesNotWipeTheCopy() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        Resource broken = mock(Resource.class);
        when(broken.getInputStream()).thenThrow(new IOException("disk gone"));
        SettingsMirror unreadable = newMirror(broken);
        unreadable.onDatabaseReady();

        unreadable.reconcile();

        assertEquals(3, repository.settings.size());
        assertEquals(1, log.warnings().size());
        assertTrue(log.warnings().get(0).startsWith("Settings not copied to the database (UncheckedIOException: "),
                log.warnings().get(0));
    }

    @DisplayName("A key that has become a credential since it was stored is deleted, its recorded values are purged, "
            + "and only a value-free deletion row remains, once")
    @Test
    public void newlySensitiveKeyIsPurged() throws IOException {
        repository.settings.put("foo.api-key", "FAKE-OLD-SECRET");
        repository.log.add(new FakeSettingsRepository.Logged(
                new SettingChange("foo.api-key", null, "FAKE-OLD-SECRET", "initial"), TestClocks.INSTANT));
        repository.log.add(new FakeSettingsRepository.Logged(
                new SettingChange("foo.api-key", "FAKE-OLD-SECRET", "FAKE-NEWER-SECRET", "dashboard"),
                TestClocks.INSTANT));
        repository.log.add(new FakeSettingsRepository.Logged(
                new SettingChange("removed.token", "FAKE-TOKEN-VALUE", null, "sync"), TestClocks.INSTANT));
        write("foo.api-key=FAKE-NEWER-SECRET", "hue.hub-address=1.1.1.1");
        mirror.onDatabaseReady();

        mirror.reconcile();

        assertEquals(Map.of("hue.hub-address", "1.1.1.1"), repository.settings);
        assertEquals(List.of(new SettingChange("foo.api-key", null, null, "sync"),
                new SettingChange("hue.hub-address", null, "1.1.1.1", "sync")), repository.changes());
        assertTrue(repository.calls.contains("purge [foo.api-key, removed.token]"), repository.calls.toString());

        mirror.onPropertiesUpdated(saved("hue.hub-address", "1.1.1.1"));
        repository.calls.clear();
        mirror.reconcile();

        assertEquals(2, repository.changes().size());
        assertEquals(List.of("loadAll", "keysWithRecordedValues"), repository.calls);
    }

    @DisplayName("Keys that are not credentials are never purged, and nothing is purged when nothing leaks")
    @Test
    public void nothingToPurge() {
        mirror.onDatabaseReady();

        mirror.reconcile();

        assertFalse(repository.calls.stream().anyMatch(call -> call.startsWith("purge")), repository.calls.toString());
    }

    @DisplayName("A file with the same key twice is mirrored with the last value")
    @Test
    public void lastDuplicateWins() throws IOException {
        write("hue.hub-address=1.1.1.1", "hue.hub-address=2.2.2.2");
        mirror.onDatabaseReady();

        mirror.reconcile();

        assertEquals(Map.of("hue.hub-address", "2.2.2.2"), repository.settings);
    }

    @DisplayName("Saved keys are only remembered until the reconcile that takes them")
    @Test
    public void savedKeysAreForgottenAfterReconcile() throws IOException {
        mirror.onDatabaseReady();
        mirror.onPropertiesUpdated(new PropertiesUpdatedEvent("test", Map.of("a", "1")));
        mirror.reconcile();
        write("hue.hub-address=1.1.1.1", "plex.movie-play-enabled=true", "sse.heartbeat-interval=10000", "a=2");

        mirror.onPropertiesUpdated(saved("hue.hub-address", "1.1.1.1"));
        mirror.reconcile();

        assertEquals(new SettingChange("a", null, "2", "sync"),
                repository.changes().get(repository.changes().size() - 1));
        assertEquals(Set.of("a", "hue.hub-address", "plex.movie-play-enabled", "sse.heartbeat-interval"),
                repository.settings.keySet());
    }

    @DisplayName("An emptied settings file (or one holding only credentials) does not wipe a non-empty copy: nothing "
            + "is deleted, one rate-limited warning is logged, and nothing is retried until the next save")
    @Test
    public void emptyFileLeavesTheCopyAlone() throws IOException {
        mirror.onDatabaseReady();
        mirror.reconcile();
        int logged = repository.changes().size();
        repository.calls.clear();
        write("hue.application-key=" + HUE_KEY);
        mirror.onPropertiesUpdated(saved("hue.hub-address", "1.1.1.1"));

        mirror.reconcile();
        mirror.onPropertiesUpdated(saved("hue.hub-address", "1.1.1.1"));
        mirror.reconcile();

        assertEquals(3, repository.settings.size());
        assertEquals(logged, repository.changes().size());
        assertFalse(repository.calls.stream().anyMatch(c -> c.startsWith("delete")), repository.calls.toString());
        assertEquals(List.of("the settings file has no entries; the database copy is left as it is (0 similar "
                + "warnings suppressed since the last)"), log.warnings());
        repository.calls.clear();
        mirror.reconcile();
        assertEquals(List.of(), repository.calls);
    }

    @DisplayName("An empty file into an empty table is a plain no-op, with no warning")
    @Test
    public void emptyFileIntoEmptyTableIsQuiet() throws IOException {
        write("# nothing");
        mirror.onDatabaseReady();

        mirror.reconcile();

        assertEquals(Map.of(), repository.settings);
        assertEquals(List.of(), log.warnings());
    }
}
