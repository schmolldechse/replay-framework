package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.playback.PlaybackScene;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.studio.ui.subject.Shape;
import dev.voldechse.replayframework.studio.ui.subject.SubjectView;
import dev.voldechse.replayframework.studio.ui.subject.SubjectViews;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import dev.voldechse.replayframework.studio.viewer.ViewerMenuHolder;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Opens what a replay knows about a player, an entity or a container block, at
 * the current playback position, and follows the playback while the menu is open.
 * What the menu looks like is up to the {@link SubjectView} of the subject.
 *
 * <p>It opens when a viewer right-clicks an entity or a container block of
 * the replay, such as a chest, or a player in the players menu. A container
 * block opens as itself: a furnace as a furnace, a hopper as a hopper, a chest
 * with as many rows as it has slots. While the menu is open it follows the
 * playback every other tick and changes only the slots whose item changed, so
 * the view does not flicker.</p>
 */
public final class SubjectMenu implements AutoCloseable {
    private static final long REFRESH_TICKS = 2L;

    private final JavaPlugin plugin;
    private final ViewerLifecycle environment;
    private final ReplayEventPublisher.Subscription subscription;

    public SubjectMenu(JavaPlugin plugin, ViewerLifecycle environment, ReplayEventPublisher events) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.subscription = Objects.requireNonNull(events, "events").subscribe(plugin, this::handleEvent);
    }

    /** Opens the menu of a replay entity for a viewer. */
    void open(Player viewer, PlaybackSession session, RecordedEntity entity) {
        Optional<String> customName = entity.customName()
                .map(name -> net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                        .plainText().serialize(name));
        boolean player = entity.subject().isPresent()
                && entity.subject().get().kind() == RecordedSubject.Kind.PLAYER;
        if (customName.isPresent() || !player) {
            open(viewer, session, entity.id(), entity.subject(),
                    customName
                            .<Component>map(name -> Component.text(name + " (")
                                    .append(typeName("entity", entity.type())).append(Component.text(")")))
                            .orElseGet(() -> typeName("entity", entity.type())));
            return;
        }
        session.scene().moment().players().whenComplete((players, failure) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!viewer.isOnline()) {
                return;
            }
            String name = failure != null ? entity.id().toString() : players.stream()
                    .filter(candidate -> candidate.id().equals(entity.id()))
                    .map(dev.voldechse.replayframework.api.replay.content.RecordedPlayer::name)
                    .findFirst()
                    .orElse(entity.id().toString());
            open(viewer, session, entity.id(), entity.subject(), Component.text(name));
        }));
    }

    /** Opens the menu of a recorded player, also one in another world. */
    void open(Player viewer, PlaybackSession session, UUID playerId, String name) {
        open(viewer, session, playerId, Optional.of(RecordedSubject.player(playerId)), Component.text(name));
    }

    @Override
    public void close() {
        subscription.close();
    }

    /** Whether an inventory is this menu. */
    boolean owns(Inventory inventory, UUID viewerId) {
        return inventory != null
                && inventory.getHolder(false) instanceof MenuHolder holder
                && holder.viewerId.equals(viewerId);
    }

    /** Stops following the playback when the viewer closes the menu. */
    void closed(Inventory inventory) {
        if (inventory != null && inventory.getHolder(false) instanceof MenuHolder holder && holder.refresh != null) {
            holder.refresh.cancel();
        }
    }

    /** Opens the menu of a container block of the replay, such as a chest. */
    void open(Player viewer, PlaybackSession session, Key world, BlockPosition position, Key block) {
        MenuHolder holder = new MenuHolder(viewer.getUniqueId(), session, null, Optional.empty());
        holder.block = new BlockTarget(world, position, block);
        begin(viewer, holder, typeName("block", block));
    }

    private void open(
            Player viewer, PlaybackSession session, UUID entityId, Optional<RecordedSubject> subject, Component title) {
        begin(viewer, new MenuHolder(viewer.getUniqueId(), session, entityId, subject), title);
    }

    /** Asks for what the menu shows, and opens it as the kind of menu that fits it. */
    private void begin(Player viewer, MenuHolder holder, Component title) {
        query(holder, (entity, state) -> {
            if (!viewer.isOnline()) {
                return;
            }
            Component rendered = GlobalTranslator.render(title, viewer.locale());
            holder.view = holder.block != null
                    ? SubjectViews.container(holder.block.block())
                    : SubjectViews.entity(state);
            holder.inventory = open(holder, holder.view.shape(state), rendered);
            viewer.openInventory(holder.inventory);
            render(holder, entity, state);
            follow(viewer, holder);
        });
    }

    private static Inventory open(MenuHolder holder, Shape shape, Component title) {
        return shape.type() == null
                ? Bukkit.createInventory(holder, shape.size(), title)
                : Bukkit.createInventory(holder, shape.type(), title);
    }

    private void follow(Player viewer, MenuHolder holder) {
        holder.refresh = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!viewer.isOnline() || viewer.getOpenInventory().getTopInventory() != holder.inventory) {
                holder.refresh.cancel();
                return;
            }
            refresh(holder);
        }, REFRESH_TICKS, REFRESH_TICKS);
    }

    private void refresh(MenuHolder holder) {
        query(holder, (entity, state) -> render(holder, entity, state));
    }

    /** Reads the entity and the state the menu shows and calls back on the server thread. */
    private void query(
            MenuHolder holder, java.util.function.BiConsumer<Optional<RecordedEntity>, Optional<SubjectState>> then) {
        if (holder.querying) {
            // The previous query has not answered yet; it shows the newer state anyway.
            return;
        }
        // One scene answers both, so the entity and the state belong to the same position.
        PlaybackScene scene = holder.session.scene();
        Optional<RecordedEntity> entity = holder.entityId == null
                ? Optional.empty()
                : scene.entities().stream()
                        .filter(candidate -> candidate.id().equals(holder.entityId))
                        .findFirst();
        java.util.concurrent.CompletionStage<Optional<SubjectState>> query;
        if (holder.block != null) {
            query = scene.moment().container(holder.block.world(), holder.block.position());
        } else if (holder.subject.isPresent()) {
            query = scene.moment().state(holder.subject.get());
        } else {
            then.accept(entity, Optional.empty());
            return;
        }
        holder.querying = true;
        query.whenComplete((state, failure) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    holder.querying = false;
                    then.accept(entity, failure == null ? state : Optional.empty());
                }));
    }

    private void render(MenuHolder holder, Optional<RecordedEntity> entity, Optional<SubjectState> state) {
        Player viewer = Bukkit.getPlayer(holder.viewerId);
        if (viewer == null || holder.inventory == null) {
            return;
        }
        Inventory inventory = holder.inventory;
        ItemStack[] wanted = holder.view.layout(viewer.locale(), entity, state, inventory.getSize());
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack shown = inventory.getItem(slot);
            boolean empty = wanted[slot] == null || wanted[slot].getType().isAir();
            boolean shownEmpty = shown == null || shown.getType().isAir();
            if (empty ? !shownEmpty : !wanted[slot].equals(shown)) {
                inventory.setItem(slot, empty ? null : wanted[slot]);
            }
        }
    }

    private void handleEvent(ReplayEventPublisher.ReplayEvent event) {
        if (event instanceof ReplayEventPublisher.PlaybackBlockInteracted clicked) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player viewer = Bukkit.getPlayer(clicked.viewerId());
                if (viewer == null || !viewer.isOnline()) {
                    return;
                }
                environment.playback(viewer.getUniqueId())
                        .filter(session -> session.id().equals(clicked.sessionId()))
                        .ifPresent(session -> open(viewer, session, clicked.world(), clicked.position(), clicked.block()));
            });
            return;
        }
        if (!(event instanceof ReplayEventPublisher.PlaybackEntityInteracted interacted) || interacted.attack()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player viewer = Bukkit.getPlayer(interacted.viewerId());
            if (viewer == null || !viewer.isOnline()) {
                return;
            }
            environment.playback(viewer.getUniqueId())
                    .filter(session -> session.id().equals(interacted.sessionId()))
                    .ifPresent(session -> open(viewer, session, interacted.entity()));
        });
    }

    /** The client's own name of an entity or block type. */
    private static Component typeName(String category, Key key) {
        return Component.translatable(category + "." + key.namespace() + "." + key.value());
    }

    /** A container block of the replay. */
    private record BlockTarget(Key world, BlockPosition position, Key block) {
    }


    /** Holder marking an inventory as this menu of one viewer and one subject. */
    static final class MenuHolder implements ViewerMenuHolder {
        private final UUID viewerId;
        private final PlaybackSession session;
        private final UUID entityId;
        private final Optional<RecordedSubject> subject;
        private Inventory inventory;
        private BlockTarget block;
        private SubjectView view;
        private BukkitTask refresh;
        private boolean querying;

        private MenuHolder(
                UUID viewerId, PlaybackSession session, UUID entityId, Optional<RecordedSubject> subject) {
            this.viewerId = viewerId;
            this.session = session;
            this.entityId = entityId;
            this.subject = subject;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
