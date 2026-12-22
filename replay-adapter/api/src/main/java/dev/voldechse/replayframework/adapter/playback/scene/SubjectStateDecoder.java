package dev.voldechse.replayframework.adapter.playback.scene;

import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/** Builds the recorded state of a subject from the frames of its subject track. */
public interface SubjectStateDecoder {

    /**
     * The state of a subject from the frames of its track: the
     * checkpoint at the playback position's barrier, then the frames up to
     * the position.
     */
    Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames);
}
