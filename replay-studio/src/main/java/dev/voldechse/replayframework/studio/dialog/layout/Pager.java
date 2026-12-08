package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.kyori.adventure.text.Component;

/**
 * Buttons to the page before and after, around the position.
 *
 * @param page current page, from 0
 * @param pages number of pages
 * @param open the action that shows a page, usually with {@link ScreenClick.Actions#change}
 */
public record Pager(int page, int pages, IntFunction<Consumer<ScreenClick>> open) implements Element {

    @Override
    public List<Row> rows() {
        int count = Math.max(pages, 1);
        return List.of(Row.of(
                Row.Segment.of(Component.text("<")).width(24).onClick(open.apply(Math.floorMod(page - 1, count))),
                Row.Segment.of(Component.text((page + 1) + " / " + count)).width(48),
                Row.Segment.of(Component.text(">")).width(24).onClick(open.apply((page + 1) % count))));
    }
}
