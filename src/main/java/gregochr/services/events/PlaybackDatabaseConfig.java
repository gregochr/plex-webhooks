package gregochr.services.events;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import gregochr.services.database.PostgresSettingsRepository;
import gregochr.services.config.PropertiesRepository;
import gregochr.services.database.SettingsMirror;
import gregochr.services.database.SettingsRepository;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.List;

/**
 * Everything database-related, created only when {@code spring.datasource.url} is set. Without it nothing here
 * exists (no {@code DataSource}, no writer) and playback history is memory-only, as before.
 *
 * <p>Spring Boot's {@code DataSourceAutoConfiguration} is excluded in {@code application.yml}, so no
 * {@code spring.datasource.hikari.*} key is bound: the pool is built here, in code. The pool never fails startup
 * ({@code initializationFailTimeout} -1) and gives up on a connection after 3 s, so a dead database costs a task
 * thread three seconds, never startup, a webhook or a health check.
 */
@Configuration
@ConditionalOnExpression("!'${spring.datasource.url:}'.isBlank()")
public class PlaybackDatabaseConfig {
    static final long CONNECTION_TIMEOUT_MS = 3000;
    static final long NEVER_FAIL_ON_STARTUP = -1;
    static final int MAX_POOL_SIZE = 4;

    /**
     * Defines the Hikari connection pool, built in code from {@code spring.datasource.url}, {@code username} and
     * {@code password}. It holds at most 4 connections, waits 3 s for one, and does not fail startup if the
     * database is down. Closed when the context shuts down.
     *
     * @param url the JDBC URL
     * @param username the database user, empty if none
     * @param password the database password, empty if none
     * @return the connection pool
     */
    @Bean(destroyMethod = "close")
    public HikariDataSource dataSource(@Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username:}") String username,
            @Value("${spring.datasource.password:}") String password) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("cinelight-db");
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(MAX_POOL_SIZE);
        config.setInitializationFailTimeout(NEVER_FAIL_ON_STARTUP);
        config.setConnectionTimeout(CONNECTION_TIMEOUT_MS);
        return new HikariDataSource(config);
    }

    /**
     * Defines the {@link JdbcClient} used by the repositories.
     *
     * @param dataSource the application's data source
     * @return a JDBC client over it
     */
    @Bean
    public JdbcClient jdbcClient(DataSource dataSource) {
        return JdbcClient.create(dataSource);
    }

    /**
     * Defines the Flyway instance that migrates the schema; the lifecycle bean runs it, retrying until it
     * succeeds.
     *
     * @param dataSource the application's data source
     * @return the configured Flyway
     */
    @Bean
    public Flyway flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).load();
    }

    /**
     * Defines the Postgres repository for playback events.
     *
     * @param jdbcClient the JDBC client over the pool
     * @return the playback event repository
     */
    @Bean
    public PlaybackEventRepository playbackEventRepository(JdbcClient jdbcClient) {
        return new PostgresPlaybackEventRepository(jdbcClient);
    }

    /**
     * Defines the asynchronous writer that stores playback events off the webhook thread.
     *
     * @param repository stores the events
     * @param clock the application clock, used to rate-limit warnings
     * @return the playback history writer
     */
    @Bean
    public PlaybackHistoryWriter playbackHistoryWriter(PlaybackEventRepository repository, Clock clock) {
        return new PlaybackHistoryWriter(repository, clock);
    }

    /**
     * Defines the listener that prepares playback history once the database is ready.
     *
     * @param repository stores and reads playback events
     * @param history the in-memory history to seed from the table
     * @param playbackService whose next id is raised past the stored ids
     * @param writer the asynchronous writer to mark ready
     * @param taskScheduler runs the retention task
     * @param clock the application clock
     * @return the playback ready listener
     */
    @Bean
    public PlaybackReadyListener playbackReadyListener(PlaybackEventRepository repository, PlaybackHistory history,
            PlaybackService playbackService, PlaybackHistoryWriter writer, TaskScheduler taskScheduler,
            Clock clock) {
        return new PlaybackReadyListener(repository, history, playbackService, writer, taskScheduler, clock);
    }

    /**
     * Defines the database copy of the settings.
     *
     * @param jdbcClient the JDBC client over the pool
     * @return the Postgres-backed settings repository
     */
    @Bean
    public SettingsRepository settingsRepository(JdbcClient jdbcClient) {
        return new PostgresSettingsRepository(jdbcClient);
    }

    /**
     * The transaction template comes from Spring Boot's {@code DataSourceTransactionManagerAutoConfiguration} and
     * {@code TransactionAutoConfiguration}, which still run here (only {@code DataSourceAutoConfiguration} is
     * excluded) and build a {@code DataSourceTransactionManager} on this context's single {@code DataSource}.
     * {@code PlaybackDatabaseTransactionTest} proves it exists with a database and not without one.
     */
    @Bean
    public SettingsMirror settingsMirror(SettingsRepository settingsRepository, PropertiesRepository properties,
            TransactionTemplate transactionTemplate, TaskScheduler taskScheduler, Clock clock) {
        return new SettingsMirror(settingsRepository, properties, transactionTemplate, taskScheduler, clock);
    }

    /** Playback first, settings second: written out here, not left to {@code @Order}. */
    @Bean
    public PlaybackDatabaseLifecycle playbackDatabaseLifecycle(Flyway flyway, PlaybackReadyListener playback,
            SettingsMirror settings, TaskScheduler taskScheduler, Clock clock) {
        return new PlaybackDatabaseLifecycle(flyway::migrate, List.of(playback, settings), taskScheduler, clock);
    }
}
