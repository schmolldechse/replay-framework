package dev.voldechse.replayframework.adapter.inspect;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.format.RawPacketFrame;

/**
 * Decodes recorded packets into field trees for inspection. Only frames of a
 * replay this adapter can play may be passed in. Implementations are
 * thread-safe and need no player connection.
 */
@FunctionalInterface
public interface PacketInspector {

    /**
     * Decodes one frame.
     *
     * @param frame a recorded frame
     * @return the packet as a tree
     * @throws RuntimeException when the payload cannot be decoded
     */
    PacketField describe(RawPacketFrame frame);
}
