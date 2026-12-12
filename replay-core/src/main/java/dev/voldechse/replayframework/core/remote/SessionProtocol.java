package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

/**
 * What the browsers of one session can ask for. Every request has a
 * {@code type} and a number, {@code request}; the session answers with the
 * same number. One instance serves one session and is closed with it.
 */
public interface SessionProtocol extends AutoCloseable {

    /**
     * Where the viewer shows sessions of this protocol.
     *
     * @return the route of their links, such as {@code i}
     */
    String route();

    /**
     * Names the protocol in the derivation of the keys, so that a viewer of
     * one protocol cannot talk to a session of another.
     *
     * @return the name, such as {@code inspect}
     */
    String purpose();

    /**
     * Reads a request without acting on it. Called one request at a time.
     *
     * @param type the type of the request
     * @param request the whole request
     * @return what answers it
     * @throws IOException when the protocol has no such request; the browser
     *                     is then closed, as for any runtime exception
     */
    Query read(String type, Document request) throws IOException;

    /**
     * What a browser is told when a query fails for a reason that is not its
     * own. {@link IllegalArgumentException} and {@link IllegalStateException}
     * are, and their messages reach the browser instead.
     *
     * @return the message
     */
    String failureMessage();

    /** Releases what the session held. */
    @Override
    void close();

    /** A request that has been read. */
    @FunctionalInterface
    interface Query {

        /** Starts answering. */
        CompletionStage<Reply> run();
    }

    /**
     * The answer to a request.
     *
     * @param type type of the answer
     * @param field name of the value in the answer
     * @param value the value
     * @param delivered run once the answer has been sent
     */
    record Reply(String type, String field, Node value, Runnable delivered) {

        /** Requires every value. */
        public Reply {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(delivered, "delivered");
        }

        /**
         * An answer nobody needs to hear about once it is sent.
         *
         * @param type type of the answer
         * @param field name of the value in the answer
         * @param value the value
         * @return the reply
         */
        public static Reply of(String type, String field, Node value) {
            return new Reply(type, field, value, () -> {
            });
        }
    }
}
