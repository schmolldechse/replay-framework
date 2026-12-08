package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.ComponentLike;

/**
 * What a screen draws on: the regions of the layout, filled row by row. The first row of each is
 * its header. Adding more rows than fit fails, so page long lists with {@link Area#remaining()}.
 *
 * <p>Texts are measured on the server: translations must be known to it, so the client's own
 * keys such as {@code gui.back} cannot be used.
 */
public final class Canvas {

    private final Map<String, Area> areas = new LinkedHashMap<>();

    Canvas(LayoutSpec spec) {
        spec.regions().forEach(region -> areas.put(region.name(), new Area(spec.rows())));
    }

    /** The region of that name in the layout. */
    public Area region(String name) {
        Area area = areas.get(name);
        if (area == null) {
            throw new IllegalArgumentException("No region " + name + "; the layout has " + areas.keySet());
        }
        return area;
    }

    /** The rows of one region. */
    public static final class Area {

        private final int rows;
        private final List<Row> body = new ArrayList<>();
        private Row header;
        private Row footer;

        private Area(int rows) {
            this.rows = rows;
        }

        /** The title in the header row. */
        public Area header(ComponentLike text) {
            header = Row.of(Row.Segment.of(text));
            return this;
        }

        /** Adds elements below each other. */
        public Area add(Element... elements) {
            for (Element element : elements) {
                List<Row> added = element.rows();
                if (added.size() > remaining()) {
                    throw new IllegalStateException("A region holds " + (rows - 1) + " rows below its header");
                }
                body.addAll(added);
            }
            return this;
        }

        /** Puts an element of one row at the bottom. */
        public Area footer(Element element) {
            List<Row> added = element.rows();
            if (added.size() != 1 || footer == null && remaining() == 0) {
                throw new IllegalStateException("The footer is one row, which must be left");
            }
            footer = added.getFirst();
            return this;
        }

        /** Rows that can still be added. */
        public int remaining() {
            return rows - 1 - body.size() - (footer == null ? 0 : 1);
        }

        Row row(int index) {
            if (index == 0) {
                return header;
            }
            if (footer != null && index == rows - 1) {
                return footer;
            }
            return index <= body.size() ? body.get(index - 1) : null;
        }
    }
}
