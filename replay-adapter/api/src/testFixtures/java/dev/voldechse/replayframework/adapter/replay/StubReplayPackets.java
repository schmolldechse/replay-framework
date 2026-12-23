package dev.voldechse.replayframework.adapter.replay;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Player;

/** The packets of a replay a test knows the content of; it must neither inspect nor show them unless it says how. */
public class StubReplayPackets implements ReplayPackets {

    /** The numbers of packets that nobody decodes. */
    public static final PayloadNumbers NO_NUMBERS = new PayloadNumbers(List.of(), Map.of());

    private final RecordedContent content;

    public StubReplayPackets() {
        this(new StubRecordedContent());
    }

    public StubReplayPackets(RecordedContent content) {
        this.content = content;
    }

    @Override
    public RecordedContent content() {
        return content;
    }

    @Override
    public PacketInspector inspector() {
        throw new AssertionError("no packet must be inspected");
    }

    @Override
    public PlaybackBridge openPlayback(Player viewer, PlaybackIdentityContext identity) {
        throw new AssertionError("no viewer must be needed");
    }
}
