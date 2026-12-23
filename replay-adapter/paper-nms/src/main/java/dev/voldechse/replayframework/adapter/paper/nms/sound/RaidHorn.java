package dev.voldechse.replayframework.adapter.paper.nms.sound;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * The horn of a raid.
 *
 * <p>A client plays it so quietly that it carries sixteen blocks. The server
 * therefore plays it to each player on its own, thirteen blocks away in the
 * direction the wave comes from. A recording keeps where that is, and the
 * playback does for its viewer what the server does for a player.</p>
 *
 * <p>A recorded horn is told from one a plugin plays at a place by its range:
 * it is the distance to the listener, and the horn of the game has none.</p>
 */
public final class RaidHorn {

    private static final float DISTANCE = 13.0F;
    private static final float VOLUME = 64.0F;
    private static final SoundEvent RECORDED = new SoundEvent(
            SoundEvents.RAID_HORN.value().location(), Optional.of(DISTANCE));

    private RaidHorn() {
    }

    /** The packet a recording keeps of a horn that calls a wave from this place. */
    public static ClientboundSoundPacket recorded(Vec3 from, long variant) {
        return new ClientboundSoundPacket(
                Holder.direct(RECORDED), SoundSource.NEUTRAL, from.x, from.y, from.z, VOLUME, 1.0F, variant);
    }

    /** Whether a sound is a recorded horn. */
    public static boolean is(SoundEvent sound) {
        return RECORDED.equals(sound);
    }

    /** The packet a listener gets of a recorded horn, as the server would place it. */
    public static ClientboundSoundPacket heard(Vec3 from, Vec3 listener, long variant) {
        Vec3 direction = new Vec3(from.x - listener.x, 0.0, from.z - listener.z).normalize();
        Vec3 near = listener.add(direction.scale(DISTANCE));
        return new ClientboundSoundPacket(
                SoundEvents.RAID_HORN, SoundSource.NEUTRAL, near.x, near.y, near.z, VOLUME, 1.0F, variant);
    }
}
