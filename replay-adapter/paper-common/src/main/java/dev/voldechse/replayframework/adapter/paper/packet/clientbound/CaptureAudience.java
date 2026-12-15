package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

/**
 * Who a packet belongs to and what makes its event public. A definition
 * declares this with its copy identity in {@link PacketDelivery}.
 */
public enum CaptureAudience {
    /** Public scene only when the server-sends hook confirms the event. */
    SERVER_AUTHORITY,
    /** Inherently public world effect captured from any recipient copy. */
    EAR_WORLD_INHERENT,
    /** World effect that is public only when at least two recipients see it. */
    EAR_WORLD_MULTI_RECIPIENT,
    /** One recipient's private perspective effect. */
    RECIPIENT_EFFECT,
    /** Chat whose publicity follows recipient coverage and the chat policy. */
    CHAT,
    /** Title/action bar announcement, public only with opt-in and coverage. */
    ANNOUNCEMENT,
    /** Shared world state merged across recipient copies. */
    SHARED_STATE,
    /** The scene supplies the packet itself; observations through players are dropped. */
    DELIVERED_BY_SCENE
}
