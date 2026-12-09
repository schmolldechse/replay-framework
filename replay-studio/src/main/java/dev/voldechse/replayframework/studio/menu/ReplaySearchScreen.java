package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Controls;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;

/** A text field for the search; the entered text reaches the server with the button. */
final class ReplaySearchScreen implements Screen<String> {

    private static final String FIELD = "query";

    private final String current;
    private final Function<String, Consumer<Navigation>> search;

    /**
     * @param current the text searched for now
     * @param search makes the action that applies a text to the list
     */
    ReplaySearchScreen(String current, Function<String, Consumer<Navigation>> search) {
        this.current = current;
        this.search = search;
    }

    @Override
    public String initialState(Player player) {
        return current;
    }

    @Override
    public ComponentLike title(String state) {
        return key("replay-studio.gui.search-window.title");
    }

    @Override
    public String layout(String state) {
        return "search";
    }

    @Override
    public ComponentLike closeLabel(String state) {
        return key("replay-studio.gui.menu-close.button");
    }

    @Override
    public void render(String state, Canvas canvas, Navigation.Actions<String> actions) {
        canvas.region("head").add(
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-heading.title").color(INK)))),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-hint.subtitle").color(MUTED)))));
        canvas.region("body").add(
                dev.voldechse.replayframework.studio.gui.element.Block.blank(),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-explain.message").color(MUTED)))),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-reset.message").color(MUTED)))));
    }

    @Override
    public void controls(String state, Controls controls, Navigation.Actions<String> actions) {
        controls.textInput(FIELD, key("replay-studio.gui.search-field.title"), state, 64)
                .button(key("replay-studio.gui.search-apply.button"), ButtonStyle.PRIMARY, (click, entered) -> {
                    click.back();
                    search.apply(entered.text(FIELD).strip()).accept(click);
                })
                .button(key("replay-studio.gui.menu-back.button"), ButtonStyle.PLAIN, (click, entered) -> click.back());
    }
}
