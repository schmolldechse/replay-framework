package dev.voldechse.replayframework.adapter.playback;

import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/** Builds the recorded state of a subject from the frames of its subject state track. */
public interface SubjectStateDecoder {

    /**
     * The state of a subject from the frames of its state track: the
     * checkpoint at the playback position's barrier, then the frames up to
     * the position.
     */
    Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames);
}
