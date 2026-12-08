package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * One line of a region: texts side by side, each of which can be clicked. Elements are made of
 * rows.
 *
 * @param segments from left to right
 * @param selected whether the row is marked
 * @param indent units the content starts further right
 */
public record Row(List<Segment> segments, boolean selected, int indent) {

    /**
     * A part of a row.
     *
     * @param text what it shows
     * @param width its width, or 0 to take what the others leave
     * @param tooltip shown while pointing at it, or null
     * @param action what a click does, or null
     */
    public record Segment(Component text, int width, Component tooltip, Consumer<ScreenClick> action) {

        public static Segment of(ComponentLike text) {
            return new Segment(text.asComponent(), 0, null, null);
        }

        public Segment width(int units) {
            return new Segment(text, units, tooltip, action);
        }

        public Segment tooltip(ComponentLike value) {
            return new Segment(text, width, value == null ? null : value.asComponent(), action);
        }

        public Segment onClick(Consumer<ScreenClick> value) {
            return new Segment(text, width, tooltip, value);
        }
    }

    public Row {
        segments = List.copyOf(segments);
    }

    public static Row of(Segment... segments) {
        return new Row(List.of(segments), false, 0);
    }
}
