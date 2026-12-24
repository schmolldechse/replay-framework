package dev.voldechse.replayframework.adapter.paper.state;

import static org.junit.jupiter.api.Assertions.assertNotEquals;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToLongFunction;
import org.junit.jupiter.api.Test;

class StateAspectsTest {

    private static final CaptureSubject PLAYER =
            new CaptureSubject(TrackSubject.player(UUID.randomUUID()), "Alex");

    @Test
    void changesOfTwoAspectsDoNotCancelEachOtherOut() {
        StateAspects<State> aspects = new StateAspects<>(List.of(
                new Aspect(State::first), new Aspect(State::second)));

        assertNotEquals(signature(aspects, new State(16, 100)), signature(aspects, new State(15, 131)));
    }

    private static long signature(StateAspects<State> aspects, State state) {
        return aspects.sample(state, PLAYER, changed -> false).orElseThrow().signature().getAsLong();
    }

    private record State(long first, long second) {
    }

    /** An aspect that is one number of the state. */
    private record Aspect(ToLongFunction<State> value) implements StateAspect<State, Long> {

        @Override
        public RecordedSubject.Kind kind() {
            return RecordedSubject.Kind.PLAYER;
        }

        @Override
        public boolean appliesTo(State subject) {
            return true;
        }

        @Override
        public Optional<SubjectSample.Cadence> cadence() {
            return Optional.of(SubjectSample.Cadence.EVERY_TICK);
        }

        @Override
        public long signature(State subject) {
            return value.applyAsLong(subject);
        }

        @Override
        public Long read(State subject) {
            return value.applyAsLong(subject);
        }

        @Override
        public List<Object> packets(Long reading) {
            return List.of(reading);
        }

        @Override
        public Decoding decoding() {
            throw new UnsupportedOperationException("nothing is played back here");
        }
    }
}
