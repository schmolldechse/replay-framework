package dev.voldechse.replayframework.studio.gui;

import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * One line of 9 units in a region: texts side by side, each of which can be clicked. Elements
 * are made of rows.
 *
 * @param segments from left to right
 * @param indent units the content starts further right
 * @param sprites images drawn from this line downwards, behind the text of it and the lines below
 */
public record Row(List<Segment> segments, int indent, List<Sprite> sprites) {

    /**
     * An image of the pack.
     *
     * @param name its name in the manifest
     * @param x left edge, from the region's left edge
     */
    public record Sprite(String name, int x) {
    }

    /**
     * A part of a row.
     *
     * @param text what it shows
     * @param width its width, or 0 to take what the others leave
     * @param tooltip shown while pointing at it, or null
     * @param action what a click does, or null
     * @param center whether the text sits in the middle of the width
     */
    public record Segment(Component text, int width, Component tooltip, Consumer<Navigation> action,
            boolean center) {

        public static Segment of(ComponentLike text) {
            return new Segment(text.asComponent(), 0, null, null, false);
        }

        public Segment width(int units) {
            return new Segment(text, units, tooltip, action, center);
        }

        public Segment tooltip(ComponentLike value) {
            return new Segment(text, width, value == null ? null : value.asComponent(), action, center);
        }

        public Segment onClick(Consumer<Navigation> value) {
            return new Segment(text, width, tooltip, value, center);
        }

        public Segment centered() {
            return new Segment(text, width, tooltip, action, true);
        }
    }

    public Row {
        segments = List.copyOf(segments);
        sprites = List.copyOf(sprites);
    }

    public static Row of(Segment... segments) {
        return new Row(List.of(segments), 0, List.of());
    }

    /** A line without text. */
    public static Row blank() {
        return of(Segment.of(Component.empty()));
    }

    public Row withSprite(String name, int x) {
        List<Sprite> all = new java.util.ArrayList<>(sprites);
        all.add(new Sprite(name, x));
        return new Row(segments, indent, all);
    }

    public Row indented(int units) {
        return new Row(segments, units, sprites);
    }
}
