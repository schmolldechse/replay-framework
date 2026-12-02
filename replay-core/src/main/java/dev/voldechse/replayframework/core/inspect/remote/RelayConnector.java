package dev.voldechse.replayframework.core.inspect.remote;

import java.util.concurrent.CompletionStage;

/**
 * Reaches the relay as the server of a session. Sessions know only this, so
 * another transport can take its place.
 */
public interface RelayConnector extends AutoCloseable {

    /**
     * Opens a session at the relay.
     *
     * @param events what happens on the connection
     * @return the connection, once the relay has named the session
     */
    CompletionStage<Connection> connect(Events events);

    /** Releases the transport; open connections are cut. */
    @Override
    void close();

    /** What a connection reports, one call at a time and in order. */
    interface Events {

        /** A browser has reached the session; it has proven nothing yet. */
        void joined(int browser);

        /** A browser has sent a frame. */
        void received(int browser, byte[] frame);

        /** A browser has gone. */
        void left(int browser);

        /** The relay is gone, without {@link Connection#close()} being called. */
        void lost();
    }

    /** One session at the relay. */
    interface Connection {

        /**
         * The session.
         *
         * @return the name the relay gave it
         */
        String session();

        /** Sends a frame to a browser; frames arrive in the order of the calls. */
        void send(int browser, byte[] frame);

        /** Asks the relay to close a browser. */
        void disconnect(int browser);

        /**
         * Leaves the relay once everything sent before is on its way.
         *
         * @return completes when the connection is closed
         */
        CompletionStage<Void> close();
    }
}
