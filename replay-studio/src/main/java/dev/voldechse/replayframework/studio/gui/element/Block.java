package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Element;
import dev.voldechse.replayframework.studio.gui.Row;
import java.util.List;

/**
 * Rows that belong together, for elements that are made of several lines and need no class of
 * their own.
 *
 * @param rows the lines, from top to bottom
 */
public record Block(List<Row> rows) implements Element {

    public Block {
        rows = List.copyOf(rows);
    }

    /** One line without anything on it. */
    public static Block blank() {
        return new Block(List.of(Row.blank()));
    }

    public static Block of(Row... rows) {
        return new Block(List.of(rows));
    }
}
