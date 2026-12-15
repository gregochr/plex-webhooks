package gregochr.services.events;

import gregochr.services.events.model.PlaybackEvent;
import gregochr.commands.execution.PlexCommand;
import gregochr.commands.PlexEvent;
import gregochr.commands.PlexMediaType;
import gregochr.services.plex.dto.PlexMetadataDto;
import gregochr.services.plex.dto.PlexPayloadDto;
import gregochr.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@DisplayName("Playback Service history writer")
public class PlaybackServiceWriterTest extends PlaybackServiceTestBase {

    @DisplayName("A recorded media event is offered to the writer, after it has been broadcast")
    @Test
    public void mediaEventIsOfferedToWriter() {
        PlaybackHistoryWriter writer = mock(PlaybackHistoryWriter.class);
        PlaybackService target = serviceWith(new MutableClock(), Optional.of(writer));

        PlaybackEvent event = target.process(episodeCommand(PlexEvent.PLAY), episodePayload("media.play"), RAW,
                "plex");

        InOrder order = Mockito.inOrder(sseService, writer);
        order.verify(sseService).broadcast(event);
        order.verify(writer).offer(event);
    }

    @DisplayName("A non-media event is not offered to the writer")
    @Test
    public void nonMediaEventIsNotOffered() {
        PlaybackHistoryWriter writer = mock(PlaybackHistoryWriter.class);
        PlaybackService target = serviceWith(new MutableClock(), Optional.of(writer));

        target.process(new PlexCommand("library.new", PlexMediaType.MOVIE),
                new PlexPayloadDto("library.new", new PlexMetadataDto("Heat", 1, "movie")),
                "{\"event\":\"library.new\"}", "plex");

        verify(writer, never()).offer(eventCaptor.capture());
    }
}
