package dev.voldechse.replayframework.adapter.paper.playback.viewer;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.content.SceneModel;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerInteractions;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.inventory.EquipmentSlot;

/**
 * The version-specific parts of one viewer's playback, created by
 * {@link dev.voldechse.replayframework.adapter.paper.playback.PlaybackHooks#open}.
 * {@link dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge} drives them.
 */
public interface ViewerParts {

    /** Decodes recorded packets, and encodes packets with the viewer connection's live codec. */
    PacketCodec<Object> codec();

    /** The PLAY clientbound descriptor of a live packet object, empty for anything else. */
    Optional<PacketDescriptor> classify(Object livePacket);

    /** Creates the rewriter of the playback session's identity space. */
    ViewerRewriter rewriter(PlaybackIdentityContext context, int observerEntityId);

    /**
     * Takes the live teams and objectives away from the viewer's client. The
     * packets for that are passed to {@code write}, on the server thread.
     */
    void hideLiveScoreboard(Consumer<List<Object>> write);

    /** Sends the viewer the live scoreboard in full again, on the server thread. */
    void restoreLiveScoreboard();

    /** The native packet that sets the ticking of the viewer's client. */
    Object tickingState(ViewerSimulation.State state);

    /** The resetter of the viewer's client. */
    ViewResetter resetter();

    /** A scene that knows nothing yet; the frames of a view are observed into one before it is shown. */
    SceneModel newScene();

    /**
     * Adds the handler that reads the viewer's clicks on replay entities and
     * recorded containers. Called on the connection's event loop.
     */
    void installInteractions(Channel channel, Interactions interactions);

    /** Removes the handler {@link #installInteractions} added. Called on the connection's event loop. */
    void uninstallInteractions(Channel channel);

    /** What the bridge offers the version's parts. */
    interface Callbacks {

        /** Writes a native packet to the viewer, such as one that removes a replay entity. */
        void write(Object packet);

        /** Fails the playback. */
        void fail(Throwable failure);
    }

    /** What the interaction handler asks of the playback. */
    interface Interactions {

        /** What the scene shows of the entity the viewer's client knows by this ID. */
        Optional<RecordedEntity> entity(int clientEntityId);

        /** Receives a click on a replay entity. */
        void entityInteracted(ViewerInteractions.EntityInteraction interaction);

        /** The click on a recorded container at a position, when there is one. */
        Optional<ViewerInteractions.BlockInteraction> block(BlockPosition position, EquipmentSlot hand);

        /** Receives a click on a recorded container. */
        void blockInteracted(ViewerInteractions.BlockInteraction interaction);

        /** Reports a failure; the packet passes on. */
        void fail(Throwable failure);
    }
}
