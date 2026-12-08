package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * A number with buttons to count it down and up.
 *
 * @param label what the number counts
 * @param value current number
 * @param min lowest number
 * @param max highest number
 * @param set the action that sets the number, usually with {@link ScreenClick.Actions#change}
 */
public record Stepper(ComponentLike label, int value, int min, int max, IntFunction<Consumer<ScreenClick>> set)
        implements Element {

    @Override
    public List<Row> rows() {
        return List.of(Row.of(
                Row.Segment.of(label),
                Row.Segment.of(Component.text("-")).width(16).onClick(set.apply(Math.max(min, value - 1))),
                Row.Segment.of(Component.text(value)).width(28),
                Row.Segment.of(Component.text("+")).width(16).onClick(set.apply(Math.min(max, value + 1)))));
    }
}
