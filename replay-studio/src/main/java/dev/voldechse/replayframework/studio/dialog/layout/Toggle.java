package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * A switch. The whole row flips it.
 *
 * @param label what is switched
 * @param on current value
 * @param flip changes the value, usually with {@link ScreenClick.Actions#change}
 */
public record Toggle(ComponentLike label, boolean on, Consumer<ScreenClick> flip) implements Element {

    @Override
    public List<Row> rows() {
        return List.of(Row.of(
                Row.Segment.of(label).onClick(flip),
                Row.Segment.of(Component.text(on ? "[x]" : "[ ]")).width(20).onClick(flip)));
    }
}
