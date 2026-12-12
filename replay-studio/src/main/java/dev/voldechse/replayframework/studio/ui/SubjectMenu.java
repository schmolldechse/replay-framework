package dev.voldechse.replayframework.studio.ui;

import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.ComponentLike;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import dev.voldechse.replayframework.studio.viewer.ViewerMenuHolder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.NamespacedKey;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

/**
 * Shows what a replay knows about a player, an entity or a container block, at
 * the current playback position.
 *
 * <p>It opens when a viewer right-clicks an entity or a container block of
 * the replay, such as a chest, or a player in the players menu. A container
 * block opens as itself: a furnace as a furnace, a hopper as a hopper, a chest
 * with as many rows as it has slots. While the menu is open it follows the
 * playback every other tick and changes only the slots whose item changed, so
 * the view does not flicker.</p>
 *
 * <p>A player gets six rows, in the order the usual inventory viewers use: in
 * row 1 the helmet, chestplate, leggings, boots and the off hand, then an info
 * item with the vitals; the inventory in rows 2 to 4, the hotbar in row 5 and a
 * marker under the selected slot in row 6. Any other entity gets one row of
 * equipment and an info item, and its sections below.</p>
 */
public final class SubjectMenu implements AutoCloseable {
    private static final int ROW = 9;
    private static final int MAX_ROWS = 6;
    private static final long REFRESH_TICKS = 2L;
    /** What a mob wears and holds, in the order of its row. */
    private static final List<EquipmentSlot> MOB_EQUIPMENT = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.BODY, EquipmentSlot.OFF_HAND, EquipmentSlot.HAND);
    /** What a player wears, in the order of its row; the main hand is the selected hotbar slot. */
    private static final List<EquipmentSlot> PLAYER_EQUIPMENT = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.OFF_HAND);
    private static final int INFO_SLOT = 8;
    private static final int PLAYER_INVENTORY = ROW;
    private static final int PLAYER_HOTBAR = 4 * ROW;
    private static final int PLAYER_MARKER = 5 * ROW;
    /** Block types whose menu is the menu of the same type; others are a chest of as many rows as they have slots. */
    private static final Map<String, InventoryType> BLOCK_MENUS = Map.ofEntries(
            Map.entry("furnace", InventoryType.FURNACE),
            Map.entry("blast_furnace", InventoryType.BLAST_FURNACE),
            Map.entry("smoker", InventoryType.SMOKER),
            Map.entry("hopper", InventoryType.HOPPER),
            Map.entry("dispenser", InventoryType.DISPENSER),
            Map.entry("dropper", InventoryType.DROPPER),
            Map.entry("brewing_stand", InventoryType.BREWING));

    private final JavaPlugin plugin;
    private final ViewerLifecycle environment;
    private final ReplayEventPublisher.Subscription subscription;

    public SubjectMenu(JavaPlugin plugin, ViewerLifecycle environment, ReplayEventPublisher events) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.subscription = Objects.requireNonNull(events, "events").subscribe(this::handleEvent);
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
        session.recordedPlayers().whenComplete((players, failure) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!viewer.isOnline()) {
                return;
            }
            String name = failure != null ? entity.id().toString() : players.stream()
                    .filter(candidate -> candidate.id().equals(entity.id()))
                    .map(dev.voldechse.replayframework.api.playback.RecordedPlayer::name)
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
            holder.inventory = open(holder, shape(holder, state), rendered);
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
        Optional<RecordedEntity> entity = holder.entityId == null
                ? Optional.empty()
                : holder.session.entities().stream()
                        .filter(candidate -> candidate.id().equals(holder.entityId))
                        .findFirst();
        java.util.concurrent.CompletionStage<Optional<SubjectState>> query;
        if (holder.block != null) {
            query = holder.session.container(holder.block.world(), holder.block.position());
        } else if (holder.subject.isPresent()) {
            query = holder.session.state(holder.subject.get());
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

    /** The kind of menu a state needs, so that it shows what the real thing shows. */
    private static Shape shape(MenuHolder holder, Optional<SubjectState> state) {
        int slots = state.map(known -> known.sections().stream().mapToInt(section -> section.items().size()).sum())
                .orElse(0);
        if (holder.block != null) {
            InventoryType type = BLOCK_MENUS.get(holder.block.block().value());
            if (type != null && slots == type.getDefaultSize()) {
                return new Shape(type, slots);
            }
            if (holder.block.block().value().endsWith("shulker_box") && slots == InventoryType.SHULKER_BOX.getDefaultSize()) {
                return new Shape(InventoryType.SHULKER_BOX, slots);
            }
            return new Shape(null, rowsFor(slots == 0 ? 27 : slots) * ROW);
        }
        if (isPlayer(state)) {
            return new Shape(null, MAX_ROWS * ROW);
        }
        return new Shape(null, rowsFor(ROW + slots) * ROW);
    }

    private static int rowsFor(int slots) {
        return Math.clamp((slots + ROW - 1) / ROW, 1, MAX_ROWS);
    }

    private static boolean isPlayer(Optional<SubjectState> state) {
        return state.isPresent()
                && state.get().aspect(SubjectState.HOTBAR).isPresent()
                && state.get().aspect(SubjectState.INVENTORY).isPresent();
    }

    private void render(MenuHolder holder, Optional<RecordedEntity> entity, Optional<SubjectState> state) {
        Player viewer = Bukkit.getPlayer(holder.viewerId);
        if (viewer == null || holder.inventory == null) {
            return;
        }
        Inventory inventory = holder.inventory;
        ItemStack[] wanted = holder.block != null
                ? container(state, inventory.getSize())
                : layout(viewer, entity, state, inventory.getSize());
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack shown = inventory.getItem(slot);
            boolean empty = wanted[slot] == null || wanted[slot].getType().isAir();
            boolean shownEmpty = shown == null || shown.getType().isAir();
            if (empty ? !shownEmpty : !wanted[slot].equals(shown)) {
                inventory.setItem(slot, empty ? null : wanted[slot]);
            }
        }
    }

    /** A container block: its slots in their order, nothing else. */
    private static ItemStack[] container(Optional<SubjectState> state, int size) {
        ItemStack[] slots = new ItemStack[size];
        int next = 0;
        for (SubjectState.Section section : state.map(SubjectState::sections).orElse(List.of())) {
            next = place(slots, next, section.items(), size - next);
        }
        return slots;
    }

    /** What the menu of a player or entity shows for a state. */
    private static ItemStack[] layout(
            Player viewer, Optional<RecordedEntity> entity, Optional<SubjectState> state, int size) {
        ItemStack[] slots = new ItemStack[size];
        Map<EquipmentSlot, ItemStack> equipment = state.flatMap(known -> known.aspect(SubjectState.EQUIPMENT))
                .map(SubjectState.Equipment::items)
                .filter(worn -> !worn.isEmpty())
                .or(() -> entity.map(RecordedEntity::equipment))
                .orElse(Map.of());
        boolean player = isPlayer(state);
        List<EquipmentSlot> worn = player ? PLAYER_EQUIPMENT : MOB_EQUIPMENT;
        for (int slot = 0; slot < worn.size(); slot++) {
            ItemStack item = equipment.get(worn.get(slot));
            slots[slot] = item != null || !player ? item : placeholder(viewer, worn.get(slot));
        }
        slots[INFO_SLOT] = info(viewer, entity, state);

        if (state.isEmpty()) {
            return slots;
        }
        if (player) {
            place(slots, PLAYER_INVENTORY, state.get().aspect(SubjectState.INVENTORY).orElseThrow().items(), 3 * ROW);
            SubjectState.Section hotbar = state.get().aspect(SubjectState.HOTBAR).orElseThrow();
            place(slots, PLAYER_HOTBAR, hotbar.items(), ROW);
            hotbar.selected().ifPresent(selected -> slots[PLAYER_MARKER + selected] = marker(viewer));
            return slots;
        }
        int next = ROW;
        for (SubjectState.Section section : state.get().sections()) {
            next = place(slots, next, section.items(), size - next);
        }
        return slots;
    }

    private static int place(ItemStack[] slots, int start, List<ItemStack> items, int room) {
        int count = Math.min(items.size(), room);
        for (int index = 0; index < count; index++) {
            slots[start + index] = items.get(index);
        }
        return start + count;
    }

    /** Stands in for a slot a player wears nothing in; the pack gives it a picture. */
    private static ItemStack placeholder(Player viewer, EquipmentSlot slot) {
        String name = switch (slot) {
            case HEAD -> "helmet";
            case CHEST -> "chestplate";
            case LEGS -> "leggings";
            case FEET -> "boots";
            default -> "offhand";
        };
        String key = switch (slot) {
            case HEAD -> "replay-studio.subject-menu.empty-helmet.item";
            case CHEST -> "replay-studio.subject-menu.empty-chestplate.item";
            case LEGS -> "replay-studio.subject-menu.empty-leggings.item";
            case FEET -> "replay-studio.subject-menu.empty-boots.item";
            default -> "replay-studio.subject-menu.empty-offhand.item";
        };
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(viewer, key));
        meta.setItemModel(NamespacedKey.fromString("replay_studio:empty_" + name));
        item.setItemMeta(meta);
        return item;
    }

    /** The details worth a glance: health, food and level of a player, health and effects of a mob; the title already names the subject. */
    private static ItemStack info(
            Player viewer, Optional<RecordedEntity> entity, Optional<SubjectState> state) {
        List<Component> lore = new ArrayList<>();
        if (entity.isEmpty() && state.isEmpty()) {
            lore.add(line(viewer, "replay-studio.subject-menu.not-in-replay.item"));
        }
        boolean vitals = state.flatMap(known -> known.aspect(SubjectState.VITALS)).isPresent();
        if (!vitals) {
            entity.filter(seen -> seen.health().isPresent()).ifPresent(seen -> {
                String max = seen.maxHealth().isPresent() ? " / " + format(seen.maxHealth().getAsDouble()) : "";
                lore.add(line(viewer, "replay-studio.subject-menu.health.item",
                        Argument.string("value", format(seen.health().getAsDouble()) + max)));
            });
        }
        state.ifPresent(known -> {
            known.aspect(SubjectState.VITALS).ifPresent(found -> {
                lore.add(line(viewer, "replay-studio.subject-menu.health.item",
                        Argument.string("value", format(found.health()))));
                lore.add(line(viewer, "replay-studio.subject-menu.food.item",
                        Argument.string("value", String.valueOf(found.food()))));
            });
            known.aspect(SubjectState.EXPERIENCE).ifPresent(xp -> lore.add(line(viewer,
                    "replay-studio.subject-menu.level.item", Argument.string("value", String.valueOf(xp.level())))));
        });
        // A player's effects are left out as not important enough; a mob's are shown.
        List<PotionEffect> effects = isPlayer(state)
                ? List.of()
                : state.flatMap(known -> known.aspect(SubjectState.EFFECTS))
                        .map(SubjectState.Effects::effects)
                        .or(() -> entity.map(RecordedEntity::effects))
                        .orElse(List.of());
        for (PotionEffect effect : effects) {
            lore.add(line(viewer, "replay-studio.subject-menu.effect.item",
                    Argument.component("effect", Component.translatable(effect.getType().translationKey())),
                    Argument.string("level", String.valueOf(effect.getAmplifier() + 1)),
                    Argument.string("seconds", String.valueOf(effect.getDuration() / 20))));
        }
        ItemStack item = new ItemStack(Material.BOOK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(viewer, "replay-studio.subject-menu.details.item"));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack marker(Player viewer) {
        ItemStack item = new ItemStack(Material.LIME_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(viewer, "replay-studio.subject-menu.selected-slot.item"));
        item.setItemMeta(meta);
        return item;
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

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static Component line(Player viewer, String key, ComponentLike... arguments) {
        return GlobalTranslator.render(Component.translatable(key, arguments), viewer.locale());
    }

    /** A container block of the replay. */
    private record BlockTarget(Key world, BlockPosition position, Key block) {
    }

    /** The kind of menu: a menu type, or a chest when the type is null, and its number of slots. */
    private record Shape(InventoryType type, int size) {
    }

    /** Holder marking an inventory as this menu of one viewer and one subject. */
    static final class MenuHolder implements ViewerMenuHolder {
        private final UUID viewerId;
        private final PlaybackSession session;
        private final UUID entityId;
        private final Optional<RecordedSubject> subject;
        private Inventory inventory;
        private BlockTarget block;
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
