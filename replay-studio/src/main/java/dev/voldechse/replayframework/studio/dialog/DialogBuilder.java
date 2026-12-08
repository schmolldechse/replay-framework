package dev.voldechse.replayframework.studio.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * What every dialog has: title, content, inputs and behavior. Content and inputs appear in the
 * order they are added. What a method here does not cover, {@link #body(DialogBody)} and
 * {@link #input(DialogInput)} take from Paper directly.
 *
 * @param <B> the concrete builder
 */
public abstract class DialogBuilder<B extends DialogBuilder<B>> {

    private final ComponentLike title;
    private final List<DialogBody> body = new ArrayList<>();
    private final List<DialogInput> inputs = new ArrayList<>();
    private ComponentLike externalTitle;
    private boolean escape = true;
    private boolean pause;
    private DialogBase.DialogAfterAction after = DialogBase.DialogAfterAction.CLOSE;

    DialogBuilder(ComponentLike title) {
        this.title = Objects.requireNonNull(title, "title");
    }

    abstract DialogType type();

    @SuppressWarnings("unchecked")
    private B self() {
        return (B) this;
    }

    /** The label of buttons that open this dialog. */
    public B externalTitle(ComponentLike value) {
        externalTitle = value;
        return self();
    }

    public B text(ComponentLike message) {
        return body(DialogBody.plainMessage(message.asComponent()));
    }

    public B text(ComponentLike message, int width) {
        return body(DialogBody.plainMessage(message.asComponent(), width));
    }

    public B item(ItemStack item) {
        return body(DialogBody.item(item).build());
    }

    /** An item with a description beside it. */
    public B item(ItemStack item, ComponentLike description) {
        return body(DialogBody.item(item)
                .description(DialogBody.plainMessage(description.asComponent()))
                .build());
    }

    /** Any other content. */
    public B body(DialogBody value) {
        body.add(Objects.requireNonNull(value, "value"));
        return self();
    }

    public B textInput(String key, ComponentLike label) {
        return textInput(key, label, input -> { });
    }

    /** A text field; the settings are Paper's: initial value, length, multiline, width. */
    public B textInput(String key, ComponentLike label, Consumer<TextDialogInput.Builder> settings) {
        TextDialogInput.Builder input = DialogInput.text(key, label.asComponent());
        settings.accept(input);
        return input(input.build());
    }

    public B toggle(String key, ComponentLike label, boolean initial) {
        return input(DialogInput.bool(key, label.asComponent()).initial(initial).build());
    }

    public B slider(String key, ComponentLike label, float from, float to, float step) {
        return input(DialogInput.numberRange(key, label.asComponent(), from, to)
                .step(step).initial(from).build());
    }

    /**
     * A choice between options.
     *
     * @param options value and label, shown in iteration order
     * @param initial value selected at first, or null for the first
     */
    public B choice(String key, ComponentLike label, Map<String, ? extends ComponentLike> options, String initial) {
        List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
        options.forEach((id, display) -> entries.add(
                SingleOptionDialogInput.OptionEntry.create(id, display.asComponent(), id.equals(initial))));
        return input(DialogInput.singleOption(key, label.asComponent(), entries).build());
    }

    /** Any other input. */
    public B input(DialogInput value) {
        inputs.add(Objects.requireNonNull(value, "value"));
        return self();
    }

    /** Whether Escape closes the dialog; true unless set. */
    public B closeWithEscape(boolean value) {
        escape = value;
        return self();
    }

    /** Whether single player pauses; false unless set. */
    public B pause(boolean value) {
        pause = value;
        return self();
    }

    /** What the client does after a click; {@code CLOSE} unless set. */
    public B afterClick(DialogBase.DialogAfterAction value) {
        after = Objects.requireNonNull(value, "value");
        return self();
    }

    /** Builds Paper's dialog, which can be shown any number of times. */
    public Dialog build() {
        DialogBase base = DialogBase.create(title.asComponent(),
                externalTitle == null ? null : externalTitle.asComponent(),
                escape, pause, after, body, inputs);
        DialogType type = type();
        return Dialog.create(factory -> factory.empty().base(base).type(type));
    }

    public void show(Player player) {
        player.showDialog(build());
    }
}
