package dev.voldechse.replayframework.studio.gui;

import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The drawing area of a screen: the regions of the layout, filled line by line. Adding more lines
 * than fit fails, so page long lists by {@link Area#remaining()}.
 *
 * <p>Texts are measured on the server, so the translations they use must be known to it. Keys
 * only the client knows cannot be used.
 */
public final class Canvas {

    private final Map<String, Area> areas = new LinkedHashMap<>();

    public Canvas(Layouts.Layout layout) {
        layout.regions().forEach(region -> areas.put(region.name(), new Area(region.lines())));
    }

    /** The region of that name in the layout. */
    public Area region(String name) {
        Area area = areas.get(name);
        if (area == null) {
            throw new IllegalArgumentException("No region " + name + "; the layout has " + areas.keySet());
        }
        return area;
    }

    /** The lines of one region. */
    public static final class Area {

        private final int lines;
        private final List<Row> rows = new ArrayList<>();

        private Area(int lines) {
            this.lines = lines;
        }

        /** Adds elements below each other. */
        public Area add(Element... elements) {
            for (Element element : elements) {
                List<Row> added = element.rows();
                if (added.size() > remaining()) {
                    throw new IllegalStateException("A region of " + lines + " lines is full");
                }
                rows.addAll(added);
            }
            return this;
        }

        /** Leaves lines empty, which keeps what follows where it is. */
        public Area skip(int count) {
            for (int i = 0; i < count; i++) {
                add(() -> List.of(Row.blank()));
            }
            return this;
        }

        /** Lines that can still be added. */
        public int remaining() {
            return lines - rows.size();
        }

        /** Number of lines of the region. */
        public int lines() {
            return lines;
        }

        /** Sets a row at a line, which may be beyond the rows added so far. */
        public Area at(int line, Row row) {
            if (line < 0 || line >= lines) {
                throw new IllegalArgumentException("Line " + line + " is outside of " + lines);
            }
            while (rows.size() <= line) {
                rows.add(Row.blank());
            }
            rows.set(line, row);
            return this;
        }

        public Row row(int line) {
            return line >= 0 && line < rows.size() ? rows.get(line) : null;
        }
    }
}
