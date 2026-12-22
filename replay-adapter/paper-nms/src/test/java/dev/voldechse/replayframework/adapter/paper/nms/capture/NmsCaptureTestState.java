package dev.voldechse.replayframework.adapter.paper.nms.capture;

import dev.voldechse.replayframework.adapter.paper.capture.CaptureStateIndex;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketCaptureState;

/** Creates the real adapter capture index for packet-definition context tests. */
public final class NmsCaptureTestState {

    private NmsCaptureTestState() {
    }

    public static PacketCaptureState create() {
        return new CaptureStateIndex();
    }
}
