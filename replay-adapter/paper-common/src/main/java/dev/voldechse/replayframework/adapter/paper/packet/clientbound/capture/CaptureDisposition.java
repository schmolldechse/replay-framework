package dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture;

/**
 * What capture does with one observed packet.
 *
 * <p>The definition owns this decision because it knows whether its packet
 * describes the scene, the recipient's state, user-configurable data or only
 * one connection's private protocol state. The registry derives its structural
 * capture eligibility from this value, and the capture bridge routes the
 * packet accordingly. There is no default that silently captures everything.</p>
 */
public enum CaptureDisposition {

    /** The packet belongs to the scene and is replayed to a viewer. */
    SCENE,

    /** The packet describes the state of the player whose connection received it. */
    RECIPIENT_STATE,

    /** The capture policy decides whether the packet is kept. */
    CONFIGURABLE,

    /** The packet is connection-local, viewer-local or otherwise not replay data. */
    DISCARD;

    /** Whether a recording may receive a packet with this disposition. */
    public boolean captures() {
        return this != DISCARD;
    }
}
