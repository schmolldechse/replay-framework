package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Element;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.format.TextColor;

/**
 * A setting with a choice of values: an icon, the name in bold with a short description below it,
 * and the values in one track to the right, level with the name. Three lines.
 *
 * @param icon name of the icon in the pack, which is the image {@code ic_<icon>}
 * @param title the name
 * @param description what it sets, in a few words
 * @param choices the values, from left to right
 * @param chosen index of the chosen value
 * @param on colour of the text of the chosen value
 * @param off colour of the text of the others
 */
public record Setting(String icon, Component title, Component description, List<Choice> choices, int chosen,
        TextColor on, TextColor off) implements Element {

    /** Units the texts start further right than the content, to leave room for the icon. */
    public static final int ICON = 14;

    /** Where the icon sits, from the left edge of the region. */
    private static final int ICON_X = 6;

    /**
     * One value.
     *
     * @param label what it is called
     * @param pick what a click on it does
     */
    public record Choice(Component label, Consumer<Navigation> pick) {
    }

    public Setting {
        choices = List.copyOf(choices);
    }

    @Override
    public List<Row> rows() {
        List<Row.Segment> segments = new ArrayList<>();
        segments.add(Row.Segment.of(title.decorate(TextDecoration.BOLD)));
        for (int i = 0; i < choices.size(); i++) {
            Choice choice = choices.get(i);
            segments.add(Row.Segment.of(choice.label().color(i == chosen ? on : off)).natural().pad(6)
                    .onClick(choice.pick()));
        }
        Row labels = new Row(segments, ICON, List.of());
        // The images hang from the line above the labels, so that they reach above the text.
        Row top = Track.on(Row.blank().withSprite("ic_" + icon, ICON_X), labels, 1, chosen + 1);
        Row hint = Row.of(Row.Segment.of(description)).indented(ICON);
        return List.of(top, labels, hint);
    }
}
