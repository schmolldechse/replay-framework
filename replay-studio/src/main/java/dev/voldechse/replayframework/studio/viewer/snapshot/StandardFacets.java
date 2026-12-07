package dev.voldechse.replayframework.studio.viewer.snapshot;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
 * Each stores a record; its components are the keys in the snapshot file.
 * Restore order matters: the location comes first, the game mode before the
 * movement (switching to survival turns flight off).
 */
final class StandardFacets {

    /** Prefix of the viewer worlds; a location in one of them is never restored. */
    static final String VIEWER_WORLD_PREFIX = "replay-viewer-";

    private StandardFacets() {
    }

    /** World, position and rotation. A missing world falls back to the main world's spawn. */
    static final class LocationFacet implements SnapshotFacet<LocationFacet.Position> {

        /** The world by id and, should it have a new id, by name. */
        record Position(UUID world, String worldName, double x, double y, double z, float yaw, float pitch) {
        }

        private static final Codec<Position> CODEC = RecordCodec.of(Position.class);

        @Override
        public String id() {
            return "location";
        }

        @Override
        public Codec<Position> codec() {
            return CODEC;
        }

        @Override
        public Position capture(Player player) {
            Location location = player.getLocation();
            World world = Objects.requireNonNull(location.getWorld(), "player world");
            return new Position(world.getUID(), world.getName(), location.getX(), location.getY(), location.getZ(),
                    location.getYaw(), location.getPitch());
        }

        @Override
        public void restore(Player player, Position position) {
            Location destination = destination(player, position);
            player.leaveVehicle();
            player.eject();
            if (!player.teleport(destination, PlayerTeleportEvent.TeleportCause.PLUGIN)) {
                throw new IllegalStateException("The teleport back was rejected");
            }
        }

        private static Location destination(Player player, Position position) {
            World world = player.getServer().getWorld(position.world());
            if (world == null) {
                world = player.getServer().getWorld(position.worldName());
            }
            if (world == null || world.getName().startsWith(VIEWER_WORLD_PREFIX)) {
                return player.getServer().getWorlds().getFirst().getSpawnLocation();
            }
            return new Location(world, position.x(), position.y(), position.z(), position.yaw(), position.pitch());
        }
    }

    static final class GameModeFacet implements SnapshotFacet<GameModeFacet.Mode> {

        record Mode(GameMode gameMode) {
        }

        private static final Codec<Mode> CODEC = RecordCodec.of(Mode.class);

        @Override
        public String id() {
            return "gameMode";
        }

        @Override
        public Codec<Mode> codec() {
            return CODEC;
        }

        @Override
        public Mode capture(Player player) {
            return new Mode(player.getGameMode());
        }

        @Override
        public void restore(Player player, Mode mode) {
            player.setGameMode(mode.gameMode());
        }
    }

    /** Every slot including armor and off hand, the selected slot and the cursor. */
    static final class InventoryFacet implements SnapshotFacet<InventoryFacet.Contents> {

        /**
         * Items as text of the {@link ItemCodec}; an empty slot is empty.
         *
         * @param slots every slot in the order of the inventory's contents
         * @param heldSlot the selected hotbar slot
         * @param cursor the item on the cursor
         */
        record Contents(List<Optional<String>> slots, int heldSlot, Optional<String> cursor) {
        }

        private static final Codec<Contents> CODEC = RecordCodec.of(Contents.class);

        private final ItemCodec items;

        InventoryFacet(ItemCodec items) {
            this.items = Objects.requireNonNull(items, "items");
        }

        @Override
        public String id() {
            return "inventory";
        }

        @Override
        public Codec<Contents> codec() {
            return CODEC;
        }

        @Override
        public Contents capture(Player player) {
            PlayerInventory inventory = player.getInventory();
            List<Optional<String>> slots = new ArrayList<>();
            for (ItemStack item : inventory.getContents()) {
                slots.add(encode(item));
            }
            return new Contents(slots, inventory.getHeldItemSlot(), encode(player.getItemOnCursor()));
        }

