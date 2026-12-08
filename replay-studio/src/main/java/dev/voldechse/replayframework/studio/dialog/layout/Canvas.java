package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * What a screen draws on: a menu on the left and content on the right, row by row. The first row
 * of each side is its header. Adding more rows than fit fails, so page long lists with
 * {@link Column#remaining()}.
 *
 * <p>Texts are measured on the server: translations must be known to it, so the client's own
 * keys such as {@code gui.back} cannot be used.
 */
public final class Canvas {

    private final Column menu;
    private final Column content;
    private Component close = Component.text("Close");

    Canvas(LayoutSpec spec) {
        menu = new Column(spec.rows());
        content = new Column(spec.rows());
    }

    public Column menu() {
        return menu;
    }

    public Column content() {
        return content;
    }

    /** Label of the button below the panel, which closes the screens. */
    public void closeLabel(ComponentLike label) {
        close = label.asComponent();
    }

    Component close() {
        return close;
    }

    /** One row of a column. */
    record Cell(Component text, Component tooltip, boolean selected, int indent, Consumer<ScreenClick> action) {
    }

    /** One side of the panel. */
    public static final class Column {

        private final int rows;
        private final List<Cell> cells = new ArrayList<>();
        private Cell header;
        private Cell footer;

        private Column(int rows) {
            this.rows = rows;
        }

        /** The title in the header row. */
        public Column header(ComponentLike text) {
            header = new Cell(text.asComponent(), null, false, 0, null);
            return this;
        }

        /** Plain text. */
        public Column text(ComponentLike text) {
            return add(new Cell(text.asComponent(), null, false, 0, null));
        }

        /** An empty row. */
        public Column space() {
            return text(Component.empty());
        }

        public Column button(ComponentLike text, Consumer<ScreenClick> action) {
            return button(text, false, null, action);
        }

        /**
         * A clickable row.
         *
         * @param selected whether the row is marked
         * @param tooltip shown while pointing at it, or null
         */
        public Column button(ComponentLike text, boolean selected, ComponentLike tooltip,
                Consumer<ScreenClick> action) {
            return add(new Cell(text.asComponent(), tooltip == null ? null : tooltip.asComponent(),
                    selected, 0, action));
        }

        /** A clickable row indented below the one before. */
        public Column child(ComponentLike text, boolean selected, Consumer<ScreenClick> action) {
            return add(new Cell(text.asComponent(), null, selected, 8, action));
        }

        /** A clickable row at the bottom. */
        public Column footer(ComponentLike text, Consumer<ScreenClick> action) {
            if (footer == null && remaining() == 0) {
                throw new IllegalStateException("No row is left for the footer");
            }
            footer = new Cell(text.asComponent(), null, false, 0, action);
            return this;
        }

        /** Rows that can still be added. */
        public int remaining() {
            return rows - 1 - cells.size() - (footer == null ? 0 : 1);
        }

        private Column add(Cell cell) {
            if (remaining() == 0) {
                throw new IllegalStateException("A column holds " + (rows - 1) + " rows below its header");
            }
            cells.add(cell);
            return this;
        }

        Cell row(int index) {
            if (index == 0) {
                return header;
            }
            if (footer != null && index == rows - 1) {
                return footer;
            }
            return index <= cells.size() ? cells.get(index - 1) : null;
        }
    }
}
