package dev.voldechse.replayframework.hook.event;

import java.util.Collection;

/**
 * Something the server is about to do or has just done, reported by the lines
 * the agent inserts into it.
 *
 * <p>The agent's jar is on the bootstrap class path, where the server's classes
 * and the plugin see the same class. An event therefore knows JDK types only
 * and holds the server's own objects as they are; the adapter of a version
 * knows what they are. The events are reported on the thread the server does
 * it on.</p>
 */
public sealed interface ServerEvent {

    /** A packet the server is about to send to everyone around a position of a dimension. */
    record SentAround(Object dimension, double x, double y, double z, Object packet) implements ServerEvent {
    }

    /** The progress of a block being broken that a level is about to send. */
    record BlockBreaking(Object level, int breakerId, Object position, int progress) implements ServerEvent {
    }

    /** A packet the server is about to send to everyone who tracks an entity. */
    record SentToTrackers(Object entity, Object packet) implements ServerEvent {
    }

    /** A boss bar a player is about to be shown; every kind of bar is reported. */
    record BossBarShown(Object bar) implements ServerEvent {
    }

    /**
     * A particle packet a level is about to send to these players, which are all
     * players of the level when it is addressed to the world.
     */
    record ParticlesSent(Object level, Object receivers, Object packet) implements ServerEvent {
    }

    /**
     * An explosion that has just worked out what it destroys.
     *
     * @param blocks how many blocks it affects
     * @param source the entity that exploded, or {@code null}
     */
    record Exploded(
            Object level,
            Object explosion,
            int blocks,
            Object source,
            Object smallParticles,
            Object largeParticles,
            Object blockParticles,
            Object sound) implements ServerEvent {
    }

    /** An event a level is about to announce to every player of the server. */
    record AnnouncedToAll(Object level, int type, Object position, int data) implements ServerEvent {
    }

    /** A block entity of a level marked itself changed. */
    record BlockEntityChanged(Object level, Object position) implements ServerEvent {
    }

    /** A block of a chunk is about to be set to a state. */
    record BlockSet(Object chunk, Object position, Object state) implements ServerEvent {
    }

    /** What a block entity, an entity or an inventory holds changes. */
    record ContentsChanged(Object owner) implements ServerEvent {
    }

    /** Data from a command or a chunk is about to be loaded into an entity, which still is as it was. */
    record EntityLoading(Object entity) implements ServerEvent {
    }

    /** Data was loaded into an entity. */
    record EntityLoaded(Object entity) implements ServerEvent {
    }

    /** A living entity has a status effect that is new or changed. */
    record EffectActive(Object entity, Object effect) implements ServerEvent {
    }

    /** A living entity does not have these status effects any more. */
    record EffectsEnded(Object entity, Collection<?> effects) implements ServerEvent {
    }
}
