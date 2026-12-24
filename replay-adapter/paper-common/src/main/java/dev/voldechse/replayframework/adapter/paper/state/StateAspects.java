package dev.voldechse.replayframework.adapter.paper.state;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The aspects of one version, for recording and for playback. Reading,
 * change detection and decoding go through this list, so none of them knows
 * a particular aspect.
 *
 * @param <S> the server's type of a subject
 */
public final class StateAspects<S> {

    private final List<StateAspect<S, ?>> aspects;

    public StateAspects(List<StateAspect<S, ?>> aspects) {
        this.aspects = List.copyOf(Objects.requireNonNull(aspects, "aspects"));
    }

    /** Whether any aspect is looked at for this subject. */
    public boolean isSampled(S subject) {
        return aspects.stream().anyMatch(aspect -> aspect.appliesTo(subject) && aspect.cadence().isPresent());
    }

    /**
     * The sample of a subject, or empty if no aspect of it is looked at. It
     * carries the aspects the recording asks the server about and the ones
     * the server sends by itself.
     *
     * @param changed whether the server changed an object, such as an inventory
     */
    public Optional<SubjectSample> sample(
            S subject, CaptureSubject captured, Predicate<Object> changed) {
        List<StateAspect<S, ?>> due = new ArrayList<>();
        boolean mayHaveChanged = false;
        for (StateAspect<S, ?> aspect : aspects) {
            if (aspect.appliesTo(subject) && aspect.cadence().isPresent()) {
                due.add(aspect);
                mayHaveChanged |= aspect.cadence().get() == SubjectSample.Cadence.EVERY_TICK
                        || changed.test(subject) || changed.test(aspect.owner(subject));
            }
        }
        if (due.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new SubjectSample(captured, mayHaveChanged, () -> {
            long signature = Signature.EMPTY;
            for (StateAspect<S, ?> aspect : due) {
                signature = Signature.with(signature, aspect.signature(subject));
            }
            return signature;
        }, () -> reading(subject)));
    }

    /** The packets that carry the complete state of a subject, empty if it has none. */
    public List<Object> snapshot(S subject) {
        List<Object> packets = new ArrayList<>();
        for (StateAspect<S, ?> aspect : aspects) {
            if (aspect.appliesTo(subject)) {
                packets.addAll(packets(aspect, subject));
            }
        }
        return packets;
    }

    /** Rebuilds the state of a subject from the packets of its track. */
    public Optional<SubjectState> decode(RecordedSubject.Kind kind, List<Object> packets) {
        List<StateAspect.Decoding> decodings = new ArrayList<>();
        for (StateAspect<S, ?> aspect : aspects) {
            if (aspect.kind() == kind) {
                decodings.add(aspect.decoding());
            }
        }
        boolean known = false;
        for (Object packet : packets) {
            for (StateAspect.Decoding decoding : decodings) {
                known |= decoding.accept(packet);
            }
        }
        if (!known) {
            return Optional.empty();
        }
        SubjectState.Builder state = SubjectState.builder();
        decodings.forEach(decoding -> decoding.finish(state));
        return Optional.of(state.build());
    }

    private SubjectSample.Reading reading(S subject) {
        List<Part<S>> parts = new ArrayList<>();
        for (StateAspect<S, ?> aspect : aspects) {
            if (aspect.appliesTo(subject)) {
                parts.add(part(aspect, subject));
            }
        }
        return new Reading<>(List.copyOf(parts));
    }

    private static <S, R> List<Object> packets(StateAspect<S, R> aspect, S subject) {
        return aspect.packets(aspect.read(subject));
    }

    @SuppressWarnings("unchecked")
    private static <S> Part<S> part(StateAspect<S, ?> aspect, S subject) {
        StateAspect<S, Object> typed = (StateAspect<S, Object>) aspect;
        return new Part<>(typed, typed.read(subject));
    }

    /** One aspect and what it read. */
    private record Part<S>(StateAspect<S, Object> aspect, Object reading) {

        List<Object> packets() {
            return aspect.packets(reading);
        }

        List<Object> changesSince(Part<S> before) {
            if (before.aspect != aspect) {
                return packets();
            }
            // The server sends such an aspect to the recording by itself.
            return aspect.cadence().isEmpty() ? List.of() : aspect.changes(before.reading, reading);
        }
    }

    private record Reading<S>(List<Part<S>> parts) implements SubjectSample.Reading {

        @Override
        public List<Object> packets() {
            List<Object> packets = new ArrayList<>();
            parts.forEach(part -> packets.addAll(part.packets()));
            return packets;
        }

        @Override
        public List<Object> changesSince(SubjectSample.Reading previous) {
            if (!(previous instanceof Reading<?> other) || other.parts.size() != parts.size()) {
                return packets();
            }
            @SuppressWarnings("unchecked")
            List<Part<S>> before = (List<Part<S>>) (List<?>) other.parts;
            List<Object> changes = new ArrayList<>();
            for (int index = 0; index < parts.size(); index++) {
                changes.addAll(parts.get(index).changesSince(before.get(index)));
            }
            return changes;
        }
    }
}
