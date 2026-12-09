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
     * @param under for a bar or a mark: the row whose segments it is set against, or null
     * @param segment the index of the first of those segments
     * @param last the index of the last of them, for a bar
     * @param inset for a bar: units it keeps from the sides of the segments
     * @param mark whether it is an image at the right edge of the segment instead of a bar behind it
     */
    public record Sprite(String name, int x, Row under, int segment, int last, int inset, boolean mark) {

        public Sprite(String name, int x) {
            this(name, x, null, 0, 0, 0, false);
        }
    }

    /** Where a text sits in the width of its segment. */
    public enum Align {
        START, CENTER, END
    }

    /** The width of a segment that is as wide as its text. */
    public static final int NATURAL = -1;

    /**
     * A part of a row.
     *
     * @param text what it shows
     * @param width its width in units, 0 to take what the others leave, or {@link #NATURAL}
     * @param tooltip shown while pointing at it, or null
     * @param action what a click does, or null
     * @param align where the text sits in the width
     * @param line whether it is a line across its width instead of a text
     * @param pad units of room on both sides of a natural width
     * @param copy text a click puts on the clipboard, or null
     */
    public record Segment(Component text, int width, Component tooltip, Consumer<Navigation> action,
            Align align, boolean line, int pad, String copy) {

        public static Segment of(ComponentLike text) {
            return new Segment(text.asComponent(), 0, null, null, Align.START, false, 0, null);
        }

        /** A thin line across the width it is given, with a little room on both sides. */
        public static Segment rule() {
            return new Segment(Component.empty(), 0, null, null, Align.START, true, 0, null);
        }

        public Segment width(int units) {
            return new Segment(text, units, tooltip, action, align, line, pad, copy);
        }

        /** As wide as its text. */
        public Segment natural() {
            return width(NATURAL);
        }

        /** Room on both sides of the text, which counts for a natural width. */
        public Segment pad(int units) {
            return new Segment(text, width, tooltip, action, align, line, units, copy);
        }

        /** A click puts the text on the clipboard. */
        public Segment copying(String value) {
            return new Segment(text, width, tooltip, action, align, line, pad, value);
        }

        public Segment tooltip(ComponentLike value) {
            return new Segment(text, width, value == null ? null : value.asComponent(), action, align, line, pad, copy);
        }

        public Segment onClick(Consumer<Navigation> value) {
            return new Segment(text, width, tooltip, value, align, line, pad, copy);
        }

        public Segment centered() {
            return new Segment(text, width, tooltip, action, Align.CENTER, line, pad, copy);
        }

        /** Right aligned. */
        public Segment right() {
            return new Segment(text, width, tooltip, action, Align.END, line, pad, copy);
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

    /**
     * Puts a bar of the pack behind segments of another row, which is the line below this one: the
     * bar reaches above its own line, as the text sits high in a line.
     */
    public Row withBar(String name, Row under, int first, int last, int inset) {
        return with(new Sprite(name, 0, under, first, last, inset, false));
    }

    /** Puts an image of the pack on the right edge of a segment of the row below. */
    public Row withMark(String name, Row under, int segment) {
        return with(new Sprite(name, 0, under, segment, segment, 0, true));
    }

    private Row with(Sprite sprite) {
        List<Sprite> all = new java.util.ArrayList<>(sprites);
        all.add(sprite);
        return new Row(segments, indent, all);
    }

    public Row indented(int units) {
        return new Row(segments, units, sprites);
    }
}
