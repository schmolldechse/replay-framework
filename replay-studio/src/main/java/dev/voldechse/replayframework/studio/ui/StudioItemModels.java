package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.studio.resourcepack.StudioPackAsset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * The items of the playback hotbar and the factories of trusted items.
 *
 * <p>The framework API does not expose or own these items. This class keeps
 * the fixed hotbar, its resource-pack models and PDC recognition in one Studio plugin
 * boundary.</p>
 */
public final class StudioItemModels {
    /** PDC value containing the profile ID of a recorded player. */
    public static final NamespacedKey RECORDED_PLAYER_ID_KEY =
            new NamespacedKey("replay_studio", "recorded_player_id");
    /** PDC value containing a hotbar control action. */
    public static final NamespacedKey CONTROL_ACTION_KEY =
            new NamespacedKey("replay_studio", "control_action");

    /** Seconds a click on the rewind or forward item seeks. */
    private static final int SEEK_SECONDS = 10;

    private final HotbarConfig hotbar;
    private final Map<HotbarAction, ItemDefinition> items;

    private StudioItemModels(List<ItemDefinition> definitions) {
        Map<HotbarAction, ItemDefinition> byAction = new EnumMap<>(HotbarAction.class);
        for (ItemDefinition definition : definitions) {
            byAction.put(definition.action(), definition);
        }
        this.items = Map.copyOf(byAction);
        this.hotbar = new HotbarConfig(SEEK_SECONDS, SEEK_SECONDS, definitions);
    }

    /** The playback hotbar, which Replay Studio decides and an administrator cannot change. */
    public static StudioItemModels create() {
        return new StudioItemModels(List.of(
                new ItemDefinition(HotbarAction.TOGGLE_PLAY, 0, Material.CLOCK, Optional.of(StudioPackAsset.PAUSE),
                        Optional.of(StudioPackAsset.PLAY), Map.of()),
                new ItemDefinition(HotbarAction.REWIND, 1, Material.CLOCK, Optional.of(StudioPackAsset.REWIND),
                        Optional.empty(), Map.of()),
                new ItemDefinition(HotbarAction.FORWARD, 2, Material.CLOCK, Optional.of(StudioPackAsset.FORWARD),
                        Optional.empty(), Map.of()),
                new ItemDefinition(HotbarAction.RESTART, 3, Material.CLOCK, Optional.of(StudioPackAsset.RESTART),
                        Optional.empty(), Map.of()),
                new ItemDefinition(HotbarAction.SPEED_CYCLE, 4, Material.CLOCK, Optional.of(StudioPackAsset.SPEED_1),
                        Optional.empty(), Map.of(
                                PlaybackSpeed.QUARTER, StudioPackAsset.SPEED_0_25,
                                PlaybackSpeed.HALF, StudioPackAsset.SPEED_0_5,
                                PlaybackSpeed.NORMAL, StudioPackAsset.SPEED_1,
                                PlaybackSpeed.DOUBLE, StudioPackAsset.SPEED_2,
                                PlaybackSpeed.QUADRUPLE, StudioPackAsset.SPEED_4)),
                new ItemDefinition(HotbarAction.PLAYERS, 6, Material.PLAYER_HEAD, Optional.empty(),
                        Optional.empty(), Map.of()),
                new ItemDefinition(HotbarAction.LEAVE, 8, Material.BARRIER, Optional.of(StudioPackAsset.LEAVE),
                        Optional.empty(), Map.of())));
    }

    /** Returns immutable hotbar configuration. */
    public HotbarConfig hotbar() {
        return hotbar;
    }

    /** Returns the definition for one configured hotbar action. */
    public ItemDefinition item(HotbarAction action) {
        return items.get(Objects.requireNonNull(action, "action"));
    }

    /** Returns the action only for a server-owned configured control item. */
    public Optional<HotbarAction> controlAction(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getItemMeta() == null) {
            return Optional.empty();
        }
        ItemMeta meta = item.getItemMeta();
        String actionValue = meta.getPersistentDataContainer().get(
                CONTROL_ACTION_KEY, PersistentDataType.STRING);
        if (actionValue == null) {
            return Optional.empty();
        }
        HotbarAction action;
        try {
            action = HotbarAction.valueOf(actionValue);
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
        ItemDefinition definition = items.get(action);
        if (definition == null || definition.material() != item.getType()) {
            return Optional.empty();
        }
        return Optional.of(action);
    }

