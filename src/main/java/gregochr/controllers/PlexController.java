package gregochr.controllers;

import gregochr.commands.execution.PlexCommand;
import gregochr.commands.execution.PlexCommandFactory;
import gregochr.services.events.PlaybackService;
import gregochr.services.plex.dto.PlexPayloadDto;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** Receives Plex webhooks at {@code POST /plex} and hands each one to the playback queue. */
@RestController
public class PlexController {
    private static final Logger LOGGER = LogManager.getLogger(PlexController.class);
    private static final JsonMapper OBJECT_MAPPER = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            // Jackson 2 read a missing or null duration as 0; Plex omits it for some media, so it must not 500.
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .build();
    private final PlaybackService playbackService;

    /**
     * Creates the controller.
     *
     * @param playbackService the queue each webhook event is submitted to
     */
    public PlexController(PlaybackService playbackService) {
        this.playbackService = playbackService;
    }

    /**
     * Handles one Plex webhook, sent as multipart form data with a JSON {@code payload} part. Parses it into a command
     * and submits it to the playback queue, so the webhook is answered at once and the lights follow in arrival order.
     * A malformed payload surfaces as a 500 through the global exception handler.
     *
     * @param payload the JSON text Plex sent
     */
    @RequestMapping(value = "/plex", method = RequestMethod.POST, consumes = { "multipart/form-data" } )
    public void plexEvent(@RequestParam String payload) {
        PlexPayloadDto bean = OBJECT_MAPPER.readerFor(PlexPayloadDto.class).readValue(payload);
        PlexCommand command = new PlexCommandFactory(bean).getPlexCommand();

        // Only what the lights need: the payload carries the account name, player address and device ids.
        LOGGER.info("[ Plex event {} for {} {} ]", command.getEvent(),
                command.getMediaType() != null ? command.getMediaType().getType() : "unknown type",
                bean.metadata() != null ? bean.metadata().ratingKey() : null);

        // Handed to the playback queue: the webhook answers at once, the lights follow in arrival order.
        playbackService.submit(command, bean, payload, "plex");
    }
}
