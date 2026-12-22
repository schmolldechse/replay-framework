package dev.voldechse.replayframework.adapter.playback.scene;

import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;

/** What the replay shows at the playback position, as the frames played so far describe it. */
public interface SceneQueries {

    /**
     * Decodes where a viewer can be placed to see what the frames spawn,
     * players first. Native packet interpretation remains owned by the
     * versioned adapter.
     *
     * @param world the namespaced key of the world the frames belong to
     */
    List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames);

    /**
     * What the viewer's scene shows, as one consistent copy at the position
     * the viewer was served up to.
     */
    ShownScene shown();

    /**
     * The players found in frames of one world that are not played, such as a
     * world's checkpoint and the frames up to the playback position. Used to
     * locate players in worlds the viewer does not watch.
     *
     * @param world the namespaced key of the world the frames belong to
     */
    List<RecordedPlayer> players(String world, List<RawPacketFrame> frames);
}
