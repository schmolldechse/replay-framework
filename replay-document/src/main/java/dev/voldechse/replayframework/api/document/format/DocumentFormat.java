package dev.voldechse.replayframework.api.document.format;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Node;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;

/**
 * A text format of documents. Each format lives in its own sub-package, such
 * as {@code format.json.JsonFormat}. Nodes and codecs do not depend on any of
 * them, so another format can be added without touching the rest.
 *
 * <p>Formats are immutable and thread-safe.</p>
 */
public interface DocumentFormat {

    /** {@return the format's name, such as {@code json}} */
    String name();

    /** {@return the usual file extension without dot, such as {@code json}} */
    String fileExtension();

    /** {@return the options used for reading} */
    ParseOptions options();

    /**
     * {@return a copy of this format with those options}
     *
     * @param options the options used for reading
     */
    DocumentFormat withOptions(ParseOptions options);

    /**
     * Reads one value. A leading byte order mark is skipped.
     *
     * @param reader the text, not closed
     * @return the value
     * @throws IOException when reading fails
     * @throws DocumentException when the text is malformed or exceeds a limit
     */
    Node read(Reader reader) throws IOException;

    /**
     * Writes a value.
     *
     * @param node the value
     * @param style the layout
     * @param writer the target, flushed, not closed
     * @throws IOException when writing fails
     */
    void write(Node node, Style style, Writer writer) throws IOException;

    /**
     * {@return the value a text holds}
     *
     * @param text the text
     * @throws DocumentException when the text is malformed or exceeds a limit
     */
    default Node read(String text) {
        try {
            return read(new StringReader(text));
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
    }

    /**
     * {@return the text}
     *
     * @param node the value
     * @param style the layout
     */
    default String write(Node node, Style style) {
        StringWriter text = new StringWriter();
        try {
            write(node, style, text);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return text.toString();
    }
}
