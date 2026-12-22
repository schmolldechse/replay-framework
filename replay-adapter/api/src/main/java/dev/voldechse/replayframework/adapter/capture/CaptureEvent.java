package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import java.util.UUID;

/**
 * One thing an adapter captured for one recording. Every event names the
 * track it belongs to; what it carries is up to the kind of event.
 */
public sealed interface CaptureEvent permits CapturedPacket, SubjectPresence {

    /** When it was captured. */
    CapturePoint at();

    /** The scene observation whose recording it belongs to; no other recording accepts it. */
    UUID observation();

    /** The track it belongs to. */
    TrackTarget target();

    /** The category a recording's capture policy decides about. */
    PacketDisposition disposition();

    /** The bytes it holds in memory until it is written. */
    int payloadBytes();
}
