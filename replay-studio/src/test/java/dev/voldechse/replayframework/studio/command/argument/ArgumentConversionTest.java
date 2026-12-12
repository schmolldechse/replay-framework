package dev.voldechse.replayframework.studio.command.argument;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ArgumentConversionTest {

    @Test
    void aTimeIsSecondsOrAClock() throws CommandSyntaxException {
        DurationArgument position = DurationArgument.position();

        assertEquals(Duration.ofMillis(90_500), position.convert("90.5"));
        assertEquals(Duration.ofSeconds(90), position.convert("1:30"));
        assertEquals(Duration.ofSeconds(3723), position.convert("1:02:03"));
        assertEquals(Duration.ZERO, position.convert("0"));
    }

    @Test
    void whatIsNoTimeIsRefused() {
        for (String text : new String[] {"", "-1", "+1", "1:60", "60:00", "1:2:3:4", "soon", "1e3"}) {
            assertThrows(CommandSyntaxException.class, () -> DurationArgument.position().convert(text), text);
        }
        assertThrows(CommandSyntaxException.class, () -> DurationArgument.length().convert("0:00"));
    }

    @Test
    void aSpeedIsOneOfItsFactors() throws CommandSyntaxException {
        assertEquals(PlaybackSpeed.QUARTER, new PlaybackSpeedArgument().convert("0.25"));
        assertThrows(CommandSyntaxException.class, () -> new PlaybackSpeedArgument().convert("3"));
    }
}
