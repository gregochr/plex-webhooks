package gregochr.services.sse;

import gregochr.services.ScheduledTaskManager;
import gregochr.services.config.PropertiesUpdatedEvent;
import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongFunction;

/**
 * Keeps the open server-sent-events connections from dashboards and broadcasts playback, configuration and
 * device-status events to them, with a periodic heartbeat to keep idle connections alive.
 */
@Service
public class SseService {
    private static final Logger LOGGER = LogManager.getLogger(SseService.class);
    private static final JsonMapper OBJECT_MAPPER = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            // Jackson 3 serialises a bean with no properties as {}; keep Jackson 2's refusal, so a payload that
            // cannot be represented is dropped rather than broadcast as an empty object.
            .enable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .build();
    private static final long SSE_TIMEOUT = 24 * 60 * 60 * 1000L; // 24 hours

    private final Map<String, SseClient> clients = new ConcurrentHashMap<>();
    private final ScheduledTaskManager scheduledTaskManager;
    private final Clock clock;
    private final LongFunction<SseEmitter> emitterFactory;
    private final Executor dispatcher;
    private final ExecutorService ownDispatcher;

    /**
     * Creates the service as Spring wires it, with real {@link SseEmitter}s.
     *
     * @param intervalMs the heartbeat interval in milliseconds, from {@code sse.heartbeat-interval}
     * @param taskScheduler runs the heartbeat
     * @param clock stamps each client's connection time
     */
    @Autowired
    public SseService(@Value("${sse.heartbeat-interval}") long intervalMs, TaskScheduler taskScheduler,
            Clock clock) {
        this(intervalMs, taskScheduler, clock, SseEmitter::new, newDispatcher());
    }

    /** Lets tests supply the emitters, so they can record what is sent and simulate a failing client. */
    SseService(long intervalMs, TaskScheduler taskScheduler, Clock clock,
            LongFunction<SseEmitter> emitterFactory) {
        this(intervalMs, taskScheduler, clock, emitterFactory, null);
    }

    /**
     * As above, with the dispatcher that sends the broadcast events. Null sends on the calling thread, which is
     * what the tests of the sending itself want; otherwise it must be a single-threaded executor, so that events
     * leave in the order they were queued.
     */
    SseService(long intervalMs, TaskScheduler taskScheduler, Clock clock,
            LongFunction<SseEmitter> emitterFactory, ExecutorService ordered) {
        this.clock = clock;
        this.emitterFactory = emitterFactory;
        this.ownDispatcher = ordered;
        this.dispatcher = ordered == null ? Runnable::run : ordered;
        this.scheduledTaskManager = new ScheduledTaskManager(taskScheduler, clock,
                intervalMs, "sse.heartbeat-interval", "heartbeat", this::heartbeat, LOGGER);
    }

    /** Starts the heartbeat task once the bean is built. */
    @PostConstruct
    public void init() {
        scheduledTaskManager.start();
    }

    /** Stops the heartbeat task when the context shuts down. */
    @PreDestroy
    public void destroy() {
        scheduledTaskManager.shutdown();
        if (ownDispatcher != null) {
            ownDispatcher.shutdown();
        }
    }

    static ExecutorService newDispatcher() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sse-dispatcher");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Passes a saved-settings event on to the heartbeat task so a changed {@code sse.heartbeat-interval} applies
     * without a restart.
     *
     * @param event the event carrying the saved properties
     */
    @EventListener
    public void onPropertiesUpdated(PropertiesUpdatedEvent event) {
        scheduledTaskManager.onPropertiesUpdated(event);
    }

