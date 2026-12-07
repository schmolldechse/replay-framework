package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.math.BigDecimal;

/**
 * Reads the fields of requests and writes the values of replies, the same
 * for every protocol. A field of the wrong kind fails with an
 * {@link IllegalArgumentException}, which closes the browser.
 */
public final class Requests {

    private Requests() {
    }

    /**
     * @param request a request or a part of it
     * @param key the key
     * @return the object under the key
     * @throws IllegalArgumentException when it is absent or not an object
     */
    public static Document object(Document request, String key) {
        if (request.node(key).orElse(null) instanceof Document object) {
            return object;
        }
        throw new IllegalArgumentException(key + " must be an object");
    }

    /**
     * @param request a request or a part of it
     * @param key the key
     * @return the array under the key
     * @throws IllegalArgumentException when it is absent or not an array
     */
    public static ArrayNode array(Document request, String key) {
        if (request.node(key).orElse(null) instanceof ArrayNode array) {
            return array;
        }
        throw new IllegalArgumentException(key + " must be an array");
    }

    /**
     * @param value a value of a request
     * @return it as a string
     * @throws IllegalArgumentException when it is not a string
     */
    public static String text(Node value) {
        if (value instanceof StringNode string) {
            return string.value();
        }
        throw new IllegalArgumentException("a string was expected");
    }

    /**
     * A whole number that must not be negative. A number written as a
     * string is read too, as browsers before the document kit could send it.
     *
     * @param request a request or a part of it
     * @param key the key
     * @return the number
     * @throws IllegalArgumentException when it is absent, not whole or negative
     */
    public static long whole(Document request, String key) {
        long value = number(request.node(key).orElseThrow(
                () -> new IllegalArgumentException(key + " is missing"))).longValueExact();
        if (value < 0) {
            throw new IllegalArgumentException(key + " must not be negative");
        }
        return value;
    }

    /**
     * @param value a value of a request
     * @return it as a number
     * @throws IllegalArgumentException when it is neither a number nor a string of one
     */
    public static BigDecimal number(Node value) {
        return switch (value) {
            case NumberNode number -> number.value();
            case StringNode string -> new BigDecimal(string.value());
            default -> throw new IllegalArgumentException("a number was expected");
        };
    }

    /**
     * @param value a string of a reply, or {@code null}
     * @return it as a node; {@code null} stays {@code null} in the reply
     */
    public static Node string(String value) {
        return value == null ? NullNode.INSTANCE : StringNode.of(value);
    }
}
