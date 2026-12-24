package dev.voldechse.replayframework.adapter.codec;

/**
 * A recorded packet that says nothing on this server, because what it is about
 * does not exist here. Readers go on with the next packet.
 */
public final class MissingEntryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param message which packet it is
     * @param cause why it could not be decoded
     */
    public MissingEntryException(String message, Throwable cause) {
        super(message, cause);
    }
}
