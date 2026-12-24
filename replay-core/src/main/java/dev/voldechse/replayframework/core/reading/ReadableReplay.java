package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedReplay;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.api.replay.content.ReplayMoment;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.async.Background;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;

/** Offers the content of an opened replay to callers that must not wait. */
public final class ReadableReplay implements RecordedReplay {

    private final ReplayContent content;
    private final Executor executor;

    /**
     * @param content the opened replay
     * @param executor runs the questions, which block
     */
    public ReadableReplay(ReplayContent content, Executor executor) {
        this.content = Objects.requireNonNull(content, "content");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public ReplayId replayId() {
        return content.id();
    }

    @Override
    public Instant startedAt() {
        return content.startedAt();
    }

    @Override
    public Duration duration() {
        return content.duration();
    }

    @Override
    public List<RecordedWorld> worlds() {
        return List.copyOf(content.worlds().values());
    }

    @Override
    public List<RecordedSubject> subjects() {
        return List.copyOf(content.subjects());
    }

    @Override
    public Set<MissingEntry> missingEntries() {
        return content.missingEntries();
    }

    @Override
    public ReplayMoment at(Duration position) {
        if (Objects.requireNonNull(position, "position").isNegative()) {
            throw new IllegalArgumentException("position must not be negative");
        }
        return new Moment(position.compareTo(duration()) > 0 ? duration() : position);
    }

    private final class Moment implements ReplayMoment {
        private final Duration position;

        private Moment(Duration position) {
            this.position = position;
        }

        @Override
        public Duration position() {
            return position;
        }

        @Override
        public CompletionStage<List<RecordedPlayer>> players() {
            return ask(() -> content.players(position));
        }

        @Override
        public CompletionStage<List<RecordedEntity>> entities(Key world) {
            Objects.requireNonNull(world, "world");
            return ask(() -> content.entities(world.asString(), position));
        }

        @Override
        public CompletionStage<Optional<SubjectState>> state(RecordedSubject subject) {
            Objects.requireNonNull(subject, "subject");
            return ask(() -> content.state(subject, position));
        }

        @Override
        public CompletionStage<Optional<SubjectState>> container(Key world, BlockPosition block) {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(block, "block");
            return ask(() -> content.container(world.asString(), block, position));
        }

        private <T> CompletionStage<T> ask(Callable<T> question) {
            return Background.supply(executor, content.id(), question);
        }
    }
}
