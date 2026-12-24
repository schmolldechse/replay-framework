package dev.voldechse.replayframework.adapter.paper.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.List;
import java.util.Optional;

/**
 * One kind of state a subject has, such as an inventory or health. It holds
 * both sides of the state in one place: how it is read from the server when
 * recording, and how it is rebuilt from its packets when playing back.
 *
 * <p>The state is recorded as the native packets a client would receive for
 * it. A new aspect is a class that implements this interface and an entry in
 * the {@link StateAspects} of its version.</p>
 *
 * @param <S> the server's type of a subject
 * @param <R> what a reading of the aspect holds
 */
public interface StateAspect<S, R> {

    /** Which recorded subjects this aspect belongs to. */
    RecordedSubject.Kind kind();

    /** Whether this subject has the aspect. */
    boolean appliesTo(S subject);

    /**
     * When the server is asked about the aspect, or empty if it reaches
     * the recording by itself, such as health, which the server sends to the
     * player, or effects, which the server hook reports. Such an aspect is read for a checkpoint and for the first
     * reading of a subject only.
     */
    Optional<SubjectSample.Cadence> cadence();

    /**
     * The object whose change by the server means that this aspect of the
     * subject changed, when the subject itself is not that object, such as
     * the inventory of a villager. Only used for an aspect read
     * {@linkplain SubjectSample.Cadence#ON_CHANGE on change}.
     */
    default Object owner(S subject) {
        return subject;
    }

    /**
     * A value that is cheap to compute and changes whenever the state does.
     * {@link Signature} combines the parts of a state. Only called when
     * {@link #cadence()} is present.
     */
    long signature(S subject);

    /** Reads the state on the server thread. The reading holds copies. */
    R read(S subject);

    /** The packets that carry the complete state. */
    List<Object> packets(R reading);

    /**
     * The packets that turn the previous reading into this one, such as only
     * the slots that changed. The default is the complete state.
     */
    default List<Object> changes(R before, R now) {
        return packets(now);
    }

    /** Starts rebuilding the state of one subject from its packets. */
    Decoding decoding();

    /** Rebuilds the aspect from the packets of one track, in order. */
    interface Decoding {

        /** Applies the packet if it belongs to this aspect. Returns whether it did. */
        boolean accept(Object packet);

        /** Adds what the packets built to the state. */
        void finish(SubjectState.Builder state);
    }
}
