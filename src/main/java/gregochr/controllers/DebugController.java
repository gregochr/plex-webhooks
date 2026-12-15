package gregochr.controllers;

import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.commands.PlexOutcome;
import gregochr.lights.Playback;
import gregochr.services.events.model.PlaybackEvent;
import gregochr.services.events.PlaybackService;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import gregochr.services.plex.dto.PlexPlayerDto;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends a test event down the same pipeline as a real Plex webhook, so it runs the scene, is recorded in the history
 * and is broadcast to dashboards (marked {@code source: debug}).
 */
@RestController
@RequestMapping("/api/debug")
public class DebugController {
    private static final Logger LOGGER = LogManager.getLogger(DebugController.class);
    private static final String PLAYER_NAME = "CineLight debug";
    private static final JsonMapper OBJECT_MAPPER = JsonMapper.builder().build();

    /** The longest the Debug endpoint waits for its event to run behind the others on the playback queue. */
    private static final Duration WAIT = Duration.ofSeconds(60);

    private final PlaybackService playbackService;
    private final Duration wait;

    /**
     * Creates the controller with the production wait of 60 seconds for the playback queue.
     *
     * @param playbackService the queue the debug event is submitted to
     */
    @Autowired
    public DebugController(PlaybackService playbackService) {
        this(playbackService, WAIT);
    }

    DebugController(PlaybackService playbackService, Duration wait) {
        this.playbackService = playbackService;
        this.wait = wait;
    }

    /**
     * Runs one debug command: {@code POST /api/debug/{command}} with optional {@code type} (default {@code movie})
     * and {@code title}. The command is submitted to the playback queue and the call waits for its outcome, then
     * answers with the command, type, whether a scene was applied or restored, the outcome name and the event id.
     * Answers 504 if the queue stays busy past the wait and 503 if it is shut down.
     *
     * @param command the event to simulate, such as {@code play} or {@code stop}
     * @param type the media type, defaulting to {@code movie}
     * @param title the title to report; a default is used when blank or absent
     * @return the result as a map
     */
    @PostMapping("/{command}")
    public Map<String, Object> triggerCommand(
            @PathVariable String command,
            @RequestParam(defaultValue = "movie") String type,
            @RequestParam(required = false) String title) {

        PlexMediaType mediaType = PlexMediaType.fromType(type).orElse(null);
        String eventTitle = title != null && !title.isBlank() ? title : defaultTitle(command);
        PlexCommand plexCommand = createCommand(command, eventTitle, mediaType);
        LOGGER.info("[ Debug: Triggering {} command with type: {} ]", plexCommand, type);

        PlexPayloadDto payload = new PlexPayloadDto(plexCommand.getEvent(),
                new PlexMetadataDto(eventTitle, 0, type), new PlexPlayerDto(PLAYER_NAME));
        PlaybackEvent event = await(playbackService.submit(plexCommand, payload, syntheticPayload(payload), "debug"));

        return Map.of("command", command, "type", type, "success", event.outcome() == PlexOutcome.Kind.SCENE_APPLIED
                || event.outcome() == PlexOutcome.Kind.RESTORED,
                "outcome", event.outcome().name(), "id", event.id());
    }

    private PlaybackEvent await(CompletableFuture<PlaybackEvent> queued) {
        try {
            return queued.orTimeout(wait.toMillis(), TimeUnit.MILLISECONDS).join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof TimeoutException) {
                throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "The event queue is busy");
            }
            throw e;
        } catch (CancellationException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The event queue was shut down");
        }
    }

    /** A payload of the same shape Plex sends, built by Jackson so a title can never break out of the JSON. */
    private static String syntheticPayload(PlexPayloadDto payload) {
        return OBJECT_MAPPER.writeValueAsString(Map.of(
                "event", payload.event(),
                "Player", Map.of("title", payload.player().title()),
                "Metadata", Map.of("type", payload.metadata().type(), "title", payload.metadata().title(),
                        "duration", payload.metadata().duration())));
    }

    /** A debug event only recalls a scene: it has no item, so it stays outside any real playback's session. */
    private static PlexCommand createCommand(String command, String title, PlexMediaType mediaType) {
        return switch (command) {
            case "play" -> recallOnly(PlexEvent.PLAY, title, mediaType);
            case "stop" -> recallOnly(PlexEvent.STOP, title, mediaType);
            case "pause" -> recallOnly(PlexEvent.PAUSE, title, mediaType);
            case "resume" -> recallOnly(PlexEvent.RESUME, title, mediaType);
            case "scrobble" -> recallOnly(PlexEvent.SCROBBLE, title, mediaType);
            default -> new PlexCommand(command, mediaType);
        };
    }

    private static PlexCommand recallOnly(PlexEvent event, String title, PlexMediaType mediaType) {
        return new PlexCommand(event, title, 0, mediaType, Playback.unknown(), false, true);
    }

    private static String defaultTitle(String command) {
        return switch (command) {
            case "play" -> "Debug Play Command Test";
            case "stop" -> "Debug Stop Command Test";
            case "pause" -> "Debug Pause Test";
            case "resume" -> "Debug Resume Test";
            case "scrobble" -> "Debug Scrobble Test";
            default -> "Debug " + command + " Test";
        };
    }
}
