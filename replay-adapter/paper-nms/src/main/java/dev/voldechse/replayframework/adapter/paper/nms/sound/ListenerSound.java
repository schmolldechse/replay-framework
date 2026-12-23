package dev.voldechse.replayframework.adapter.paper.nms.sound;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;

/**
 * A sound the server plays to each player on its own, at a fixed distance in
 * the direction it comes from, because a client would not hear it from where it
 * is.
 *
 * <p>A recording keeps the true place, and the playback does for its viewer
 * what the server does for a player. The recorded sound says so itself: its
 * range is the distance, negated. The range of any other sound says how far it
 * is heard, and is never negative.</p>
 *
 * @param sound the sound as the game has it
 * @param distance how far from its listener it is played, in blocks
 */
public record ListenerSound(SoundEvent sound, float distance) {

    /** Validates the distance. */
    public ListenerSound {
        Objects.requireNonNull(sound, "sound");
        if (!(distance > 0.0F) || !Float.isFinite(distance)) {
            throw new IllegalArgumentException("a listener is at a distance: " + distance);
        }
    }

    /** Reads a recorded sound; empty when it is played where it is. */
    public static Optional<ListenerSound> read(SoundEvent recorded) {
        return recorded.fixedRange()
                .filter(range -> range < 0.0F)
                .map(range -> new ListenerSound(
                        SoundEvent.createVariableRangeEvent(recorded.location()), -range));
    }

    /** The sound as a recording keeps it. */
    public SoundEvent recorded() {
        return SoundEvent.createFixedRangeEvent(sound.location(), -distance);
    }

    /** Where a listener hears it, at its own height, when it comes from a place. */
    public Vec3 heardAt(Vec3 from, Vec3 listener) {
        Vec3 direction = new Vec3(from.x - listener.x, 0.0, from.z - listener.z).normalize();
        return listener.add(direction.scale(distance));
    }
}
