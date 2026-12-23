package dev.voldechse.replayframework.adapter.replay;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import org.bukkit.entity.Player;

/**
 * The packets of one replay. Whoever reads them, for a viewer or without one,
 * comes from here, because only the replay knows what the numbers in its
 * packets mean.
 *
 * <p>An entry of the recording server that this server lacks does not stop
 * anybody: {@link #content()} and a playback leave it out, or show what
 * Minecraft uses when nothing is said. {@link #inspector()} names it as it was
 * recorded.</p>
 *
 * <p>Implementations are thread-safe and hold no resources.</p>
 */
public interface ReplayPackets {

    /** Understands what the packets recorded. */
    RecordedContent content();

    /** Decodes single packets into field trees. */
    PacketInspector inspector();

    /**
     * Opens a bridge that shows the packets to one prepared viewer.
     *
     * @param viewer Paper viewer at the integration boundary
     * @param identity the identities of the playback
     */
    PlaybackBridge openPlayback(Player viewer, PlaybackIdentityContext identity);
}
