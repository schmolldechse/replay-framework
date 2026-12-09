package dev.voldechse.replayframework.studio.ui;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.studio.resourcepack.StudioPackAsset;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Immutable Studio UI configuration and trusted item factories.
 *
 * <p>The framework API does not expose or own these items. This class keeps
 * configuration parsing, resource-pack model validation and PDC recognition
 * in one Studio plugin boundary.</p>
 */
public final class StudioItemModels {
    /** PDC value containing the profile ID of a recorded player. */
    public static final NamespacedKey RECORDED_PLAYER_ID_KEY =
            new NamespacedKey("replay_studio", "recorded_player_id");
    /** PDC value containing a hotbar control action. */
    public static final NamespacedKey CONTROL_ACTION_KEY =
            new NamespacedKey("replay_studio", "control_action");

    private static final Map<String, PlaybackSpeed> SPEED_NAMES = Map.of(
            "0.25", PlaybackSpeed.QUARTER,
            "0.5", PlaybackSpeed.HALF,
            "1", PlaybackSpeed.NORMAL,
            "2", PlaybackSpeed.DOUBLE,
            "4", PlaybackSpeed.QUADRUPLE);

    private final HotbarConfig hotbar;
    private final Map<HotbarAction, ItemDefinition> items;

    private StudioItemModels(
            HotbarConfig hotbar,
            Map<HotbarAction, ItemDefinition> items) {
        this.hotbar = hotbar;
        this.items = Map.copyOf(items);
    }

