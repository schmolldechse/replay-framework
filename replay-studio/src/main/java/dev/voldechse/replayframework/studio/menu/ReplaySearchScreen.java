package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Controls;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import dev.voldechse.replayframework.studio.gui.element.Block;
import dev.voldechse.replayframework.studio.gui.element.Heading;
import dev.voldechse.replayframework.studio.gui.element.Track;
import dev.voldechse.replayframework.studio.menu.ReplayListScreen.Availability;
import dev.voldechse.replayframework.studio.menu.ReplayListScreen.Length;
import dev.voldechse.replayframework.studio.menu.ReplayListScreen.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.ACCENT;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;
import static dev.voldechse.replayframework.studio.menu.MenuText.muted;

/**
 * The search with its filters. The values are set by clicking and take effect with the button, and
 * so does the text of the field, which is lost when a value is clicked after it was typed.
 */
final class ReplaySearchScreen implements Screen<ReplaySearchScreen.Search> {

    private static final String FIELD = "query";

    /** Width of what the track of a value fits, from the sides of the panel. */
    private static final int CONTENT = 296;

    /**
     * What the dialog sets.
     *
     * @param text the text searched for
     * @param privileged whether the status can be filtered
     */
    record Search(String text, Period period, Length length, Availability availability, boolean privileged) {

        Search with(Period value) {
            return new Search(text, value, length, availability, privileged);
        }

        Search with(Length value) {
            return new Search(text, period, value, availability, privileged);
        }

        Search with(Availability value) {
            return new Search(text, period, length, value, privileged);
        }

        Search cleared() {
            return new Search("", Period.ALL, Length.ALL, Availability.AVAILABLE, privileged);
        }
    }

    private final Search initial;
    private final Function<Search, Consumer<Navigation>> search;

    /**
     * @param initial what the list has now
     * @param search makes the action that applies what was set to the list
     */
    ReplaySearchScreen(Search initial, Function<Search, Consumer<Navigation>> search) {
        this.initial = initial;
        this.search = search;
    }

    @Override
    public Search initialState(Player player) {
        return initial;
    }

    @Override
    public ComponentLike title(Search state) {
        return key("replay-studio.gui.search-window.title");
    }

    @Override
    public String layout(Search state) {
        return "search";
    }

    @Override
    public ComponentLike closeLabel(Search state) {
        return key("replay-studio.gui.menu-close.button");
    }

    @Override
    public void render(Search state, Canvas canvas, Navigation.Actions<Search> actions) {
        canvas.region("head").add(
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-dialog.title").color(INK)))),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-dialog.subtitle").color(MUTED)))));
        Canvas.Area body = canvas.region("body");
        group(body, "replay-studio.gui.filter-period-section.title", Period.values(), state.period(),
                p -> p.key, Search::with, actions);
        body.skip(1);
        group(body, "replay-studio.gui.filter-length-section.title", Length.values(), state.length(),
                l -> l.key, Search::with, actions);
        if (state.privileged()) {
            body.skip(1);
            group(body, "replay-studio.gui.filter-status-section.title", Availability.values(), state.availability(),
                    v -> v.key, Search::with, actions);
        }
        body.skip(1);
        body.add(() -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-explain.message").color(MUTED)))),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-reset.message").color(MUTED)))));
    }

    /** A filter: its heading with a track of the values below it, which share the width. */
    private static <E> void group(Canvas.Area area, String titleKey, E[] values, E chosen,
            Function<E, String> key, BiFunction<Search, E, Search> change, Navigation.Actions<Search> actions) {
        List<Row.Segment> segments = new ArrayList<>();
        int on = 0;
        int width = CONTENT / values.length;
        for (int i = 0; i < values.length; i++) {
            E value = values[i];
            boolean isChosen = value.equals(chosen);
            on = isChosen ? i : on;
            segments.add(Row.Segment.of(key(key.apply(value)).color(isChosen ? ACCENT : MUTED))
                    .width(i == values.length - 1 ? 0 : width).centered()
                    .onClick(actions.change(s -> change.apply(s, value))));
        }
        Row labels = new Row(segments, 0, List.of());
        Row heading = Heading.of(muted(key(titleKey))).rows().getFirst();
        area.add(Block.of(Track.on(heading, labels, 0, on), labels));
    }

    @Override
    public void controls(Search state, Controls controls, Navigation.Actions<Search> actions) {
        controls.textInput(FIELD, key("replay-studio.gui.search-field.title"), state.text(), 64)
                .button(key("replay-studio.gui.search-apply.button"), ButtonStyle.PRIMARY, (click, entered) -> {
                    click.back();
                    search.apply(new Search(entered.text(FIELD).strip(), state.period(), state.length(),
                            state.availability(), state.privileged())).accept(click);
                })
                .button(key("replay-studio.gui.search-clear.button"), ButtonStyle.PLAIN, (click, entered) -> {
                    click.back();
                    search.apply(state.cleared()).accept(click);
                })
                .button(key("replay-studio.gui.menu-back.button"), ButtonStyle.PLAIN, (click, entered) -> click.back());
    }
}
