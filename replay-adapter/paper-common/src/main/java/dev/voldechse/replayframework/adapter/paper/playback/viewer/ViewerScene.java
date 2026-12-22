package dev.voldechse.replayframework.adapter.paper.playback.viewer;

import dev.voldechse.replayframework.adapter.paper.playback.scene.SceneModel;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/**
 * What a viewer's playback knows about the scene: a model of the players,
 * entities and containers that the frames it plays describe, and the decoding
 * of subject and container tracks.
 * Implemented once per version, because it reads Minecraft packets.
 */
public interface ViewerScene {

    /** A scene that knows nothing yet; the frames of a view are observed into one before it is shown. */
    SceneModel newModel();

    /** The players found in frames that are not played, such as another world's. */
    List<RecordedPlayer> players(String world, List<RawPacketFrame> frames);

    /** Builds the state of a subject from the frames of its track. */
    Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames);

    /** Builds the contents of a container from its world's container track. */
    Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames);

    /** Where a viewer can be placed: the players and entities that frames of a world spawn. */
    List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames);
}
