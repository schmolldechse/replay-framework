package dev.voldechse.replayframework.studio.viewer.snapshot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;

/**
 * The facets of a player's state that the Studio viewer changes, one per area.
 * Restore order matters: the location comes first, the game mode before the
 * movement (switching to survival turns flight off).
 */
final class StandardFacets {

    /** Prefix of the viewer worlds; a location in one of them is never restored. */
    static final String VIEWER_WORLD_PREFIX = "replay-viewer-";

    private StandardFacets() {
    }

    /** World, position and rotation. A missing world falls back to the main world's spawn. */
    static final class LocationFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "location";
        }

        @Override
        public JsonObject capture(Player player) {
            Location location = player.getLocation();
            World world = Objects.requireNonNull(location.getWorld(), "player world");
            JsonObject data = new JsonObject();
            data.addProperty("world", world.getUID().toString());
            data.addProperty("worldName", world.getName());
            data.addProperty("x", location.getX());
            data.addProperty("y", location.getY());
            data.addProperty("z", location.getZ());
            data.addProperty("yaw", location.getYaw());
            data.addProperty("pitch", location.getPitch());
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            Location destination = destination(player, data);
            player.leaveVehicle();
            player.eject();
            if (!player.teleport(destination, PlayerTeleportEvent.TeleportCause.PLUGIN)) {
                throw new IllegalStateException("The teleport back was rejected");
            }
        }

        private static Location destination(Player player, JsonObject data) {
            World world = player.getServer().getWorld(UUID.fromString(data.get("world").getAsString()));
            if (world == null) {
                world = player.getServer().getWorld(data.get("worldName").getAsString());
            }
            if (world == null || world.getName().startsWith(VIEWER_WORLD_PREFIX)) {
                return player.getServer().getWorlds().getFirst().getSpawnLocation();
            }
            return new Location(
                    world,
                    data.get("x").getAsDouble(),
                    data.get("y").getAsDouble(),
                    data.get("z").getAsDouble(),
                    data.get("yaw").getAsFloat(),
                    data.get("pitch").getAsFloat());
        }
    }

    static final class GameModeFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "gameMode";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonObject data = new JsonObject();
            data.addProperty("gameMode", player.getGameMode().name());
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            player.setGameMode(GameMode.valueOf(data.get("gameMode").getAsString()));
        }
    }

    /** Every slot including armor and off hand, the selected slot and the cursor. */
    static final class InventoryFacet implements SnapshotFacet {
        private final ItemCodec codec;

        InventoryFacet(ItemCodec codec) {
            this.codec = Objects.requireNonNull(codec, "codec");
        }

        @Override
        public String id() {
            return "inventory";
        }

        @Override
        public JsonObject capture(Player player) {
            PlayerInventory inventory = player.getInventory();
            JsonArray slots = new JsonArray();
            for (ItemStack item : inventory.getContents()) {
                slots.add(encode(item));
            }
            JsonObject data = new JsonObject();
            data.add("slots", slots);
            data.addProperty("heldSlot", inventory.getHeldItemSlot());
            data.add("cursor", encode(player.getItemOnCursor()));
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            PlayerInventory inventory = player.getInventory();
            JsonArray slots = data.getAsJsonArray("slots");
            ItemStack[] contents = new ItemStack[inventory.getContents().length];
            for (int slot = 0; slot < contents.length && slot < slots.size(); slot++) {
                contents[slot] = decode(slots.get(slot));
            }
            inventory.setContents(contents);
            inventory.setHeldItemSlot(data.get("heldSlot").getAsInt());
            ItemStack cursor = decode(data.get("cursor"));
            player.setItemOnCursor(cursor);
        }

        private JsonElement encode(ItemStack item) {
            if (item == null || item.isEmpty()) {
                return JsonNull.INSTANCE;
            }
            return new com.google.gson.JsonPrimitive(codec.encode(item));
        }

        private ItemStack decode(JsonElement element) {
            return element == null || element.isJsonNull() ? null : codec.decode(element.getAsString());
        }
    }

    /** Health, absorption, food, saturation, exhaustion and air. */
    static final class VitalsFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "vitals";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonObject data = new JsonObject();
            data.addProperty("health", player.getHealth());
            data.addProperty("absorption", player.getAbsorptionAmount());
            data.addProperty("food", player.getFoodLevel());
            data.addProperty("saturation", player.getSaturation());
            data.addProperty("exhaustion", player.getExhaustion());
            data.addProperty("air", player.getRemainingAir());
            return data;
        }

        @Override
        @SuppressWarnings("deprecation")
        public void restore(Player player, JsonObject data) {
            double health = data.get("health").getAsDouble();
            player.setHealth(Math.max(0.0, Math.min(health, player.getMaxHealth())));
            player.setAbsorptionAmount(data.get("absorption").getAsDouble());
            player.setFoodLevel(data.get("food").getAsInt());
            player.setSaturation(data.get("saturation").getAsFloat());
            player.setExhaustion(data.get("exhaustion").getAsFloat());
            player.setRemainingAir(data.get("air").getAsInt());
        }
    }

    static final class ExperienceFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "experience";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonObject data = new JsonObject();
            data.addProperty("level", player.getLevel());
            data.addProperty("progress", player.getExp());
            data.addProperty("total", player.getTotalExperience());
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            player.setTotalExperience(data.get("total").getAsInt());
            player.setLevel(data.get("level").getAsInt());
            player.setExp(data.get("progress").getAsFloat());
        }
    }

    /** Flight, speeds, gravity and fall distance. */
    static final class MovementFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "movement";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonObject data = new JsonObject();
            data.addProperty("allowFlight", player.getAllowFlight());
            data.addProperty("flying", player.isFlying());
            data.addProperty("flySpeed", player.getFlySpeed());
            data.addProperty("walkSpeed", player.getWalkSpeed());
            data.addProperty("gravity", player.hasGravity());
            data.addProperty("fallDistance", player.getFallDistance());
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            boolean allowFlight = data.get("allowFlight").getAsBoolean();
            player.setGravity(data.get("gravity").getAsBoolean());
            player.setAllowFlight(allowFlight);
            player.setFlying(allowFlight && data.get("flying").getAsBoolean());
            player.setFlySpeed(data.get("flySpeed").getAsFloat());
            player.setWalkSpeed(data.get("walkSpeed").getAsFloat());
            player.setFallDistance(data.get("fallDistance").getAsFloat());
        }
    }

    /** Invulnerable, invisible, glowing, collidable, fire and freeze ticks. */
    static final class FlagsFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "flags";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonObject data = new JsonObject();
            data.addProperty("invulnerable", player.isInvulnerable());
            data.addProperty("invisible", player.isInvisible());
            data.addProperty("glowing", player.isGlowing());
            data.addProperty("collidable", player.isCollidable());
            data.addProperty("fireTicks", player.getFireTicks());
            data.addProperty("freezeTicks", player.getFreezeTicks());
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            player.setInvulnerable(data.get("invulnerable").getAsBoolean());
            player.setInvisible(data.get("invisible").getAsBoolean());
            player.setGlowing(data.get("glowing").getAsBoolean());
            player.setCollidable(data.get("collidable").getAsBoolean());
            player.setFireTicks(data.get("fireTicks").getAsInt());
            player.setFreezeTicks(data.get("freezeTicks").getAsInt());
        }
    }

    static final class EffectsFacet implements SnapshotFacet {
        @Override
        public String id() {
            return "effects";
        }

        @Override
        public JsonObject capture(Player player) {
            JsonArray effects = new JsonArray();
            for (PotionEffect effect : player.getActivePotionEffects()) {
                JsonObject entry = new JsonObject();
                entry.addProperty("type", effect.getType().key().asString());
                entry.addProperty("duration", effect.getDuration());
                entry.addProperty("amplifier", effect.getAmplifier());
                entry.addProperty("ambient", effect.isAmbient());
                entry.addProperty("particles", effect.hasParticles());
                entry.addProperty("icon", effect.hasIcon());
                effects.add(entry);
            }
            JsonObject data = new JsonObject();
            data.add("effects", effects);
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            player.clearActivePotionEffects();
            for (JsonElement element : data.getAsJsonArray("effects")) {
                JsonObject entry = element.getAsJsonObject();
                NamespacedKey key = NamespacedKey.fromString(entry.get("type").getAsString());
                PotionEffectType type = key == null ? null : Registry.MOB_EFFECT.get(key);
                if (type == null) {
                    continue; // an effect this server no longer knows
                }
                player.addPotionEffect(new PotionEffect(
                        type,
                        entry.get("duration").getAsInt(),
                        entry.get("amplifier").getAsInt(),
                        entry.get("ambient").getAsBoolean(),
                        entry.get("particles").getAsBoolean(),
                        entry.get("icon").getAsBoolean()));
            }
        }
    }

    /**
     * The scoreboard is kept in memory only: a scoreboard of another plugin
     * cannot be written to disk. After a crash the player gets the main
     * scoreboard.
     */
    static final class ScoreboardFacet implements SnapshotFacet {
        private final Map<UUID, Scoreboard> scoreboards = new ConcurrentHashMap<>();

        @Override
        public String id() {
            return "scoreboard";
        }

        @Override
        public JsonObject capture(Player player) {
            Scoreboard scoreboard = player.getScoreboard();
            Scoreboard main = player.getServer().getScoreboardManager().getMainScoreboard();
            JsonObject data = new JsonObject();
            data.addProperty("main", scoreboard == main);
            if (scoreboard != main) {
                scoreboards.put(player.getUniqueId(), scoreboard);
            }
            return data;
        }

        @Override
        public void restore(Player player, JsonObject data) {
            Scoreboard kept = scoreboards.remove(player.getUniqueId());
            player.setScoreboard(kept != null
                    ? kept
                    : player.getServer().getScoreboardManager().getMainScoreboard());
        }
    }
}
