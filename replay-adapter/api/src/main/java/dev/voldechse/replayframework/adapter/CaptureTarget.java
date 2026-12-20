package dev.voldechse.replayframework.adapter;

import java.util.Objects;

/**
 * The typed destination of one capture event. Unlike a tag enum that is later
 * mapped by a central switch, each variant describes the domain data the
 * receiving track type needs; optional metadata that does not belong to the
 * target cannot be set on it.
 */
public sealed interface CaptureTarget
        permits CaptureTarget.GlobalScene, CaptureTarget.WorldScene,
                CaptureTarget.SubjectState, CaptureTarget.BlockState,
                CaptureTarget.SubjectPresence {

    /** World-wide scene packets that apply in every world. */
    record GlobalScene() implements CaptureTarget {
        /** The single instance of this target. */
        public static final GlobalScene INSTANCE = new GlobalScene();
    }

    /** Scene packets of the packet's world, taken from the context world. */
    record WorldScene() implements CaptureTarget {
        /** The single instance of this target. */
        public static final WorldScene INSTANCE = new WorldScene();
    }

    /**
     * State packets of one subject.
     *
     * @param subject the subject and its display metadata
     */
    record SubjectState(CaptureSubject subject) implements CaptureTarget {
        public SubjectState {
            Objects.requireNonNull(subject, "subject");
        }
    }

    /** State packets of a block in the packet's world, taken from the context world. */
    record BlockState() implements CaptureTarget {
        /** The single instance of this target. */
        public static final BlockState INSTANCE = new BlockState();
    }

    /**
     * A subject entered or left the recording. It carries no packet.
     *
     * @param subject the subject
     * @param present whether it became part of the recording
     */
    record SubjectPresence(CaptureSubject subject, boolean present) implements CaptureTarget {
        public SubjectPresence {
            Objects.requireNonNull(subject, "subject");
        }
    }

    /** The global scene target. */
    static GlobalScene globalScene() {
        return GlobalScene.INSTANCE;
    }

    /** The world scene target. */
    static WorldScene worldScene() {
        return WorldScene.INSTANCE;
    }

    /** The subject state target. */
    static SubjectState subjectState(CaptureSubject subject) {
        return new SubjectState(subject);
    }

    /** The block state target. */
    static BlockState blockState() {
        return BlockState.INSTANCE;
    }

    /** The subject presence target. */
    static SubjectPresence presence(CaptureSubject subject, boolean present) {
        return new SubjectPresence(subject, present);
    }
}
