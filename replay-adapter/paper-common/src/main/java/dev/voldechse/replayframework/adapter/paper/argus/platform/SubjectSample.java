package dev.voldechse.replayframework.adapter.paper.argus.platform;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * One look at a subject on the server thread. A subject that is in the
 * coverage is seen every tick. Its state is only looked at when it may have
 * changed.
 *
 * <p>The signature changes whenever the recorded state does. Only when it
 * changed, or when the subject is new to a recording, Argus takes a
 * {@link Reading} and publishes it.</p>
 *
 * @param subject the subject and its display label
 * @param changed whether the state may have changed since the last tick, when
 *                it is {@code false}, the signature is only asked for if the
 *                subject is new to the recording
 * @param signature computes a value that changes whenever the recorded state changes
 * @param reading takes a reading of the complete state, only called when it
 *                is published
 */
public record SubjectSample(
        CaptureSubject subject,
        boolean changed,
        LongSupplier signature,
        Supplier<Reading> reading) {

    public SubjectSample {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(reading, "reading");
    }

    /** When the server is asked about an aspect of a subject. */
    public enum Cadence {
        /**
         * Every server tick, for state that changes often and is watched
         * closely, such as a player's inventory.
         */
        EVERY_TICK,
        /**
         * Only when the server says it changed, such as the inventory of an
         * entity, which nobody receives unless they open it.
         */
        ON_CHANGE
    }

    /** A snapshot of a subject's state, as native packets. */
    public interface Reading {

        /** The native packets that carry the complete state. */
        List<Object> packets();

        /**
         * The native packets that turn the previous reading into this one,
         * such as only the slots that changed. The default is the complete
         * state.
         *
         * @param previous the reading published before
         */
        default List<Object> changesSince(Reading previous) {
            return packets();
        }
    }
}
