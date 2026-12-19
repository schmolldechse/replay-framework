package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Element;
import dev.voldechse.replayframework.studio.gui.Row;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.ComponentLike;

/**
 * The title of a section of a region, with a thin line running from it to the right edge or to
 * the count that ends the line.
 *
 * @param title the name of the section
 * @param count shown at the right end of the line, or null
 */
public record Heading(ComponentLike title, ComponentLike count) implements Element {

    public static Heading of(ComponentLike title) {
        return new Heading(title, null);
    }

    public Heading count(ComponentLike value) {
        return new Heading(title, value);
    }

    @Override
    public List<Row> rows() {
        List<Row.Segment> segments = new ArrayList<>();
        segments.add(Row.Segment.of(title).natural());
        segments.add(Row.Segment.rule());
        if (count != null) {
            segments.add(Row.Segment.of(count).natural());
        }
        return List.of(new Row(segments, 0, List.of()));
    }
}