        @Override
        public void restore(Player player, Contents contents) {
            PlayerInventory inventory = player.getInventory();
            ItemStack[] restored = new ItemStack[inventory.getContents().length];
            for (int slot = 0; slot < restored.length && slot < contents.slots().size(); slot++) {
                restored[slot] = contents.slots().get(slot).map(items::decode).orElse(null);
            }
            inventory.setContents(restored);
            inventory.setHeldItemSlot(contents.heldSlot());
            player.setItemOnCursor(contents.cursor().map(items::decode).orElse(null));
        }

        private Optional<String> encode(ItemStack item) {
            return item == null || item.isEmpty() ? Optional.empty() : Optional.of(items.encode(item));
        }
    }

    /** Health, absorption, food, saturation, exhaustion and air. */
    static final class VitalsFacet implements SnapshotFacet<VitalsFacet.Vitals> {

        record Vitals(double health, double absorption, int food, float saturation, float exhaustion, int air) {
        }

        private static final Codec<Vitals> CODEC = RecordCodec.of(Vitals.class);

        @Override
        public String id() {
            return "vitals";
        }

        @Override
        public Codec<Vitals> codec() {
            return CODEC;
        }

        @Override
        public Vitals capture(Player player) {
            return new Vitals(player.getHealth(), player.getAbsorptionAmount(), player.getFoodLevel(),
                    player.getSaturation(), player.getExhaustion(), player.getRemainingAir());
        }

        @Override
        @SuppressWarnings("deprecation")
        public void restore(Player player, Vitals vitals) {
            player.setHealth(Math.max(0.0, Math.min(vitals.health(), player.getMaxHealth())));
            player.setAbsorptionAmount(vitals.absorption());
            player.setFoodLevel(vitals.food());
            player.setSaturation(vitals.saturation());
            player.setExhaustion(vitals.exhaustion());
            player.setRemainingAir(vitals.air());
        }
    }

    static final class ExperienceFacet implements SnapshotFacet<ExperienceFacet.Experience> {

        record Experience(int level, float progress, int total) {
        }

        private static final Codec<Experience> CODEC = RecordCodec.of(Experience.class);

        @Override
        public String id() {
            return "experience";
        }

        @Override
        public Codec<Experience> codec() {
            return CODEC;
        }

        @Override
        public Experience capture(Player player) {
            return new Experience(player.getLevel(), player.getExp(), player.getTotalExperience());
        }

        @Override
        public void restore(Player player, Experience experience) {
            player.setTotalExperience(experience.total());
            player.setLevel(experience.level());
            player.setExp(experience.progress());
        }
    }

    /** Flight, speeds, gravity and fall distance. */
    static final class MovementFacet implements SnapshotFacet<MovementFacet.Movement> {

        record Movement(boolean allowFlight, boolean flying, float flySpeed, float walkSpeed, boolean gravity,
                        float fallDistance) {
        }

        private static final Codec<Movement> CODEC = RecordCodec.of(Movement.class);

        @Override
        public String id() {
            return "movement";
        }

        @Override
        public Codec<Movement> codec() {
            return CODEC;
        }

        @Override
        public Movement capture(Player player) {
            return new Movement(player.getAllowFlight(), player.isFlying(), player.getFlySpeed(),
                    player.getWalkSpeed(), player.hasGravity(), player.getFallDistance());
        }

        @Override
        public void restore(Player player, Movement movement) {
            player.setGravity(movement.gravity());
            player.setAllowFlight(movement.allowFlight());
            player.setFlying(movement.allowFlight() && movement.flying());
            player.setFlySpeed(movement.flySpeed());
            player.setWalkSpeed(movement.walkSpeed());
            player.setFallDistance(movement.fallDistance());
        }
    }

