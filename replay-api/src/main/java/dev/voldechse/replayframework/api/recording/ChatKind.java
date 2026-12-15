package dev.voldechse.replayframework.api.recording;

/** The protocol form in which a chat message was delivered. */
public enum ChatKind {
    /** Signed or unsigned player chat. */
    PLAYER,
    /** Decoration-only chat without a signed message chain. */
    DISGUISED,
    /** Server system message, including action bars. */
    SYSTEM
}
