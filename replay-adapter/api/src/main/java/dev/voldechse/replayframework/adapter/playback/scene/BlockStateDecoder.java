package dev.voldechse.replayframework.adapter.playback.scene;

import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/** Builds the recorded contents of a block from the frames of its world's container track. */
public interface BlockStateDecoder {

    /**
     * The state of a block from the frames of its world's container track:
     * the checkpoint at the playback position's barrier, then the frames up
     * to the position.
     */
    Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames);
}
