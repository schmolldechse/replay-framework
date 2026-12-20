package dev.voldechse.replayframework.adapter.paper.v26_2.argus;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.argus.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.v26_2.state.Paper26_2StateAspects;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * Looks at the subjects of a Paper 26.2 level and hands what it sees to the
 * {@linkplain Paper26_2StateAspects aspects}, which know what a subject's
 * state is and how it is recorded.
 *
 * <p>Called on the server thread. The packets hold copies of the items, so
 * they can be encoded later on another thread.</p>
 */
public final class Paper26_2SubjectStates {

    private Paper26_2SubjectStates() {
    }

    /**
     * Looks at the subjects of a level inside the areas, for Argus: its
     * players, and the entities whose state no client receives without
     * opening them. Finding an entity is cheap; its state is only looked at
     * when it may have changed.
     *
     * @param changed whether the server changed an object, such as an inventory
     */
    public static List<SubjectSample> samples(ServerLevel level, List<AABB> areas, Predicate<Object> changed) {
        List<SubjectSample> samples = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (inside(areas, player)) {
                Paper26_2StateAspects.ALL.sample(player, subject(player), changed).ifPresent(samples::add);
            }
        }
        for (AABB area : areas) {
            for (Entity entity : level.getEntities(
                    (Entity) null, area,
                    entity -> !(entity instanceof ServerPlayer) && Paper26_2StateAspects.ALL.isSampled(entity))) {
                Paper26_2StateAspects.ALL.sample(entity, subject(entity), changed).ifPresent(samples::add);
            }
        }
        return samples;
    }

    /** The complete state of every subject of a level that the recording keeps, for a checkpoint. */
    public static List<Subject> snapshot(ServerLevel level, Predicate<Entity> kept) {
        List<Subject> subjects = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!kept.test(entity)) {
                continue;
            }
            List<Object> packets = Paper26_2StateAspects.ALL.snapshot(entity);
            if (!packets.isEmpty()) {
                List<Packet<?>> typed = new ArrayList<>(packets.size());
                packets.forEach(packet -> typed.add((Packet<?>) packet));
                subjects.add(new Subject(subject(entity), typed));
            }
        }
        return subjects;
    }

    /** The state track subject of an entity or a player. */
    public static TrackSubject trackSubject(Entity entity) {
        return entity instanceof ServerPlayer player
                ? TrackSubject.player(player.getUUID())
                : TrackSubject.entity(entity.getUUID());
    }

    private static CaptureSubject subject(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return new CaptureSubject(TrackSubject.player(player.getUUID()), player.getGameProfile().name());
        }
        String label = entity.getCustomName() != null ? entity.getCustomName().getString() : "";
        return new CaptureSubject(
                TrackSubject.entity(entity.getUUID()),
                label,
                Optional.of(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()));
    }

    private static boolean inside(List<AABB> areas, Entity entity) {
        for (AABB area : areas) {
            if (area.contains(entity.position())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The complete state of one subject.
     *
     * @param subject the subject
     * @param packets its native packets
     */
    public record Subject(CaptureSubject subject, List<Packet<?>> packets) {
        public Subject {
            packets = List.copyOf(packets);
        }
    }
}