    /** Loads and validates the bundled Gson UI configuration. */
    public static StudioItemModels load(JavaPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        InputStream stream = plugin.getResource("studio-config.json");
        if (stream == null) {
            throw new IllegalStateException(
                    "Invalid Studio UI configuration: studio-config.json is missing");
        }
        try (InputStream input = stream;
                Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            return parse(reader, "studio-config.json");
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Invalid Studio UI configuration: studio-config.json could not be read",
                    failure);
        }
    }

    /** Parses one configuration source; package-private for focused configuration tests. */
    static StudioItemModels parse(String json, String sourcePath) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(sourcePath, "sourcePath");
        try {
            return parse(new java.io.StringReader(json), sourcePath);
        } catch (IOException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static StudioItemModels parse(Reader reader, String sourcePath) throws IOException {
        try {
            RawConfiguration raw = new Gson().fromJson(reader, RawConfiguration.class);
            if (raw == null) {
                throw invalid(sourcePath, "configuration is empty");
            }
            return fromRaw(raw, sourcePath);
        } catch (JsonParseException | IllegalArgumentException failure) {
            if (failure instanceof IllegalArgumentException
                    && failure.getMessage() != null
                    && failure.getMessage().contains(sourcePath)) {
                throw failure;
            }
            throw invalid(sourcePath, failure.getMessage(), failure);
        }
    }

    private static StudioItemModels fromRaw(RawConfiguration raw, String sourcePath) {
        if (raw.hotbar == null) {
            throw invalid(sourcePath, "hotbar is missing");
        }
        if (raw.hotbar.rewindSeconds <= 0 || raw.hotbar.forwardSeconds <= 0) {
            throw invalid(sourcePath, "hotbar seek seconds must be positive");
        }
        List<RawItemDefinition> rawItems = requiredList(raw.hotbar.items, sourcePath, "hotbar.items");
        if (rawItems.size() != HotbarAction.values().length) {
            throw invalid(sourcePath, "hotbar.items must define every action exactly once");
        }
        Map<HotbarAction, ItemDefinition> items = new EnumMap<>(HotbarAction.class);
        Set<Integer> hotbarSlots = new HashSet<>();
        for (int index = 0; index < rawItems.size(); index++) {
            RawItemDefinition rawItem = rawItems.get(index);
            String path = "hotbar.items[" + index + "]";
            if (rawItem == null) {
                throw invalid(sourcePath, path + " is missing");
            }
            HotbarAction action = parseAction(rawItem.action, sourcePath, path + ".action");
            validateSlot(rawItem.slot, 0, 8, sourcePath, path + ".slot");
            if (!hotbarSlots.add(rawItem.slot)) {
                throw invalid(sourcePath, path + ".slot is duplicated");
            }
            Material material;
            try {
                material = Material.valueOf(required(rawItem.material, sourcePath, path + ".material")
                        .toUpperCase(Locale.ROOT));
            } catch (RuntimeException failure) {
                throw invalid(sourcePath, path + ".material is invalid", failure);
            }
            Optional<StudioPackAsset> model = rawItem.model == null
                    ? Optional.empty()
                    : Optional.of(assetForModel(rawItem.model, sourcePath, path + ".model"));
            Optional<StudioPackAsset> alternateModel = rawItem.alternateModel == null
                    ? Optional.empty()
                    : Optional.of(assetForModel(
                            rawItem.alternateModel, sourcePath, path + ".alternateModel"));
            Map<PlaybackSpeed, StudioPackAsset> speedModels = new EnumMap<>(PlaybackSpeed.class);
            if (action == HotbarAction.SPEED_CYCLE) {
                if (rawItem.speedModels == null || rawItem.speedModels.size() != SPEED_NAMES.size()) {
                    throw invalid(sourcePath, path + ".speedModels must define all five speeds");
                }
                for (Map.Entry<String, PlaybackSpeed> entry : SPEED_NAMES.entrySet()) {
                    String modelKey = rawItem.speedModels.get(entry.getKey());
                    if (modelKey == null) {
                        throw invalid(sourcePath, path + ".speedModels is missing " + entry.getKey());
                    }
                    speedModels.put(entry.getValue(), assetForModel(
                            modelKey, sourcePath, path + ".speedModels." + entry.getKey()));
                }
            } else if (rawItem.speedModels != null && !rawItem.speedModels.isEmpty()) {
                throw invalid(sourcePath, path + ".speedModels is only valid for SPEED_CYCLE");
            }
            if (items.put(action, new ItemDefinition(
                    action, rawItem.slot, material, model, alternateModel, speedModels)) != null) {
                throw invalid(sourcePath, "hotbar action " + action + " is duplicated");
            }
        }
        for (HotbarAction action : HotbarAction.values()) {
            if (!items.containsKey(action)) {
                throw invalid(sourcePath, "hotbar action " + action + " is missing");
            }
        }

        return new StudioItemModels(
                new HotbarConfig(raw.hotbar.rewindSeconds, raw.hotbar.forwardSeconds, items.values().stream().toList()),
                items);
    }

    private static HotbarAction parseAction(String value, String sourcePath, String path) {
        try {
            return HotbarAction.valueOf(required(value, sourcePath, path));
        } catch (RuntimeException failure) {
            throw invalid(sourcePath, path + " is invalid", failure);
        }
    }

    private static StudioPackAsset assetForModel(String value, String sourcePath, String path) {
        String model = required(value, sourcePath, path);
        StudioPackAsset asset = itemAssetsByModelKey().get(model);
        if (asset == null) {
            throw invalid(sourcePath, path + " does not reference an Studio Pack item model: " + model);
        }
        return asset;
    }

    private static Map<String, StudioPackAsset> itemAssetsByModelKey() {
        Map<String, StudioPackAsset> assets = new HashMap<>();
        for (StudioPackAsset asset : StudioPackAsset.values()) {
            asset.itemModelKey().ifPresent(key -> assets.put(key, asset));
        }
        return Map.copyOf(assets);
    }

    private static void validateSlot(int slot, int minimum, int maximum, String sourcePath, String path) {
        if (slot < minimum || slot > maximum) {
            throw invalid(sourcePath, path + " is outside the inventory");
        }
    }

    private static String required(String value, String sourcePath, String path) {
        if (value == null || value.isBlank()) {
            throw invalid(sourcePath, path + " must not be blank");
        }
        return value;
    }

    private static <T> List<T> requiredList(List<T> values, String sourcePath, String path) {
        if (values == null) {
            throw invalid(sourcePath, path + " is missing");
        }
        return values;
    }

    private static IllegalArgumentException invalid(String sourcePath, String message) {
        return new IllegalArgumentException(sourcePath + ": " + message);
    }

    private static IllegalArgumentException invalid(String sourcePath, String message, Throwable cause) {
        return new IllegalArgumentException(sourcePath + ": " + message, cause);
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

    private static final class RawConfiguration {
        private RawHotbar hotbar;
    }

    private static final class RawHotbar {
        private int rewindSeconds;
        private int forwardSeconds;
        private List<RawItemDefinition> items;
    }

    private static final class RawItemDefinition {
        private String action;
        private int slot;
        private String material;
        private String model;
        private String alternateModel;
        private Map<String, String> speedModels;
    }

    /** Hotbar configuration. */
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
     * One immutable configured hotbar item. Without a model the item keeps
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
