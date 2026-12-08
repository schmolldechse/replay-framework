package dev.voldechse.replayframework.studio.dialog.layout;

import dev.voldechse.replayframework.studio.dialog.Button;
import dev.voldechse.replayframework.studio.dialog.DialogBuilder;
import dev.voldechse.replayframework.studio.dialog.Dialogs;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.DialogBase;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Shows screens and handles their clicks. Create one per plugin and use it on the server thread.
 * A player needs the generated resource pack before a screen is opened.
 */
public final class Screens implements Listener, AutoCloseable {

    /** One player's screens and what the rows shown last do. */
    private static final class Session {
        private final ScreenStack stack = new ScreenStack();
        private Map<String, Consumer<ScreenClick>> actions = Map.of();
    }

    private final LayoutSpec spec;
    private final Renderer renderer;
    private final String namespace;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private long clicks;

    public Screens(Plugin plugin, LayoutSpec spec) {
        this(plugin, spec, Theme.standard());
    }

    public Screens(Plugin plugin, LayoutSpec spec, Theme theme) {
        this.spec = Objects.requireNonNull(spec, "spec");
        this.renderer = new Renderer(spec, theme);
        this.namespace = plugin.getName().toLowerCase(Locale.ROOT);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** Opens a screen, forgetting the ones the player saw before. */
    public <S> void open(Player player, Screen<S> screen) {
        Session session = new Session();
        session.stack.push(screen, player);
        sessions.put(player.getUniqueId(), session);
        show(player, session);
    }

    private void show(Player player, Session session) {
        ScreenStack.Frame<?> frame = session.stack.current();
        Canvas canvas = new Canvas(spec);
        frame.draw(canvas);
        Map<String, Consumer<ScreenClick>> actions = new HashMap<>();
        Component body = renderer.render(canvas, player.locale(), action -> {
            // A new key per drawing, so a click on an outdated dialog does nothing.
            String id = "screen/" + ++clicks;
            actions.put(id, action);
            return ClickEvent.custom(Key.key(namespace, id));
        });
        session.actions = actions;
        // The client keeps 2 units free on each side of a label.
        Component closeLabel = renderer.closeLabel(frame.closeLabel().asComponent(), player.locale());
        Dialogs.notice(frame.title())
                .text(body, spec.panelWidth() + 16)
                .afterClick(DialogBase.DialogAfterAction.NONE)
                .button(Button.run(closeLabel, click -> {
                    sessions.remove(click.player().getUniqueId());
                    click.close();
                }).width(spec.closeWidth() + 4))
                .show(player);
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
        Consumer<ScreenClick> action = session == null ? null : session.actions.get(key.value());
        if (action == null) {
            return;
        }
        action.accept(new Handled(player, session));
        // Not drawn again when the handler closed the screens or left them for a dialog.
        if (sessions.get(player.getUniqueId()) == session) {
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

    private final class Handled implements ScreenClick {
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
            session.stack.push(screen, player);
        }

        @Override
        public void back() {
            if (!session.stack.pop()) {
                close();
            }
        }

        @Override
        public void close() {
            sessions.remove(player.getUniqueId(), session);
            player.closeDialog();
        }

        @Override
        public void show(DialogBuilder<?> dialog) {
            sessions.remove(player.getUniqueId(), session);
            dialog.show(player);
        }
    }
}
