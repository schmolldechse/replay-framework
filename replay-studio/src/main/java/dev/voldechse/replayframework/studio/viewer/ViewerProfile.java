package dev.voldechse.replayframework.studio.viewer;

import java.util.Objects;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

/**
 * How a viewer looks and moves during playback: flying freely, untouchable,
 * with an empty inventory for the control items.
 *
 * <p>The client ends the flight when the viewer touches the ground. They walk
 * then like everybody else, and pressing jump twice lets them fly again. Without
 * gravity every jump would carry them away slowly.</p>
 *
 * <p>The HUD shows full health, full food and no experience, so none of the
 * player's real values are visible while they watch. Everything changed here
 * is captured by the snapshot facets first.</p>
 */
final class ViewerProfile {

    private static final float DEFAULT_FLY_SPEED = 0.1F;
    private static final float DEFAULT_WALK_SPEED = 0.2F;

    private final GameMode gameMode;

    ViewerProfile(GameMode gameMode) {
        this.gameMode = Objects.requireNonNull(gameMode, "gameMode");
    }

    @SuppressWarnings("deprecation")
    void apply(Player player) {
        player.leaveVehicle();
        player.eject();
        player.setGameMode(gameMode);

        player.getInventory().clear(); // every slot, armor and off hand included
        player.setItemOnCursor(null);

        player.setHealth(player.getMaxHealth());
        player.setAbsorptionAmount(0.0);
        player.setFoodLevel(20);
        player.setSaturation(5.0F);
        player.setExhaustion(0.0F);
        player.setRemainingAir(player.getMaximumAir());
        player.setTotalExperience(0);
        player.setLevel(0);
        player.setExp(0.0F);

        player.setAllowFlight(true);
        player.setFlying(true);
        player.setFlySpeed(DEFAULT_FLY_SPEED);
        player.setWalkSpeed(DEFAULT_WALK_SPEED);
        player.setGravity(true);
        player.setFallDistance(0.0F);

        player.setInvulnerable(true);
        player.setInvisible(false);
        player.setGlowing(false);
        player.setCollidable(false);
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.clearActivePotionEffects();
    }
}