    /**
     * Opens a server-sent-events stream for a client. A connection already held for the same client id is closed
     * first. The client is removed when its stream completes, times out (after 24 hours) or fails, and is sent a
     * {@code connected} event straight away so the browser sees the stream open.
     *
     * @param clientId the id the client chose, so a reconnect replaces its old stream
     * @param userAgent the client's {@code User-Agent} header, kept for diagnostics
     * @param ipAddress the client's remote address, kept for diagnostics
     * @return the emitter the controller returns as the response
     */
    public SseEmitter subscribe(String clientId, String userAgent, String ipAddress) {
        // Close any existing connection for this client (reconnect scenario)
        SseClient existingClient = this.clients.remove(clientId);
        if (existingClient != null) {
            LOGGER.info("SSE client reconnecting: {}", clientId);
            existingClient.emitter().complete();
        }

        SseEmitter emitter = emitterFactory.apply(SSE_TIMEOUT);

        emitter.onCompletion(() -> removeIfSameEmitter(clientId, emitter, "completion"));

        emitter.onTimeout(() -> removeIfSameEmitter(clientId, emitter, "timeout"));

        emitter.onError(e -> removeIfSameEmitter(clientId, emitter, "error: " + e.getMessage()));

        SseClient client = new SseClient(clientId, emitter, userAgent, ipAddress, clock.instant());
        clients.put(clientId, client);
        LOGGER.info("SSE client connected: {}. Total clients: {}", clientId, clients.size());

        // Send initial event to trigger browser's onopen
        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data("{}", MediaType.APPLICATION_JSON));
        } catch (IOException e) {
            LOGGER.info("Failed to send initial event: {}", e.getMessage());
        }

        return emitter;
    }

    /** Broadcasts a recorded Plex or Debug event as the default {@code message} event. */
    public void broadcast(PlaybackEvent event) {
        broadcastEvent("message", event);
    }

    /**
     * Broadcasts the now-playing state to every client as a {@code now-playing} event.
     *
     * @param nowPlaying the state to send
     */
    public void broadcastNowPlaying(NowPlaying nowPlaying) {
        broadcastEvent("now-playing", nowPlaying);
    }

    /**
     * Broadcasts the client configuration to every client as a {@code config} event.
     *
     * @param config the configuration object, serialised to JSON
     */
    public void broadcastConfig(Object config) {
        broadcastEvent("config", config);
    }

    /**
     * Broadcasts the Hue bridge status to every client as a {@code hue-status} event.
     *
     * @param status the status object, serialised to JSON
     */
    public void broadcastHueStatus(Object status) {
        broadcastEvent("hue-status", status);
    }

    /**
     * Broadcasts the Dirigera hub status to every client as a {@code dirigera-status} event.
     *
     * @param status the status object, serialised to JSON
     */
    public void broadcastDirigeraStatus(Object status) {
        broadcastEvent("dirigera-status", status);
    }

    private void broadcastEvent(String eventName, Object data) {
        LOGGER.info("Broadcasting '{}' event to {} clients", eventName, this.clients.size());

        String json;
        try {
            json = OBJECT_MAPPER.writeValueAsString(data);
        } catch (JacksonException e) {
            LOGGER.info("Failed to serialize event: {}", e.getMessage());
            return;
        }

        // Serialised and the recipients fixed here, queued in call order, sent by the one dispatcher: events reach
        // every client in the order they were broadcast, a client that connects while the dispatcher is backed up
        // gets only later events (it seeds its state from a snapshot), and a slow client holds up only the
        // dispatcher.
        List<Map.Entry<String, SseClient>> recipients = List.copyOf(this.clients.entrySet());
        dispatcher.execute(() -> recipients.forEach(entry -> sendIfCurrent(entry.getKey(), entry.getValue(),
                SseEmitter.event().name(eventName).data(json, MediaType.APPLICATION_JSON),
                "Failed to send to client {}, removing: {}")));
    }

    /**
     * Sends to a client captured earlier, unless it has since been replaced or removed (its emitter is then
     * completed, and sending to it would throw). A failed send removes that client only and never stops the
     * caller's loop over the other recipients.
     */
    private void sendIfCurrent(String clientId, SseClient client, SseEmitter.SseEventBuilder event,
            String failureMessage) {
        if (this.clients.get(clientId) != client) {
            return;
        }
        try {
            client.emitter().send(event);
        } catch (IOException | IllegalStateException e) {
            LOGGER.info(failureMessage, clientId, e.getMessage());
            this.clients.remove(clientId, client);
        }
    }

    public int getClientCount() {
        return this.clients.size();
    }

    SseClient getClient(String clientId) {
        return clients.get(clientId);
    }

    void removeIfSameEmitter(String clientId, SseEmitter emitter, String reason) {
        clients.computeIfPresent(clientId, (id, client) -> {
            if (client.emitter() == emitter) {
                LOGGER.info("SSE client disconnected ({}): {}", reason, clientId);
                return null;
            }
            return client;
        });
    }

    /**
     * Sends a {@code heartbeat} event to every connected client, dropping any that cannot be written to. Runs on the
     * {@code sse.heartbeat-interval} schedule; does nothing when no client is connected.
     */
    public void heartbeat() {
        if (this.clients.isEmpty()) {
            LOGGER.info("No clients to receive heartbeats");
            return;
        }
        LOGGER.info("Sending heartbeat to {} clients", this.clients.size());
        this.clients.forEach((clientId, client) -> {
            LOGGER.debug("Sending heartbeat to {}", clientId);
            sendIfCurrent(clientId, client,
                    SseEmitter.event().name("heartbeat").data("{}", MediaType.APPLICATION_JSON),
                    "Heartbeat failed for client {}, removing: {}");
        });
    }
}
