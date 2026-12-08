package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.studio.dialog.Button;
import dev.voldechse.replayframework.studio.dialog.Dialogs;
import dev.voldechse.replayframework.studio.dialog.layout.Canvas;
import dev.voldechse.replayframework.studio.dialog.layout.Screen;
import dev.voldechse.replayframework.studio.dialog.layout.ScreenClick;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.Player;

/** Placeholder screens to try the dialog kit in game; the replay list replaces them. */
public final class DialogShowcase implements Screen<DialogShowcase.State> {

    private static final List<String> FILTERS = List.of(
            "replay-studio.ui-test.filter-all.item",
            "replay-studio.ui-test.filter-mine.item",
            "replay-studio.ui-test.filter-recent.item");
    private static final int ENTRIES = 17;
    private static final int PAGE = 6;

    /** The chosen filter and page. */
    public record State(int filter, int page) {
    }

    @Override
    public State initialState(Player player) {
        return new State(0, 0);
    }

    @Override
    public ComponentLike title(State state) {
        return Component.translatable("replay-studio.ui-test.main.title");
    }

    @Override
    public ComponentLike closeLabel(State state) {
        return Component.translatable("replay-studio.ui-test.close.item");
    }

    @Override
    public void render(State state, Canvas canvas, ScreenClick.Actions<State> actions) {
        canvas.menu().header(Component.translatable("replay-studio.ui-test.menu.item"));
        for (int i = 0; i < FILTERS.size(); i++) {
            int filter = i;
            canvas.menu().button(Component.translatable(FILTERS.get(i)), filter == state.filter(), null,
                    actions.change(current -> new State(filter, 0)));
        }
        canvas.menu().footer(Component.translatable("replay-studio.ui-test.form.item"),
                click -> click.show(form()));

        canvas.content().header(Component.translatable(FILTERS.get(state.filter())));
        int first = state.page() * PAGE;
        for (int i = first; i < Math.min(first + PAGE, ENTRIES); i++) {
            int number = i + 1;
            canvas.content().button(entry(number), false,
                    Component.translatable("replay-studio.ui-test.open.hover"),
                    click -> click.open(new Details(number)));
        }
        int pages = (ENTRIES + PAGE - 1) / PAGE;
        canvas.content().footer(Component.translatable("replay-studio.ui-test.next-page.item",
                        Argument.string("page", String.valueOf(state.page() + 1)),
                        Argument.string("pages", String.valueOf(pages))),
                actions.change(current -> new State(current.filter(), (current.page() + 1) % pages)));
    }

    private static Component entry(int number) {
        return Component.translatable("replay-studio.ui-test.entry.item",
                Argument.string("number", String.valueOf(number)));
    }

    /** A form built from the client's own widgets. */
    private static Dialogs.Confirm form() {
        return Dialogs.confirm(Component.translatable("replay-studio.ui-test.form.title"))
                .textInput("name", Component.translatable("replay-studio.ui-test.form-name.item"))
                .toggle("mine", Component.translatable("replay-studio.ui-test.filter-mine.item"), false)
                .slider("days", Component.translatable("replay-studio.ui-test.form-days.item"), 1, 30, 1)
                .yes(Button.run(Component.translatable("gui.done"), click -> click.player().sendMessage(
                        Component.translatable("replay-studio.ui-test.form-result.message",
                                Argument.string("name", click.text("name")),
                                Argument.string("mine", String.valueOf(click.bool("mine"))),
                                Argument.string("days", String.valueOf((int) click.number("days")))))))
                .no(Button.close(Component.translatable("gui.cancel")));
    }

    private record Details(int number) implements Screen<Boolean> {

        @Override
        public Boolean initialState(Player player) {
            return false;
        }

        @Override
        public ComponentLike title(Boolean marked) {
            return entry(number);
        }

        @Override
        public ComponentLike closeLabel(Boolean marked) {
            return Component.translatable("replay-studio.ui-test.close.item");
        }

        @Override
        public void render(Boolean marked, Canvas canvas, ScreenClick.Actions<Boolean> actions) {
                canvas.menu().header(Component.translatable("replay-studio.ui-test.menu.item"))
                    .footer(Component.translatable("replay-studio.ui-test.back.item"), ScreenClick::back);
            canvas.content().header(entry(number))
                    .button(Component.translatable("replay-studio.ui-test.mark.item"), marked, null,
                            actions.change(current -> !current));
        }
    }
}
