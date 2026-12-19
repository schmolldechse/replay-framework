package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Element;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.ComponentLike;

/**
 * A clickable line.
 *
 * @param label what it shows
 * @param action what a click does
 * @param hint shown while pointing at it, or null
 */
public record Entry(ComponentLike label, Consumer<Navigation> action, ComponentLike hint) implements Element {

    public static Entry of(ComponentLike label, Consumer<Navigation> action) {
        return new Entry(label, action, null);
    }

    public Entry tooltip(ComponentLike value) {
        return new Entry(label, action, value);
    }

    @Override
    public List<Row> rows() {
        return List.of(Row.of(Row.Segment.of(label).tooltip(hint).onClick(action)));
    }
}
