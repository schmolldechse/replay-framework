package dev.voldechse.replayframework.format;

/**
 * Minecraft protocol phases. A replay holds packets of {@link #PLAY} only. The
 * others are named where an adapter lists everything its server can send.
 */
public enum PacketPhase {
    /** Client configuration packets required before the play view. */
    CONFIGURATION,
    /** Packets of the running game. */
    PLAY,
    /** Server-list/status protocol packets. */
    STATUS,
    /** Login protocol packets. */
    LOGIN,
    /** Handshake protocol packets. */
    HANDSHAKING
}
