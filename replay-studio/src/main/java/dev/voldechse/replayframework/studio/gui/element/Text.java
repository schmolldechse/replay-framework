package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Element;
import dev.voldechse.replayframework.studio.gui.Row;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * Plain text of one line.
 *
 * @param text what it shows
 */
public record Text(ComponentLike text) implements Element {

    public static Text empty() {
        return new Text(Component.empty());
    }

    @Override
    public List<Row> rows() {
        return List.of(Row.of(Row.Segment.of(text)));
    }
}
