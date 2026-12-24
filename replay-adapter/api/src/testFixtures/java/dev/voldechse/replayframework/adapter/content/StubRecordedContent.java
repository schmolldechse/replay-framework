package dev.voldechse.replayframework.adapter.content;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/** Recorded content for tests that finds nothing in any frame. Tests override what they need. */
public class StubRecordedContent implements RecordedContent {

    @Override
    public RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames) {
        return new RecordedScene(List.of(), List.of());
    }

    @Override
    public Optional<SubjectState> subject(RecordedSubject subject, List<RawPacketFrame> frames) {
        return Optional.empty();
    }

    @Override
    public Optional<SubjectState> block(BlockPosition position, List<RawPacketFrame> frames) {
        return Optional.empty();
    }

    @Override
    public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
        return List.of();
    }
}
