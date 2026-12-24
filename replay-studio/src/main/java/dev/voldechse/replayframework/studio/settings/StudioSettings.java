package dev.voldechse.replayframework.studio.settings;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The settings in {@code config.json} of Replay Studio. All of them have a default, so the file is
 * only needed to change one.
 *
 * @param packUrl where clients download the resource pack, empty for the address of the release
 * @param markersInOverlay whether the overlay of a playback shows the markers of the replay
 */
public record StudioSettings(Optional<URI> packUrl, boolean markersInOverlay) {

    /** The name of the file in the plugin directory. */
    public static final String FILE = "config.json";

    /** Minecraft clients load a pack over HTTPS. Plain HTTP is only useful on the own machine. */
    private static final Codec<Optional<URI>> PACK_URL = Codecs.STRING.xmap(
            text -> text.isEmpty() ? Optional.<URI>empty() : Optional.of(URI.create(text)),
            url -> url.map(URI::toString).orElse(""))
            .validate(url -> url.isEmpty() || usable(url.get()),
                    "must be an https address without credentials or fragment, http is accepted for localhost only");

    private static final Field<Optional<URI>> URL = PACK_URL.field("url").withDefault(Optional.empty());
    private static final Field<Boolean> MARKERS = Codecs.BOOLEAN.field("markersInOverlay").withDefault(true);

    static final Schema SCHEMA = Schema.builder().strict()
            .section("resourcePack", Schema.builder().strict().field(URL).build())
            .section("playback", Schema.builder().strict().field(MARKERS).build())
            .build();

    /**
     * Reads the settings.
     *
     * @param directory the plugin directory
     * @throws IllegalArgumentException naming every problem of the file
     */
    public static StudioSettings load(Path directory) {
        Document file;
        try {
            file = Documents.readIfExists(directory.resolve(FILE)).orElse(Document.empty());
        } catch (IOException | DocumentException unreadable) {
            throw new IllegalArgumentException(FILE + " cannot be read: " + unreadable.getMessage(), unreadable);
        }
        List<DocumentException> problems = SCHEMA.validate(file);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(problems.stream().map(DocumentException::getMessage)
                    .collect(Collectors.joining("\n- ", FILE + " has mistakes:\n- ", "")));
        }
        return new StudioSettings(
                section(file, "resourcePack").require(URL), section(file, "playback").require(MARKERS));
    }

    private static Document section(Document file, String name) {
        return file.contains(name) ? file.section(name) : Document.empty();
    }

    private static boolean usable(URI url) {
        String host = url.getHost();
        if (host == null || url.getUserInfo() != null || url.getFragment() != null) {
            return false;
        }
        return "https".equalsIgnoreCase(url.getScheme())
                || "http".equalsIgnoreCase(url.getScheme()) && Set.of("localhost", "127.0.0.1", "[::1]").contains(host);
    }
}