    /** Returns the configured control occupying a slot when its material matches. */
    public Optional<HotbarAction> controlActionAtSlot(ItemStack item, int slot) {
        if (item == null || item.getType().isAir() || slot < 0 || slot > 8) {
            return Optional.empty();
        }
        return hotbar.items().stream()
                .filter(definition -> definition.slot() == slot
                        && definition.material() == item.getType())
                .map(ItemDefinition::action)
                .findFirst();
    }

    /** Returns whether an item is safe to leave available to a protected viewer. */
    public boolean isControlItem(ItemStack item) {
        return controlAction(item).isPresent();
    }

    /** Returns the recorded player's profile ID on a recorded-player menu item. */
    public Optional<UUID> recordedPlayerId(ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || item.getItemMeta() == null) {
            return Optional.empty();
        }
        String value = item.getItemMeta().getPersistentDataContainer().get(
                RECORDED_PLAYER_ID_KEY, PersistentDataType.STRING);
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    /** Creates one recorded-player menu item: the player's head with its profile ID. */
    public ItemStack recordedPlayerItem(
            UUID playerId, String playerName, Component displayName, List<Component> lore) {
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(playerName, "playerName");
        return createItem(Material.PLAYER_HEAD, null, displayName, lore, meta -> {
            if (meta instanceof SkullMeta skull) {
                // Name and ID only: the head shows the default skin and the
                // server never looks the profile up.
                skull.setPlayerProfile(Bukkit.createProfile(playerId, playerName));
            }
            meta.getPersistentDataContainer().set(
                    RECORDED_PLAYER_ID_KEY, PersistentDataType.STRING, playerId.toString());
        });
    }

    /** Creates one configured hotbar item for the current playback state. */
    public ItemStack controlItem(
            HotbarAction action,
            boolean playing,
            PlaybackSpeed speed,
            Component displayName,
            List<Component> lore) {
        ItemDefinition definition = item(action);
        StudioPackAsset model = definition.modelFor(playing, speed).orElse(null);
        return createItem(definition.material(), model, displayName, lore, meta ->
                meta.getPersistentDataContainer().set(
                        CONTROL_ACTION_KEY, PersistentDataType.STRING, action.name()));
    }

    private static ItemStack createItem(
            Material material,
            StudioPackAsset model,
            Component displayName,
            List<Component> lore,
            Consumer<ItemMeta> additionalMeta) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = Objects.requireNonNull(item.getItemMeta(), "item.meta");
        meta.displayName(displayName);
        meta.lore(List.copyOf(lore));
        if (model != null) {
            meta.setItemModel(NamespacedKey.fromString(model.itemModelKey().orElseThrow()));
        }
        additionalMeta.accept(meta);
        item.setItemMeta(meta);
        return item;
    }

    /** The hotbar: where the items sit and how far a seek goes. */
    public record HotbarConfig(int rewindSeconds, int forwardSeconds, List<ItemDefinition> items) {
        /** Copies item definitions and validates positive seek distances. */
        public HotbarConfig {
            if (rewindSeconds <= 0 || forwardSeconds <= 0) {
                throw new IllegalArgumentException("seek seconds must be positive");
            }
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }
    }

    /**
     * One immutable hotbar item. Without a model the item keeps
     * the look of its material.
     */
    public record ItemDefinition(
            HotbarAction action,
            int slot,
            Material material,
            Optional<StudioPackAsset> model,
            Optional<StudioPackAsset> alternateModel,
            Map<PlaybackSpeed, StudioPackAsset> speedModels) {
        /** Defensively copies optional model mappings. */
        public ItemDefinition {
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(material, "material");
            Objects.requireNonNull(model, "model");
            alternateModel = Objects.requireNonNull(alternateModel, "alternateModel");
            speedModels = Map.copyOf(Objects.requireNonNull(speedModels, "speedModels"));
        }

        private Optional<StudioPackAsset> modelFor(boolean playing, PlaybackSpeed speed) {
            if (action == HotbarAction.TOGGLE_PLAY && !playing && alternateModel.isPresent()) {
                return alternateModel;
            }
            if (action == HotbarAction.SPEED_CYCLE && speedModels.containsKey(speed)) {
                return Optional.of(speedModels.get(speed));
            }
            return model;
        }
    }

    /** Actions represented by trusted playback hotbar items. */
    public enum HotbarAction {
        /** Toggles between play and pause. */
        TOGGLE_PLAY,
        /** Seeks backwards by the configured amount. */
        REWIND,
        /** Seeks forwards by the configured amount. */
        FORWARD,
        /** Restarts the current replay. */
        RESTART,
        /** Cycles through all supported playback speeds. */
        SPEED_CYCLE,
        /** Opens the menu of the replay's players. */
        PLAYERS,
        /** Leaves the current viewer environment. */
        LEAVE
    }
}
