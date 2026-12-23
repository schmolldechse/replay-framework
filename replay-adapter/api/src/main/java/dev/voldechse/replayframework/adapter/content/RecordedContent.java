package dev.voldechse.replayframework.adapter.content;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;

/**
 * Understands what an adapter recorded. Everything the framework says about
 * the content of a replay comes from here, whether a viewer watches it or
 * nobody does. Only frames of a replay this adapter can play may be passed in.
 *
 * <p>An adapter has one, which every reader shares: implementations keep
 * nothing between calls, are thread-safe and need no player connection.</p>
 */
public interface RecordedContent {

    /**
     * The scene of one recorded world. Each world has a scene of its own:
     * an entity keeps its ID when it changes the world, so frames of several
     * worlds say nothing about each other's entities.
     *
     * @param world the namespaced key of the world
     * @param global the frames of the global track that restore it at a
     *               position; they name the players
     * @param frames the frames of the world's track that restore it at the
     *               same position
     */
    RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames);

    /**
     * The state of a subject.
     *
     * @param frames the frames that restore the subject's track at a position
     * @return the state; empty when the frames describe none
     */
    Optional<SubjectState> subject(RecordedSubject subject, List<RawPacketFrame> frames);

    /**
     * The contents of a block.
     *
     * @param frames the frames that restore the container track of the
     *               block's world at a position
     * @return the contents; empty when the frames know no such block
     */
    Optional<SubjectState> block(BlockPosition position, List<RawPacketFrame> frames);

    /**
     * Where a viewer can be placed to see what the frames spawn, players
     * first.
     *
     * @param world the namespaced key of the world the frames belong to
     */
    List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames);
}
