package dev.voldechse.replayframework.api.document;

import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A document that cannot be read as expected. It always says where: the
 * message starts with the path of the offending value, for example
 * {@code storage.s3.port: expected integer, got string}.
 *
 * <p>Codecs throw it with the path relative to the node they decode;
 * containers add their key or index on the way up with {@link #within(String)}
 * and {@link #within(int)}.</p>
 */
public final class DocumentException extends RuntimeException {

    /** What went wrong. */
    public enum Kind {
        /** a required value is absent */
        MISSING,
        /** a value has another kind than expected, such as a string for a number */
        WRONG_TYPE,
        /** a value has the right kind but is not allowed, such as a negative port */
        INVALID,
        /** a key that the schema does not know */
        UNKNOWN_FIELD,
        /** the text is not valid in its format */
        SYNTAX,
        /** the input exceeds a configured limit */
        LIMIT
    }

    /** What went wrong. */
    private final Kind kind;
    /** The keys and indexes that lead to the failing value. */
    private final List<Object> path;
    /** The message without the place. */
    private final String detail;

    private DocumentException(Kind kind, List<Object> path, String detail, Throwable cause) {
        super(null, cause);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.path = List.copyOf(path);
        this.detail = Objects.requireNonNull(detail, "detail");
    }

    /**
     * {@return a {@link Kind#MISSING} exception at the current node}
     *
     * @param detail what is missing
     */
    public static DocumentException missing(String detail) {
        return new DocumentException(Kind.MISSING, List.of(), detail, null);
    }

    /**
     * {@return a {@link Kind#WRONG_TYPE} exception at the current node}
     *
     * @param expected what the codec expected, such as {@code integer}
     * @param actual the node found
     */
    public static DocumentException wrongType(String expected, Node actual) {
        return new DocumentException(Kind.WRONG_TYPE, List.of(),
                "expected " + expected + ", got " + actual.kind().label(), null);
    }

    /**
     * {@return a {@link Kind#INVALID} exception at the current node}
     *
     * @param detail why the value is not allowed
     */
    public static DocumentException invalid(String detail) {
        return invalid(detail, null);
    }

    /**
     * {@return a {@link Kind#INVALID} exception at the current node}
     *
     * @param detail why the value is not allowed
     * @param cause the underlying failure, or {@code null}
     */
    public static DocumentException invalid(String detail, Throwable cause) {
        return new DocumentException(Kind.INVALID, List.of(), detail, cause);
    }

    /**
     * {@return a {@link Kind#UNKNOWN_FIELD} exception at that key}
     *
     * @param key the unknown key
     */
    public static DocumentException unknownField(String key) {
        return new DocumentException(Kind.UNKNOWN_FIELD, List.of(key), "unknown field", null);
    }

    /**
     * {@return a {@link Kind#SYNTAX} exception}
     *
     * @param detail what is wrong with the text, ideally with line and column
     * @param cause the parser's failure, or {@code null}
     */
    public static DocumentException syntax(String detail, Throwable cause) {
        return new DocumentException(Kind.SYNTAX, List.of(), detail, cause);
    }

    /**
     * {@return a {@link Kind#LIMIT} exception}
     *
     * @param detail which limit was exceeded
     */
    public static DocumentException limit(String detail) {
        return new DocumentException(Kind.LIMIT, List.of(), detail, null);
    }

    /**
     * Places this failure inside an object.
     *
     * @param key the key the failing value is stored under
     * @return the same failure one level deeper
     */
    public DocumentException within(String key) {
        return prefixed(Objects.requireNonNull(key, "key"));
    }

    /**
     * Places this failure inside an array.
     *
     * @param index the index of the failing value
     * @return the same failure one level deeper
     */
    public DocumentException within(int index) {
        return prefixed(index);
    }

    private DocumentException prefixed(Object segment) {
        List<Object> prefixed = new ArrayList<>(path.size() + 1);
        prefixed.add(segment);
        prefixed.addAll(path);
        DocumentException moved = new DocumentException(kind, prefixed, detail, getCause());
        moved.setStackTrace(getStackTrace());
        for (Throwable suppressed : getSuppressed()) {
            moved.addSuppressed(suppressed);
        }
        return moved;
    }

    /** {@return what went wrong} */
    public Kind kind() {
        return kind;
    }

    /** {@return the keys (strings) and indexes (integers) from the root to the value} */
    public List<Object> path() {
        return path;
    }

    /** {@return the path as text, such as {@code worlds[2].name}; empty for the root} */
    public String pathString() {
        StringBuilder text = new StringBuilder();
        for (Object segment : path) {
            if (segment instanceof Integer index) {
                text.append('[').append(index).append(']');
            } else {
                if (!text.isEmpty()) {
                    text.append('.');
                }
                text.append(segment);
            }
        }
        return text.toString();
    }

    /** {@return the failure without its path} */
    public String detail() {
        return detail;
    }

    @Override
    public String getMessage() {
        String where = pathString();
        return where.isEmpty() ? detail : where + ": " + detail;
    }
}
