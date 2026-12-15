package gregochr.services.database;

import gregochr.services.config.PropertiesRepositories;
import gregochr.services.config.PropertiesRepository;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.support.FakeSettingsRepository;
import gregochr.support.LogCapture;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The fixture the SettingsMirror tests share: a mirror over a fake repository, a mocked transaction manager and
 * scheduler, and a settings file in a temporary directory.
 */
abstract class SettingsMirrorTestBase {

    static final String HUE_KEY = "FAKE-HUE-APPLICATION-KEY-7f3a91";

    static final String ADMIN_PASSWORD = "FAKE-ADMIN-PASSWORD-55d2e0";

    static final String DATASOURCE_URL = "jdbc:postgresql://db:5432/cinelight?password=FAKE-DS-PASSWORD-1c8b";

    @TempDir
    Path dir;

    Path file;

    FakeSettingsRepository repository;

    PlatformTransactionManager transactionManager;

    TransactionTemplate transaction;

    SimpleTransactionStatus status;

    final ArgumentCaptor<Runnable> checkTask = ArgumentCaptor.forClass(Runnable.class);

    MutableClock clock;

    TaskScheduler scheduler;

    ScheduledFuture<?> future;

    SettingsMirror mirror;

    LogCapture log;

    final AtomicInteger restarts = new AtomicInteger();

    @BeforeEach
    public void setUp() throws IOException {
        file = dir.resolve("application.properties");
        write("# Hue", "hue.hub-address=1.1.1.1", "sse.heartbeat-interval=10000",
                "plex.movie-play-enabled=true",
                "hue.application-key=" + HUE_KEY, "app.admin.password=" + ADMIN_PASSWORD,
                "spring.datasource.url=" + DATASOURCE_URL);
        repository = new FakeSettingsRepository();
        transactionManager = mock(PlatformTransactionManager.class);
        transaction = new TransactionTemplate(transactionManager);
        status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(transaction)).thenReturn(status);
        clock = new MutableClock();
        future = mock(ScheduledFuture.class);
        scheduler = mock(TaskScheduler.class, invocation -> future);
        mirror = newMirror(new FileSystemResource(file));
        mirror.onSchemaMissing(restarts::incrementAndGet);
        log = new LogCapture(SettingsMirror.class);
    }

    @AfterEach
    public void tearDown() {
        log.close();
    }

    SettingsMirror newMirror(Resource resource) {
        PropertiesRepository properties = PropertiesRepositories.over(new MockEnvironment(), resource);
        return new SettingsMirror(repository, properties, transaction, scheduler, clock);
    }

    void write(String... lines) throws IOException {
        Files.write(file, List.of(lines));
    }

    static PropertiesUpdatedEvent saved(String key, String value) {
        return new PropertiesUpdatedEvent("test", Map.of(key, value));
    }

    void edit(String from, String to) throws IOException {
        Files.writeString(file, Files.readString(file).replace(from, to));
    }
}
