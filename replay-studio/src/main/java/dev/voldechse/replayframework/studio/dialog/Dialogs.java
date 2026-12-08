package dev.voldechse.replayframework.studio.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.set.RegistrySet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;

/**
 * The dialogs the client knows, as fluent builders. None of them needs a resource pack.
 *
 * <pre>{@code
 * Dialogs.confirm(Component.translatable("myplugin.delete.title"))
 *         .text(Component.translatable("myplugin.delete.warning"))
 *         .yes(Button.run(Component.translatable("myplugin.delete.confirm"), click -> delete(click.player())))
 *         .no(Button.close(Component.translatable("gui.cancel")))
 *         .show(player);
 * }</pre>
 */
public final class Dialogs {

    private Dialogs() {
    }

    /**
     * A dialog without any button, for content that brings its own. It is a dialog list with no
     * dialogs; Escape closes it unless that is turned off.
     */
    public static Index bare(ComponentLike title) {
        return new Index(title);
    }

    /** A message with one button. */
    public static Notice notice(ComponentLike title) {
        return new Notice(title);
    }

    /** A question with two buttons. With inputs it is a form. */
    public static Confirm confirm(ComponentLike title) {
        return new Confirm(title);
    }

    /** A grid of buttons. */
    public static Menu menu(ComponentLike title) {
        return new Menu(title);
    }

    /** One button per dialog, each opening it. */
    public static Index index(ComponentLike title) {
        return new Index(title);
    }

    /** The links the server announces. */
    public static Links links(ComponentLike title) {
        return new Links(title);
    }

    /** See {@link Dialogs#notice}. */
    public static final class Notice extends DialogBuilder<Notice> {
        private Button button = Button.close(Component.translatable("gui.ok"));

        private Notice(ComponentLike title) {
            super(title);
        }

        public Notice button(Button value) {
            button = value;
            return this;
        }

        @Override
        DialogType type() {
            return DialogType.notice(button.build());
        }
    }

    /** See {@link Dialogs#confirm}. */
    public static final class Confirm extends DialogBuilder<Confirm> {
        private Button yes = Button.close(Component.translatable("gui.yes"));
        private Button no = Button.close(Component.translatable("gui.no"));

        private Confirm(ComponentLike title) {
            super(title);
        }

        public Confirm yes(Button value) {
            yes = value;
            return this;
        }

        public Confirm no(Button value) {
            no = value;
            return this;
        }

        @Override
        DialogType type() {
            return DialogType.confirmation(yes.build(), no.build());
        }
    }

    /**
     * A dialog whose buttons form a grid.
     *
     * @param <B> the concrete builder
     */
    public abstract static class Grid<B extends Grid<B>> extends DialogBuilder<B> {
        Button exit;
        int columns = 2;

        private Grid(ComponentLike title) {
            super(title);
        }

        @SuppressWarnings("unchecked")
        public B columns(int value) {
            columns = value;
            return (B) this;
        }

        /** A button below the grid. */
        @SuppressWarnings("unchecked")
        public B exit(Button value) {
            exit = value;
            return (B) this;
        }
    }

    /** See {@link Dialogs#menu}. */
    public static final class Menu extends Grid<Menu> {
        private final List<Button> buttons = new ArrayList<>();

        private Menu(ComponentLike title) {
            super(title);
        }

        public Menu button(Button value) {
            buttons.add(value);
            return this;
        }

        /** Adds one button per element. */
        public <T> Menu buttons(Iterable<T> elements, Function<T, Button> button) {
            elements.forEach(element -> buttons.add(button.apply(element)));
            return this;
        }

        @Override
        DialogType type() {
            return DialogType.multiAction(buttons.stream().map(Button::build).toList(),
                    exit == null ? null : exit.build(), columns);
        }
    }

    /** See {@link Dialogs#index}. */
    public static final class Index extends Grid<Index> {
        private final List<Dialog> dialogs = new ArrayList<>();
        private int buttonWidth = 150;

        private Index(ComponentLike title) {
            super(title);
        }

        /** Adds a dialog; its external title labels the button. */
        public Index dialog(Dialog value) {
            dialogs.add(value);
            return this;
        }

        public Index buttonWidth(int units) {
            buttonWidth = units;
            return this;
        }

        @Override
        DialogType type() {
            return DialogType.dialogList(RegistrySet.valueSet(RegistryKey.DIALOG, dialogs),
                    exit == null ? null : exit.build(), columns, buttonWidth);
        }
    }

    /** See {@link Dialogs#links}. */
    public static final class Links extends Grid<Links> {
        private int buttonWidth = 150;

        private Links(ComponentLike title) {
            super(title);
        }

        public Links buttonWidth(int units) {
            buttonWidth = units;
            return this;
        }

        @Override
        DialogType type() {
            return DialogType.serverLinks(exit == null ? null : exit.build(), columns, buttonWidth);
        }
    }
}
