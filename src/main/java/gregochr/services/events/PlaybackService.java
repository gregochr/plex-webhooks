package gregochr.services.events;

import gregochr.services.events.model.NowPlaying;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexCommandConfig;
import gregochr.commands.PlexOutcome;
import gregochr.lights.DaylightGate;
import gregochr.lights.PlaybackLights;
import gregochr.services.config.ConfigService;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import gregochr.services.sse.SseService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

/**
 * The one pipeline every Plex event goes through, whether it came from the Plex webhook or the Debug endpoint:
 * run the command, record what happened, then broadcast it. Executing first means the broadcast carries the outcome.
 *
 * <p>Assigning the id, appending to the history, updating the now-playing state and broadcasting happen in one
 * critical section, so two concurrent webhooks can never be recorded in one order and broadcast in another. The Hue
 * call itself runs outside the lock.
 *
 * <p>When a database is configured, each recorded event is then handed to the {@link PlaybackHistoryWriter}, which
 * stores it on its own thread: the webhook never waits on the database.
 */
@Service
public class PlaybackService {
    private static final Logger LOGGER = LogManager.getLogger(PlaybackService.class);

    /** Ids start at milliseconds-since-epoch times this, leaving room for 1,000 events in one millisecond. */
    private static final long ID_PER_MILLI = 1000;

    private static final PlexMetadataDto NO_METADATA = new PlexMetadataDto(null, 0, null);

    private final PlaybackLights playbackLights;
    private final ConfigService configService;
    private final PlexCommandConfig plexCommandConfig;
    private final DaylightGate daylightGate;
    private final SseService sseService;
    private final PlexPayloadSanitizer sanitizer;
    private final PlaybackHistory history;
    private final Clock clock;
    private final EventQueue queue;
    private final Optional<PlaybackHistoryWriter> writer;
    private final Object lock = new Object();
    private long nextId = 1;
    private volatile NowPlaying nowPlaying = NowPlaying.idle();

    /** A service whose {@link #submit} runs each event at once on the caller's thread (tests). */
    public PlaybackService(PlaybackLights playbackLights, ConfigService configService,
            PlexCommandConfig plexCommandConfig, DaylightGate daylightGate, SseService sseService,
            PlexPayloadSanitizer sanitizer, PlaybackHistory history, Clock clock,
            Optional<PlaybackHistoryWriter> writer) {
        this(playbackLights, configService, plexCommandConfig, daylightGate, sseService, sanitizer, history, clock,
                writer, EventQueue.inline());
    }

    /**
     * Creates the service as Spring wires it, with the queue that runs submitted events in order.
     *
     * @param playbackLights runs lighting commands
     * @param configService supplies the Hue integration flag
     * @param plexCommandConfig says which commands are enabled for each media type
     * @param daylightGate says whether it is light enough that a play or resume leaves the lights alone
     * @param sseService broadcasts each recorded event and the new now-playing state
     * @param sanitizer cleans incoming payloads before they are recorded
     * @param history the in-memory event history
     * @param clock supplies event timestamps and ids
     * @param writer the database writer, present only when a database is configured
     * @param queue runs submitted events one at a time
     */
    @Autowired
    public PlaybackService(PlaybackLights playbackLights, ConfigService configService,
            PlexCommandConfig plexCommandConfig, DaylightGate daylightGate, SseService sseService,
            PlexPayloadSanitizer sanitizer, PlaybackHistory history, Clock clock,
            Optional<PlaybackHistoryWriter> writer, EventQueue queue) {
        this.queue = queue;
        this.playbackLights = playbackLights;
        this.configService = configService;
        this.plexCommandConfig = plexCommandConfig;
        this.daylightGate = daylightGate;
        this.sseService = sseService;
        this.sanitizer = sanitizer;
        this.history = history;
        this.clock = clock;
        this.writer = writer;
    }

