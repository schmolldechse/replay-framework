package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * Plain text.
 *
 * @param text what it shows
 */
public record Text(ComponentLike text) implements Element {

    /** An empty row. */
    public static Text empty() {
        return new Text(Component.empty());
    }

    @Override
    public List<Row> rows() {
        return List.of(Row.of(Row.Segment.of(text)));
    }
}
