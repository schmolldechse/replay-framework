package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.i18n.StudioTranslations;
import dev.voldechse.replayframework.studio.gui.layout.Strip;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaybackStatusLayoutTest {

    private static final Key FONT = Key.key("replay_studio", "gui");

    /** A pack of the overlay's images, each a glyph of its own whose width is the one of the image. */
    private static final Map<Integer, Integer> WIDTHS = new HashMap<>();
    private static final Layouts LAYOUTS = layouts();

    private static Layouts layouts() {
        Map<String, Layouts.Image> images = new HashMap<>();
        int[] code = {0xE400};
        List<String[]> wanted = new ArrayList<>();
        wanted.add(new String[] {"ovbl", "4"});
        wanted.add(new String[] {"ovbr", "4"});
        for (int bit = 0; bit < Layouts.BAR_BITS; bit++) {
            for (String prefix : List.of("ovbm", "ovtm", "ovfm")) {
                wanted.add(new String[] {prefix + bit, String.valueOf(1 << bit)});
            }
        }
        wanted.add(new String[] {"ovk", "2"});
        for (String name : List.of("pause", "play", "ended", "buffer", "failed")) {
            wanted.add(new String[] {"ovi_" + name, "10"});
        }
        for (int frame = 0; frame < PlaybackStatusLayout.SPINNER_FRAMES; frame++) {
            wanted.add(new String[] {"ovs" + frame, "18"});
        }
        for (String[] image : wanted) {
            int width = Integer.parseInt(image[1]);
            String glyph = new String(Character.toChars(code[0]));
            WIDTHS.put(code[0]++, width);
            images.put(image[0], new Layouts.Image(image[0], width, 18, 18, List.of(glyph)));
        }
        return new Layouts(FONT, Map.of(), images, Map.of());
    }

    private static StudioTranslations translations;

    @BeforeAll
    static void register() {
        translations = StudioTranslations.register();
    }

    @AfterAll
    static void unregister() {
        translations.close();
    }

    private static PlaybackSnapshot snapshot(PlaybackStatus status, int position) {
        return new PlaybackSnapshot(Duration.ofSeconds(position), Duration.ofSeconds(206), PlaybackSpeed.NORMAL,
                status, Duration.ZERO, Duration.ZERO);
    }

    /** Where the cursor ends when the client lays the component out. */
    private static int advance(Component component, Strip strip) {
        int[] cursor = {0};
        walk(component, strip, cursor);
        return cursor[0];
    }

    private static void walk(Component component, Strip strip, int[] cursor) {
        if (component instanceof net.kyori.adventure.text.TextComponent text && !text.content().isEmpty()) {
            if (FONT.equals(text.font())) {
                text.content().codePoints().forEach(character -> {
                    if (character >= 0xE120 && character < 0xE130) {
                        cursor[0] -= 1 << (character - 0xE120);
                    } else if (character >= 0xE100 && character < 0xE110) {
                        cursor[0] += 1 << (character - 0xE100);
                    } else {
                        cursor[0] += WIDTHS.get(character) + 1;
                    }
                });
            } else {
                cursor[0] += strip.width(Component.text(text.content()), Locale.ENGLISH);
            }
        }
        component.children().forEach(child -> walk(child, strip, cursor));
    }

    @Test
    void everyStateIsAsWideAsTheBandSoThatTheActionBarCentresIt() {
        PlaybackStatusLayout layout = new PlaybackStatusLayout(LAYOUTS);
        Strip strip = new Strip(LAYOUTS);
        for (PlaybackStatus status : PlaybackStatus.values()) {
            Component component = layout.component(snapshot(status, 83), Locale.ENGLISH);
            assertEquals(200, advance(component, strip), status.toString());
        }
    }

    @Test
    void showsThePositionAndTheDurationAndTheSpeedWhilePlaying() {
        String text = PlainTextComponentSerializer.plainText().serialize(
                new PlaybackStatusLayout(LAYOUTS).component(snapshot(PlaybackStatus.PLAYING, 83), Locale.ENGLISH));
        assertTrue(text.contains("1:23 / 3:26"), text);
        assertTrue(text.contains("1x"), text);
    }

    private static PlaybackMarkers.Tick tick(int seconds, net.kyori.adventure.text.format.TextColor color) {
        return new PlaybackMarkers.Tick(new dev.voldechse.replayframework.api.marker.Marker(
                Duration.ofSeconds(seconds), Key.key("test", "kill"),
                dev.voldechse.replayframework.api.document.node.Document.empty(), java.util.Optional.empty()), color);
    }

    @Test
    void aMarkerDrawsATickInItsColourAndKeepsTheBandItsWidth() {
        PlaybackStatusLayout layout = new PlaybackStatusLayout(LAYOUTS);
        Strip strip = new Strip(LAYOUTS);
        net.kyori.adventure.text.format.TextColor red = net.kyori.adventure.text.format.TextColor.color(0xFF0000);
        Component component = layout.component(snapshot(PlaybackStatus.PLAYING, 83), Locale.ENGLISH,
                List.of(tick(30, red), tick(30, red), tick(206, red)));

        String glyph = LAYOUTS.image("ovk").rows().getFirst();
        List<Component> ticks = new ArrayList<>();
        collect(component, glyph, ticks);
        // Two markers on one column draw once.
        assertEquals(2, ticks.size());
        assertEquals(red, ticks.getFirst().color());
        assertEquals(200, advance(component, strip));
    }

    private static void collect(Component component, String glyph, List<Component> found) {
        if (component instanceof net.kyori.adventure.text.TextComponent text && text.content().equals(glyph)) {
            found.add(component);
        }
        component.children().forEach(child -> collect(child, glyph, found));
    }

    @Test
    void aReplayWithoutMarkersDrawsNoTick() {
        Component component = new PlaybackStatusLayout(LAYOUTS)
                .component(snapshot(PlaybackStatus.PLAYING, 83), Locale.ENGLISH, List.of());
        List<Component> ticks = new ArrayList<>();
        collect(component, LAYOUTS.image("ovk").rows().getFirst(), ticks);
        assertTrue(ticks.isEmpty());
    }

    @Test
    void anEmptyAndAFullTrackBothDraw() {
        PlaybackStatusLayout layout = new PlaybackStatusLayout(LAYOUTS);
        layout.component(snapshot(PlaybackStatus.PLAYING, 0), Locale.ENGLISH);
        layout.component(snapshot(PlaybackStatus.ENDED, 206), Locale.ENGLISH);
    }

    @Test
    void theSpinnerTurnsThroughAllFramesAndWrapsAround() {
        PlaybackStatusLayout layout = new PlaybackStatusLayout(LAYOUTS);
        Strip strip = new Strip(LAYOUTS);
        java.util.Set<Component> frames = new java.util.HashSet<>();
        for (int frame = 0; frame < PlaybackStatusLayout.SPINNER_FRAMES; frame++) {
            Component spinner = layout.spinner(frame);
            // It moves the cursor past itself, so that the subtitle is centred on it.
            assertEquals(19, advance(spinner, strip));
            frames.add(spinner);
        }
        assertEquals(PlaybackStatusLayout.SPINNER_FRAMES, frames.size());
        assertEquals(layout.spinner(0), layout.spinner(PlaybackStatusLayout.SPINNER_FRAMES));
        assertEquals(layout.spinner(11), layout.spinner(-1));
    }
}