    /**
     * Queues one event: it runs, is recorded and is broadcast on the playback queue's thread, in arrival order, and
     * the caller does not wait. When the queue is full the event is not run: it is recorded as {@code FAILED}, as
     * any other failure of the lights is, and a warning says so.
     *
     * @param command    the command to run
     * @param payload    the parsed payload
     * @param rawPayload the payload as JSON text
     * @param source     {@code plex} or {@code debug}
     * @return the recorded event, once it has run
     */
    public CompletableFuture<PlaybackEvent> submit(PlexCommand command, PlexPayloadDto payload, String rawPayload,
            String source) {
        CompletableFuture<PlaybackEvent> result = new CompletableFuture<>();
        boolean queued = queue.offer(() -> {
            try {
                result.complete(process(command, payload, rawPayload, source));
            } catch (Throwable t) {
                // Whoever waits (the Debug endpoint) must always be released, even by an Error.
                result.completeExceptionally(t);
                if (t instanceof Error error) {
                    throw error;
                }
                LOGGER.warn("[ Plex event {} could not be recorded: {} ]", command.getEvent(), t.getMessage());
            }
        }, () -> result.completeExceptionally(new CancellationException("The playback queue was shut down")));
        if (!queued) {
            // The event is dropped and only recorded, so it is recorded after later events that were queued. A
            // dropped stop leaves its session open until the film's own end time passes (PlaybackLights).
            LOGGER.warn("[ The playback queue is full or shut down ({} events fit), so Plex event {} was dropped ]",
                    EventQueue.CAPACITY, command.getEvent());
            result.complete(record(command, payload, rawPayload, source, PlexOutcome.of(PlexOutcome.Kind.FAILED)));
        }
        return result;
    }

    /**
     * Runs, records and broadcasts one event on the caller's thread; the webhook uses {@link #submit}. A
     * {@link RuntimeException} from the Hue path is logged and recorded as
     * {@code FAILED}; it never propagates, so the Plex webhook still answers 200.
     *
     * @param command    the command to run
     * @param payload    the parsed payload, for the title, year, player and so on
     * @param rawPayload the payload as JSON text; sanitised before it is stored or broadcast
     * @param source     {@code plex} or {@code debug}
     * @return the recorded event
     */
    public PlaybackEvent process(PlexCommand command, PlexPayloadDto payload, String rawPayload, String source) {
        return record(command, payload, rawPayload, source, runCommand(command));
    }

    private PlaybackEvent record(PlexCommand command, PlexPayloadDto payload, String rawPayload, String source,
            PlexOutcome outcome) {
        String cleanPayload = sanitizer.sanitise(rawPayload);
        PlexMetadataDto metadata = payload.metadata() != null ? payload.metadata() : NO_METADATA;
        String mediaType = command.getMediaType() != null ? command.getMediaType().getType() : metadata.type();
        String player = payload.player() != null ? payload.player().title() : null;

        PlaybackEvent event;
        synchronized (lock) {
            // The clock-derived floor keeps ids unique across restarts (they are the table's primary key) and below
            // JavaScript's MAX_SAFE_INTEGER; the max() keeps them strictly increasing within a millisecond and if
            // the clock steps back.
            long id = Math.max(nextId, clock.millis() * ID_PER_MILLI);
            nextId = id + 1;
            event = new PlaybackEvent(
                    id,
                    clock.instant().toString(),
                    command.getEvent(),
                    mediaType,
                    metadata.title(),
                    metadata.grandparentTitle(),
                    metadata.parentIndex(),
                    metadata.index(),
                    metadata.year(),
                    player,
                    outcome.kind(),
                    outcome.sceneId(),
                    source,
                    cleanPayload);
            if (event.isMedia()) {
                history.add(event);
                nowPlaying = nowPlaying.apply(event, command.getPlexEvent());
            }
            sseService.broadcast(event);
            if (event.isMedia()) {
                sseService.broadcastNowPlaying(nowPlaying);
            }
        }
        if (event.isMedia()) {
            writer.ifPresent(w -> w.offer(event));
        }
        return event;
    }

    /**
     * Makes sure the next id is at least {@code minimum}. Called when the database becomes ready, with one more than
     * the largest stored id, so a clock that went backwards can never mint an id that is already stored.
     */
    public void raiseNextId(long minimum) {
        synchronized (lock) {
            nextId = Math.max(nextId, minimum);
        }
    }

    /** The recorded media events, newest first. */
    public List<PlaybackEvent> recent(int limit) {
        return history.newestFirst(limit);
    }

    /**
     * The current now-playing state, updated with each recorded media event.
     *
     * @return the latest snapshot; idle until the first media event
     */
    public NowPlaying nowPlaying() {
        return nowPlaying;
    }

    private PlexOutcome runCommand(PlexCommand command) {
        try {
            return command.run(playbackLights, configService, plexCommandConfig, daylightGate);
        } catch (RuntimeException e) {
            LOGGER.warn("[ Plex command {} failed: {} ]", command, e.getMessage());
            return PlexOutcome.of(PlexOutcome.Kind.FAILED);
        }
    }
}
