package dev.voldechse.replayframework.studio.ui;

import java.util.Optional;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarkerStyleTest {

    @Test
    void aMarkerWithoutAStyleHasTheDefaultColour() {
        assertEquals(MarkerStyle.DEFAULT, MarkerStyle.color(Optional.empty()));
    }

    @Test
    void readsANamedAndAHexColour() {
        assertEquals(NamedTextColor.RED, MarkerStyle.color(Optional.of("<red>")));
        assertEquals(TextColor.color(0xFF8800), MarkerStyle.color(Optional.of("<#ff8800>")));
    }

    @Test
    void aGradientTakesItsFirstColour() {
        assertEquals(NamedTextColor.RED, MarkerStyle.color(Optional.of("<gradient:red:gold>")));
    }

    @Test
    void aTagThatDoesNotColourIsIgnored() {
        assertEquals(MarkerStyle.DEFAULT, MarkerStyle.color(Optional.of("<bold>")));
        assertEquals(MarkerStyle.DEFAULT, MarkerStyle.color(Optional.of("<click:run_command:/stop>")));
    }

    @Test
    void textThatIsNotMiniMessageGivesTheDefault() {
        assertEquals(MarkerStyle.DEFAULT, MarkerStyle.color(Optional.of("<red")));
    }
}
