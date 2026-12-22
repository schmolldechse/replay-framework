package dev.voldechse.replayframework.core.playback.state;

import dev.voldechse.replayframework.adapter.playback.scene.BlockStateDecoder;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/** The contents of the containers of one playback, read from the track of their world. */
public final class ContainerStates extends StateTracks<ContainerTrack, BlockPosition> {

    private final BlockStateDecoder decoder;

    public ContainerStates(ReplayManifest manifest, BlockStateDecoder decoder, Opener opener) {
        super(ContainerTrack.class, manifest, opener);
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    /** The contents of a container at a playback position. */
    public Optional<SubjectState> contents(String world, BlockPosition block, Duration position) throws IOException {
        return state(ContainerTrack.key(world), block, position);
    }

    @Override
    protected OptionalLong since(ContainerTrack track, long positionNanos) {
        return OptionalLong.of(0L);
    }

    @Override
    protected Optional<SubjectState> decode(BlockPosition block, List<RawPacketFrame> frames) {
        return decoder.decodeBlock(block, frames);
    }
}
