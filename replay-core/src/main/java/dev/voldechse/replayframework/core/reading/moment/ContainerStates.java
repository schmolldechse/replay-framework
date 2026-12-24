package dev.voldechse.replayframework.core.reading.moment;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/** The contents of the containers of one replay, read from the track of their world. */
public final class ContainerStates extends StateTracks<ContainerTrack, BlockPosition> {

    private final RecordedContent content;

    /**
     * @param manifest the replay
     * @param content understands its frames
     * @param positions reads its tracks
     */
    public ContainerStates(ReplayManifest manifest, RecordedContent content, PositionReaders positions) {
        super(ContainerTrack.class, manifest, positions);
        this.content = Objects.requireNonNull(content, "content");
    }

    /** The contents of a container at a position. */
    public Optional<SubjectState> contents(String world, BlockPosition block, Duration position) throws IOException {
        return state(ContainerTrack.key(world), block, position);
    }

    @Override
    protected OptionalLong since(ContainerTrack track, long positionNanos) {
        return OptionalLong.of(0L);
    }

    @Override
    protected Optional<SubjectState> decode(BlockPosition block, List<RawPacketFrame> frames) {
        return content.block(block, frames);
    }
}
