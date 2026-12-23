package dev.voldechse.replayframework.api.document.io;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.format.DocumentFormat;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads and writes documents as UTF-8 files and text, in JSON unless a
 * {@link DocumentFormat} is given.
 *
 * <pre>{@code
 * Settings settings = Documents.read(path, SETTINGS_CODEC);
 * Documents.write(path, settings, SETTINGS_CODEC);    // pretty, atomic
 * }</pre>
 *
 * <p>Writing is atomic: the text goes to a temporary file next to the target,
 * which then replaces it. A crash leaves the old file or the new one, never
 * half of it.</p>
 */
public final class Documents {

    private Documents() {
    }

    /**
     * {@return the document in a JSON file}
     *
     * @param path a JSON file whose root is an object
     * @throws IOException when the file cannot be read
     * @throws DocumentException when the content is malformed or not an object
     */
    public static Document read(Path path) throws IOException {
        return read(path, JsonFormat.standard());
    }

    /**
     * {@return the document in a file}
     *
     * @param path a file whose root is an object
     * @param format its format
     * @throws IOException when the file cannot be read
     * @throws DocumentException when the content is malformed or not an object
     */
    public static Document read(Path path, DocumentFormat format) throws IOException {
        return Codecs.DOCUMENT.decode(readNode(path, format));
    }

    /**
     * {@return the value in a JSON file}
     *
     * @param path a JSON file
     * @param codec the codec of its root
     * @param <T> the type
     * @throws IOException when the file cannot be read
     * @throws DocumentException when the content is malformed or does not fit
     */
    public static <T> T read(Path path, Codec<T> codec) throws IOException {
        return codec.decode(readNode(path, JsonFormat.standard()));
    }

    /**
     * {@return the document, or empty when the file does not exist}
     *
     * @param path a JSON file whose root is an object
     * @throws IOException when the file exists but cannot be read
     * @throws DocumentException when the content is malformed or not an object
     */
    public static Optional<Document> readIfExists(Path path) throws IOException {
        try {
            return Optional.of(read(path));
        } catch (NoSuchFileException absent) {
            return Optional.empty();
        }
    }

    /**
     * {@return the root value of a file}
     *
     * @param path a file
     * @param format its format
     * @throws IOException when the file cannot be read
     * @throws DocumentException when the content is malformed
     */
    public static Node readNode(Path path, DocumentFormat format) throws IOException {
        Objects.requireNonNull(format, "format");
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return format.read(reader);
        }
    }

    /**
     * {@return the document a JSON text holds}
     *
     * @param json JSON text whose root is an object
     * @throws DocumentException when the text is malformed or not an object
     */
    public static Document parse(String json) {
        return Codecs.DOCUMENT.decode(JsonFormat.standard().read(json));
    }

    /**
     * {@return the value a JSON text holds}
     *
     * @param json JSON text
     * @param codec the codec of its root
     * @param <T> the type
     * @throws DocumentException when the text is malformed or does not fit
     */
    public static <T> T parse(String json, Codec<T> codec) {
        return codec.decode(JsonFormat.standard().read(json));
    }

    /**
     * {@return the document a JSON text holds}
     *
     * @param reader JSON text; not closed
     * @throws IOException when reading fails
     * @throws DocumentException when the text is malformed or not an object
     */
    public static Document parse(Reader reader) throws IOException {
        return Codecs.DOCUMENT.decode(JsonFormat.standard().read(reader));
    }

    /**
     * {@return a value as compact JSON}
     *
     * @param node a value
     */
    public static String toJson(Node node) {
        return JsonFormat.standard().write(node, Style.COMPACT);
    }

    /**
     * {@return a value as JSON}
     *
     * @param node a value
     * @param style the layout
     */
    public static String toJson(Node node, Style style) {
        return JsonFormat.standard().write(node, style);
    }

    /**
     * {@return a value as compact JSON}
     *
     * @param value a value
     * @param codec its codec
     * @param <T> the type
     */
    public static <T> String toJson(T value, Codec<T> codec) {
        return toJson(codec.encode(value));
    }

    /**
     * {@return a value as UTF-8 JSON}
     *
     * @param node a value
     * @param style the layout
     */
    public static byte[] toBytes(Node node, Style style) {
        return toJson(node, style).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * {@return the root value of JSON in UTF-8}
     *
     * @param bytes UTF-8 JSON
     * @throws DocumentException when the text is malformed
     */
    public static Node fromBytes(byte[] bytes) {
        try {
            return JsonFormat.standard().read(new StringReader(new String(bytes, StandardCharsets.UTF_8)));
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
    }

    /**
     * Writes pretty JSON atomically and creates missing parent directories.
     *
     * @param path the file
     * @param node the value
     * @throws IOException when the file cannot be written
     */
    public static void write(Path path, Node node) throws IOException {
        write(path, node, JsonFormat.standard(), Style.PRETTY);
    }

    /**
     * Writes pretty JSON atomically and creates missing parent directories.
     *
     * @param path the file
     * @param value the value
     * @param codec its codec
     * @param <T> the type
     * @throws IOException when the file cannot be written
     */
    public static <T> void write(Path path, T value, Codec<T> codec) throws IOException {
        write(path, codec.encode(value));
    }

    /**
     * Writes atomically, ending with a line break, and creates missing parent
     * directories.
     *
     * @param path the file
     * @param node the value
     * @param format the format
     * @param style the layout
     * @throws IOException when the file cannot be written
     */
    public static void write(Path path, Node node, DocumentFormat format, Style style)
            throws IOException {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(style, "style");
        Path target = path.toAbsolutePath();
        Path directory = target.getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "." + target.getFileName(), ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                format.write(node, style, writer);
                writer.write('\n');
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
