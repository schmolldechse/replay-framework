package dev.voldechse.replayframework.storage.provider;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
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

    /** The name of an environment variable, which may be left empty. */
    public static final Codec<Optional<String>> ENVIRONMENT_NAME = OPTIONAL_TEXT.validate(
            name -> name.isEmpty() || name.get().matches("[A-Za-z_][A-Za-z0-9_]*"),
            "must be a valid environment name");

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
