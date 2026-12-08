package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.studio.dialog.Button;
import dev.voldechse.replayframework.studio.dialog.Dialogs;
import dev.voldechse.replayframework.studio.dialog.layout.Canvas;
import dev.voldechse.replayframework.studio.dialog.layout.Entry;
import dev.voldechse.replayframework.studio.dialog.layout.Pager;
import dev.voldechse.replayframework.studio.dialog.layout.Screen;
import dev.voldechse.replayframework.studio.dialog.layout.ScreenClick;
import dev.voldechse.replayframework.studio.dialog.layout.Stepper;
import dev.voldechse.replayframework.studio.dialog.layout.Toggle;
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
    private static final int PAGE = 4;

    /** The chosen filter and page, and the values of the controls. */
    public record State(int filter, int page, boolean mine, int days) {
    }

    @Override
    public State initialState(Player player) {
        return new State(0, 0, false, 7);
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
        Canvas.Area menu = canvas.region("menu")
                .header(Component.translatable("replay-studio.ui-test.menu.item"));
        for (int i = 0; i < FILTERS.size(); i++) {
            int filter = i;
            menu.add(Entry.of(Component.translatable(FILTERS.get(i)),
                            actions.change(current -> new State(filter, 0, current.mine(), current.days())))
                    .selected(filter == state.filter()));
        }
        menu.footer(Entry.of(Component.translatable("replay-studio.ui-test.form.item"),
                click -> click.show(form())));

        Canvas.Area content = canvas.region("content")
                .header(Component.translatable(FILTERS.get(state.filter())));
        content.add(
                new Toggle(Component.translatable("replay-studio.ui-test.filter-mine.item"), state.mine(),
                        actions.change(current ->
                                new State(current.filter(), current.page(), !current.mine(), current.days()))),
                new Stepper(Component.translatable("replay-studio.ui-test.form-days.item"), state.days(), 1, 30,
                        days -> actions.change(current ->
                                new State(current.filter(), current.page(), current.mine(), days))));
        int first = state.page() * PAGE;
        for (int i = first; i < Math.min(first + PAGE, ENTRIES); i++) {
            int number = i + 1;
            content.add(Entry.of(entry(number), click -> click.open(new Details(number)))
                    .tooltip(Component.translatable("replay-studio.ui-test.open.hover")));
        }
        content.footer(new Pager(state.page(), (ENTRIES + PAGE - 1) / PAGE,
                page -> actions.change(current ->
                        new State(current.filter(), page, current.mine(), current.days()))));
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
                canvas.region("menu").header(Component.translatable("replay-studio.ui-test.menu.item"))
                    .footer(Entry.of(Component.translatable("replay-studio.ui-test.back.item"), ScreenClick::back));
            canvas.region("content").header(entry(number))
                    .add(Entry.of(Component.translatable("replay-studio.ui-test.mark.item"),
                            actions.change(current -> !current)).selected(marked));
        }
    }
}
