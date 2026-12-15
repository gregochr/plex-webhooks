package gregochr.commands;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Plex Outcome Tests")
public class PlexOutcomeTest {

    @DisplayName("Only an applied scene and a started restore count as applied")
    @ParameterizedTest
    @EnumSource(PlexOutcome.Kind.class)
    public void isAppliedForTheTwoKindsThatChangedTheLights(PlexOutcome.Kind kind) {
        boolean expected = kind == PlexOutcome.Kind.SCENE_APPLIED || kind == PlexOutcome.Kind.RESTORED;

        assertEquals(expected, PlexOutcome.of(kind).isApplied(), kind.name());
    }

    @DisplayName("applied names the scene and restored names none")
    @Test
    public void factoriesSetTheKindAndScene() {
        PlexOutcome applied = PlexOutcome.applied("lounge_film");
        PlexOutcome restored = PlexOutcome.restored();

        assertEquals(PlexOutcome.Kind.SCENE_APPLIED, applied.kind());
        assertEquals("lounge_film", applied.sceneId());
        assertTrue(applied.isApplied());
        assertEquals(PlexOutcome.Kind.RESTORED, restored.kind());
        assertNull(restored.sceneId());
        assertNull(PlexOutcome.of(PlexOutcome.Kind.FAILED).sceneId());
    }
}
