package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.gui.layout.Strip;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;

/**
 * Builds the playback overlay of the action bar: a dark band with the state, the time, the speed
 * and a thin track. The band is behind the text, so that the text is readable on every background.
 * The images come from the pack (see {@code art/overlay/pieces.ts}).
 */
final class PlaybackStatusLayout {

    /** Width of the band. */
    private static final int WIDTH = 200;
    /** Room between the band's edge and what it holds. */
    private static final int INSET = 6;
    private static final int ICON = 10;
    private static final int TEXT_X = INSET + ICON + 5;
    private static final int TRACK_WIDTH = WIDTH - 2 * INSET;
    /** Width of a marker, a dot on the track. */
    private static final int TICK = 5;

    private static final TextColor INK = TextColor.color(0xF0EFEC);
    private static final TextColor INK2 = TextColor.color(0xC3C2B7);
    private static final TextColor WARN = TextColor.color(0xFAB219);
    private static final TextColor BAD = TextColor.color(0xF08080);

    private final Strip strip;

    PlaybackStatusLayout(Layouts layouts) {
        this.strip = new Strip(Objects.requireNonNull(layouts, "layouts"));
    }

    Component component(PlaybackSnapshot snapshot, Locale locale) {
        return component(snapshot, locale, List.of());
    }

    Component component(PlaybackSnapshot snapshot, Locale locale, List<PlaybackMarkers.Tick> ticks) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(ticks, "ticks");
        Component time = strip.render(Component.text(formatTime(snapshot.position()) + " / "
                + formatTime(snapshot.duration()), INK), locale);
        Component note = strip.render(note(snapshot), locale);
        int timeWidth = strip.width(time, locale);
        int noteWidth = strip.width(note, locale);
        int noteX = WIDTH - INSET - noteWidth;
        int filled = filledWidth(snapshot);
        return Component.text()
                .append(strip.bar("ovb", 0, WIDTH))
                .append(strip.image(icon(snapshot.status()), INSET))
                .append(strip.fill("ovt", INSET, TRACK_WIDTH))
                .append(strip.fill("ovf", INSET, filled))
                .append(ticks(snapshot.duration(), ticks))
                .append(strip.space(TEXT_X)).append(time)
                .append(strip.space(noteX - TEXT_X - timeWidth)).append(note)
                // The bar ends at its width, so that the action bar centres it.
                .append(strip.space(WIDTH - noteX - noteWidth))
                .build();
    }

    /** One dot on the track for each marker. If two markers are in the same column, the first one is drawn. */
    private Component ticks(Duration duration, List<PlaybackMarkers.Tick> ticks) {
        if (ticks.isEmpty() || duration.isZero()) {
            return Component.empty();
        }
        TextComponent.Builder out = Component.text();
        Set<Integer> drawn = new HashSet<>();
        for (PlaybackMarkers.Tick tick : ticks) {
            double progress = tick.marker().at().toNanos() / (double) duration.toNanos();
            int x = INSET + (int) Math.round(Math.max(0.0D, Math.min(1.0D, progress)) * (TRACK_WIDTH - TICK));
            if (drawn.add(x)) {
                out.append(strip.tinted("ovk", x, tick.color()));
            }
        }
        return out.build();
    }

    /** Frames of the spinner. */
    static final int SPINNER_FRAMES = 12;

    /** One frame of the spinner that shows while the replay loads. */
    Component spinner(int frame) {
        return strip.inline("ovs" + Math.floorMod(frame, SPINNER_FRAMES));
    }

    private static String icon(PlaybackStatus status) {
        return switch (status) {
            case PLAYING -> "ovi_pause";
            case PAUSED, PREPARING -> "ovi_play";
            case BUFFERING -> "ovi_buffer";
            case ENDED -> "ovi_ended";
            case FAILED, CLOSED -> "ovi_failed";
        };
    }

    /** The speed while it plays, else what is the matter. */
    private static Component note(PlaybackSnapshot snapshot) {
        return switch (snapshot.status()) {
            case PAUSED -> Component.translatable("replay-studio.gui.overlay-paused.message", INK2);
            case BUFFERING -> Component.translatable("replay-studio.gui.overlay-buffering.message", WARN);
            case ENDED -> Component.translatable("replay-studio.gui.overlay-ended.message", INK2);
            case FAILED, CLOSED -> Component.translatable("replay-studio.gui.overlay-failed.message", BAD);
            case PLAYING, PREPARING -> Component.text(formatSpeed(snapshot), INK2);
        };
    }

    private static int filledWidth(PlaybackSnapshot snapshot) {
        Duration duration = snapshot.duration();
        if (duration.isZero()) {
            return TRACK_WIDTH;
        }
        double progress = snapshot.position().toNanos() / (double) duration.toNanos();
        return (int) Math.round(Math.max(0.0D, Math.min(1.0D, progress)) * TRACK_WIDTH);
    }

    private static String formatTime(Duration duration) {
        long seconds = Math.max(0L, duration.toSeconds());
        long hours = seconds / 3600;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, seconds % 3600 / 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String formatSpeed(PlaybackSnapshot snapshot) {
        double multiplier = snapshot.speed().multiplier();
        return multiplier < 1.0D
                ? String.format(Locale.ROOT, "%.2fx", multiplier)
                : String.format(Locale.ROOT, "%.0fx", multiplier);
    }
}