    /** Invulnerable, invisible, glowing, collidable, fire and freeze ticks. */
    static final class FlagsFacet implements SnapshotFacet<FlagsFacet.Flags> {

        record Flags(boolean invulnerable, boolean invisible, boolean glowing, boolean collidable, int fireTicks,
                     int freezeTicks) {
        }

        private static final Codec<Flags> CODEC = RecordCodec.of(Flags.class);

        @Override
        public String id() {
            return "flags";
        }

        @Override
        public Codec<Flags> codec() {
            return CODEC;
        }

        @Override
        public Flags capture(Player player) {
            return new Flags(player.isInvulnerable(), player.isInvisible(), player.isGlowing(),
                    player.isCollidable(), player.getFireTicks(), player.getFreezeTicks());
        }

        @Override
        public void restore(Player player, Flags flags) {
            player.setInvulnerable(flags.invulnerable());
            player.setInvisible(flags.invisible());
            player.setGlowing(flags.glowing());
            player.setCollidable(flags.collidable());
            player.setFireTicks(flags.fireTicks());
            player.setFreezeTicks(flags.freezeTicks());
        }
    }

    static final class EffectsFacet implements SnapshotFacet<EffectsFacet.Effects> {

        /** An effect by its registry key, kept as text so an unknown effect is skipped, not fatal. */
        record Effect(String type, int duration, int amplifier, boolean ambient, boolean particles, boolean icon) {
        }

        record Effects(List<Effect> effects) {
        }

        private static final Codec<Effects> CODEC = RecordCodec.of(Effects.class);

        @Override
        public String id() {
            return "effects";
        }

        @Override
        public Codec<Effects> codec() {
            return CODEC;
        }

        @Override
        public Effects capture(Player player) {
            List<Effect> effects = new ArrayList<>();
            for (PotionEffect effect : player.getActivePotionEffects()) {
                effects.add(new Effect(effect.getType().key().asString(), effect.getDuration(),
                        effect.getAmplifier(), effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
            }
            return new Effects(effects);
        }

        @Override
        public void restore(Player player, Effects effects) {
            player.clearActivePotionEffects();
            for (Effect effect : effects.effects()) {
                NamespacedKey key = NamespacedKey.fromString(effect.type());
                PotionEffectType type = key == null ? null : Registry.MOB_EFFECT.get(key);
                if (type == null) {
                    continue; // an effect this server no longer knows
                }
                player.addPotionEffect(new PotionEffect(type, effect.duration(), effect.amplifier(),
                        effect.ambient(), effect.particles(), effect.icon()));
            }
        }
    }

    /**
     * The scoreboard is kept in memory only: a scoreboard of another plugin
     * cannot be written to disk. After a crash the player gets the main
     * scoreboard.
     */
    static final class ScoreboardFacet implements SnapshotFacet<ScoreboardFacet.Choice> {

        /** @param main whether the player saw the main scoreboard */
        record Choice(boolean main) {
        }

        private static final Codec<Choice> CODEC = RecordCodec.of(Choice.class);

        private final Map<UUID, Scoreboard> scoreboards = new ConcurrentHashMap<>();

        @Override
        public String id() {
            return "scoreboard";
        }

        @Override
        public Codec<Choice> codec() {
            return CODEC;
        }

        @Override
        public Choice capture(Player player) {
            Scoreboard scoreboard = player.getScoreboard();
            Scoreboard main = player.getServer().getScoreboardManager().getMainScoreboard();
            if (scoreboard != main) {
                scoreboards.put(player.getUniqueId(), scoreboard);
            }
            return new Choice(scoreboard == main);
        }

        @Override
        public void restore(Player player, Choice choice) {
            Scoreboard kept = scoreboards.remove(player.getUniqueId());
            player.setScoreboard(kept != null
                    ? kept
                    : player.getServer().getScoreboardManager().getMainScoreboard());
        }
    }
}
