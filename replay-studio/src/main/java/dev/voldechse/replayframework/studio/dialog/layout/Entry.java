package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.ComponentLike;

/**
 * A clickable row.
 *
 * <pre>{@code Entry.of(label, action).selected(true).tooltip(hint)}</pre>
 *
 * @param label what it shows
 * @param action what a click does
 * @param marked whether it is selected
 * @param hint shown while pointing at it, or null
 * @param indent units it starts further right
 */
public record Entry(ComponentLike label, Consumer<ScreenClick> action, boolean marked, ComponentLike hint,
        int indent) implements Element {

    public static Entry of(ComponentLike label, Consumer<ScreenClick> action) {
        return new Entry(label, action, false, null, 0);
    }

    public Entry selected(boolean value) {
        return new Entry(label, action, value, hint, indent);
    }

    public Entry tooltip(ComponentLike value) {
        return new Entry(label, action, marked, value, indent);
    }

    /** Moves it right, below the entry before. */
    public Entry indented() {
        return new Entry(label, action, marked, hint, 8);
    }

    @Override
    public List<Row> rows() {
        return List.of(new Row(List.of(Row.Segment.of(label).tooltip(hint).onClick(action)), marked, indent));
    }
}
