package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.TrackKey;

/**
 * A track before its replay-unique ID is assigned. Each variant carries only
 * the metadata needed to create the corresponding {@link
 * dev.voldechse.replayframework.format.track.TrackSpec}.
 */
sealed interface TrackDraft permits TrackDraft.Global, TrackDraft.World, TrackDraft.Subject, TrackDraft.BlockState {

    /** The key under which the track is stored. */
    TrackKey key();

    /** The global scene track. */
    record Global() implements TrackDraft {
        @Override
        public TrackKey key() {
            return TrackKey.global();
        }
    }

    /**
     * A world scene track.
     *
     * @param world the namespaced world key
     */
    record World(String world) implements TrackDraft {
        @Override
        public TrackKey key() {
            return TrackKey.world(world);
        }
    }

    /**
     * A subject state track.
     *
     * @param subject the subject metadata
     */
    record Subject(SubjectSpec subject) implements TrackDraft {
        @Override
        public TrackKey key() {
            return TrackKey.subject(subject.id());
        }
    }

    /**
     * A block state track.
     *
     * @param world the namespaced world key
     */
    record BlockState(String world) implements TrackDraft {
        @Override
        public TrackKey key() {
            return TrackKey.blockState(world);
        }
    }
}
