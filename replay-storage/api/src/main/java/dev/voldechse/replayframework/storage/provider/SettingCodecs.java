package dev.voldechse.replayframework.storage.provider;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

/** Value forms shared by the sections of {@code config.json}, those of the stores and the others. */
public final class SettingCodecs {

    /** A duration longer than zero. */
    public static final Codec<Duration> POSITIVE_DURATION =
            Codecs.DURATION.validate(value -> !value.isZero() && !value.isNegative(), "must be positive");

    /** A text that may be left empty. */
    public static final Codec<Optional<String>> OPTIONAL_TEXT =
            Codecs.STRING.xmap(text -> text.isEmpty() ? Optional.empty() : Optional.of(text), value -> value.orElse(""));

    /** Where a secret is kept: {@code {"env": "NAME"}} or {@code {"file": "path"}}. */
    public static final Codec<Secret> SECRET = Codec.of("secret", SettingCodecs::place, SettingCodecs::secret);

    /** Where a secret is kept, or {@code {}} for none. */
    public static final Codec<Optional<Secret>> OPTIONAL_SECRET = Codec.of("secret",
            value -> value.map(SettingCodecs::place).orElse(Document.empty()),
            node -> Document.empty().equals(node) ? Optional.empty() : Optional.of(secret(node)));

    /** An address that may be left empty. */
    public static final Codec<Optional<URI>> OPTIONAL_URI = Codecs.STRING.xmap(
            text -> text.isEmpty() ? Optional.<URI>empty() : Optional.of(uri(text)),
            value -> value.map(URI::toString).orElse(""));

    /** A path below the plugin data directory, still unresolved. */
    public static final Codec<Path> RELATIVE_PATH = Codecs.STRING.xmap(SettingCodecs::relative, Path::toString);

    /** A path below the plugin data directory that may be left empty. */
    public static final Codec<Optional<Path>> OPTIONAL_RELATIVE_PATH = Codecs.STRING.xmap(
            text -> text.isEmpty() ? Optional.<Path>empty() : Optional.of(relative(text)),
            value -> value.map(Path::toString).orElse(""));

    private SettingCodecs() {
    }

    private static Document place(Secret secret) {
        return switch (secret) {
            case Secret.Environment variable -> Document.builder().put("env", variable.name()).build();
            case Secret.InFile file -> Document.builder().put("file", file.portablePath()).build();
        };
    }

    private static Secret secret(Node node) {
        if (node instanceof Document place && place.entries().size() == 1) {
            if (place.contains("env")) {
                return place.require("env", Codecs.STRING.<Secret>xmap(Secret.Environment::new, Secret::toString));
            }
            if (place.contains("file")) {
                return new Secret.InFile(place.require("file", RELATIVE_PATH));
            }
        }
        // A secret written here by mistake is not repeated in the message.
        throw DocumentException.invalid(
                "must name where the secret is kept, {\"env\": \"NAME\"} or {\"file\": \"secrets/name\"}");
    }

    private static URI uri(String text) {
        try {
            return URI.create(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("must be a valid URI", invalid);
        }
    }

    private static Path relative(String text) {
        if (text.isBlank()) {
            throw new IllegalArgumentException("must not be blank");
        }
        Path path = Path.of(text);
        if (path.isAbsolute() || path.getRoot() != null) {
            throw new IllegalArgumentException("must be relative to the plugin data directory");
        }
        Path normalized = path.normalize();
        if (normalized.getNameCount() > 0 && normalized.getName(0).toString().equals("..")) {
            throw new IllegalArgumentException("must remain below the plugin data directory");
        }
        return path;
    }
}
