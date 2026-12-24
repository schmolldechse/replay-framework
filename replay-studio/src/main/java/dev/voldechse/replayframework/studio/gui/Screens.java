package dev.voldechse.replayframework.studio.gui;

import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.gui.layout.Renderer;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Shows screens and runs their clicks. Create one per plugin and use it on the server thread. A
 * player needs the resource pack the images come from before a screen is opened.
 */
public final class Screens implements Listener, AutoCloseable {

    /** A screen with this player's state of it. */
    private static final class Frame<S> {

        private final Screen<S> screen;
        private S state;

        private Frame(Screen<S> screen, S state) {
            this.screen = screen;
            this.state = state;
        }

        private Navigation.Actions<S> actions() {
            return change -> click -> state = change.apply(state);
        }
    }

    /** One player's screens and what the rows shown last do. */
    private static final class Session {

        private final Deque<Frame<?>> frames = new ArrayDeque<>();
        private Map<String, Consumer<Navigation>> actions = Map.of();
        /** Counts drawings, so that a result that arrives late is dropped. */
        private long drawing;
        /** Whether work is awaited, which makes the clicks wait too. */
        private boolean pending;
    }

    private final Plugin plugin;
    private final Layouts layouts;
    private final Theme theme;
    private final String namespace;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private long clicks;

    public Screens(Plugin plugin, Layouts layouts, Theme theme) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.layouts = Objects.requireNonNull(layouts, "layouts");
        this.theme = Objects.requireNonNull(theme, "theme");
        this.namespace = plugin.getName().toLowerCase(Locale.ROOT);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Opens a screen, forgetting the ones the player saw before. */
    public <S> void open(Player player, Screen<S> screen) {
        Session session = new Session();
        session.frames.push(new Frame<>(screen, screen.initialState(player)));
        sessions.put(player.getUniqueId(), session);
        show(player, session);
    }

    private <S> void show(Player player, Session session) {
        Frame<?> frame = session.frames.peek();
        long drawing = ++session.drawing;
        load(player, session, frame, drawing);
    }

    private <S> void load(Player player, Session session, Frame<S> frame, long drawing) {
        frame.screen.load(frame.state).whenComplete((loaded, failure) -> plugin.getServer().getScheduler()
                .runTask(plugin, () -> {
                    if (sessions.get(player.getUniqueId()) != session || session.drawing != drawing) {
                        return;
                    }
                    if (failure != null) {
                        plugin.getLogger().log(Level.WARNING, "A screen could not be loaded", failure);
                        sessions.remove(player.getUniqueId(), session);
                        player.closeDialog();
                        return;
                    }
                    frame.state = loaded;
                    draw(player, session, frame);
                }));
    }

    private <S> void draw(Player player, Session session, Frame<S> frame) {
        Screen<S> screen = frame.screen;
        Layouts.Layout layout = layouts.layout(screen.layout(frame.state));
        Renderer renderer = new Renderer(layouts, layout, theme);
        Canvas canvas = new Canvas(layout);
        screen.render(frame.state, canvas, frame.actions());
        Map<String, Consumer<Navigation>> actions = new HashMap<>();
        Locale locale = player.locale();
        Component body = renderer.render(canvas, locale, action -> {
            // A new key per drawing, so a click on an outdated dialog does nothing.
            String id = "screen/" + ++clicks;
            actions.put(id, action);
            return ClickEvent.custom(Key.key(namespace, id));
        });
        session.actions = actions;
        // The client keeps 2 units free on each side of a label.
        int buttonWidth = layout.buttonWidth() + 4;
        // Buttons next to each other have 2 units between them. An input is as wide as all of them
        // together.
        int columns = layout.columns();
        Controls controls = new Controls(columns * buttonWidth + (columns - 1) * 2);
        screen.controls(frame.state, controls, frame.actions());

        ActionButton close = ActionButton.create(
                renderer.buttonLabel(ButtonStyle.PLAIN, null, screen.closeLabel(frame.state).asComponent(), locale), null,
                buttonWidth, null);
        List<ActionButton> buttons = new java.util.ArrayList<>();
        for (Controls.Action action : controls.buttons) {
            buttons.add(ActionButton.create(renderer.buttonLabel(action.style(), action.icon(), action.label(), locale), null,
                    buttonWidth, DialogAction.customClick((response, audience) -> {
                        if (audience instanceof Player clicked) {
                            press(clicked, session, action, new Entered(response));
                        }
                    }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build())));
        }
        DialogBase base = DialogBase.create(screen.title(frame.state).asComponent(), null, true, false,
                DialogBase.DialogAfterAction.NONE,
                List.of(DialogBody.plainMessage(body, renderer.lineWidth() + 16)), controls.inputs);
        DialogType type = buttons.isEmpty()
                ? DialogType.notice(closing(close, player, session))
                : DialogType.multiAction(buttons, closing(close, player, session), columns);
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(type)));
    }

    /** The button that ends the session. The client closes the dialog by itself. */
    private ActionButton closing(ActionButton close, Player player, Session session) {
        return ActionButton.create(close.label(), null, close.width(), DialogAction.customClick(
                (response, audience) -> sessions.remove(player.getUniqueId(), session),
                ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build()));
    }

    private void press(Player player, Session session, Controls.Action action, Entered entered) {
        if (sessions.get(player.getUniqueId()) != session || session.pending) {
            return;
        }
        action.handler().accept(new Handled(player, session), entered);
        if (sessions.get(player.getUniqueId()) == session && !session.pending) {
            show(player, session);
        }
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key key = event.getIdentifier();
        if (!key.namespace().equals(namespace)
                || !(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return;
        }
        Player player = connection.getPlayer();
        Session session = sessions.get(player.getUniqueId());
        Consumer<Navigation> action = session == null || session.pending ? null : session.actions.get(key.value());
        if (action == null) {
            return;
        }
        action.accept(new Handled(player, session));
        // Not drawn again when the handler closed the screens or waits for work.
        if (sessions.get(player.getUniqueId()) == session && !session.pending) {
            show(player, session);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        sessions.clear();
    }

    private final class Handled implements Navigation {

        private final Player player;
        private final Session session;

        private Handled(Player player, Session session) {
            this.player = player;
            this.session = session;
        }

        @Override
        public Player player() {
            return player;
        }

        @Override
        public <S> void open(Screen<S> screen) {
            session.frames.push(new Frame<>(screen, screen.initialState(player)));
        }

        @Override
        public <S> void replace(Screen<S> screen) {
            session.frames.pop();
            open(screen);
        }

        @Override
        public void back() {
            session.frames.pop();
            if (session.frames.isEmpty()) {
                close();
            }
        }

        @Override
        public void close() {
            sessions.remove(player.getUniqueId(), session);
            player.closeDialog();
        }

        @Override
        public void defer(java.util.concurrent.CompletionStage<?> work,
                java.util.function.BiConsumer<Navigation, Throwable> then) {
            session.pending = true;
            work.whenComplete((value, failure) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
                session.pending = false;
                if (sessions.get(player.getUniqueId()) != session) {
                    return;
                }
                then.accept(new Handled(player, session), failure);
                if (sessions.get(player.getUniqueId()) == session && !session.pending) {
                    show(player, session);
                }
            }));
        }
    }
}
