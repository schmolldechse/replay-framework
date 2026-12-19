package dev.voldechse.replayframework.studio.resourcepack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;

/**
 * Where clients download the pack and the hash it must have.
 *
 * @param uri download address
 * @param sha1 lowercase SHA-1 of the ZIP
 * @param published whether this is the release of this version rather than the configuration
 */
public record ResourcePackSource(URI uri, String sha1, boolean published) {

    /**
     * Takes the configured pack, or the one the build wrote into the plugin when neither
     * {@code resource-pack.url} nor {@code resource-pack.sha1} is set.
     */
    public static ResourcePackSource resolve(String url, String sha1, InputStream builtIn) {
        boolean hasUrl = url != null && !url.isBlank();
        boolean hasSha1 = sha1 != null && !sha1.isBlank();
        if (hasUrl != hasSha1) {
            throw new IllegalArgumentException(
                    "Set both resource-pack.url and resource-pack.sha1, or neither");
        }
        if (hasUrl) {
            return of(url, sha1, false);
        }
        Objects.requireNonNull(builtIn, "resource-pack.properties is missing from the plugin");
        Properties properties = new Properties();
        try (builtIn) {
            properties.load(builtIn);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return of(properties.getProperty("url"), properties.getProperty("sha1"), true);
    }

    private static ResourcePackSource of(String url, String sha1, boolean published) {
        return new ResourcePackSource(URI.create(url.trim()), sha1.trim().toLowerCase(Locale.ROOT), published);
    }
}
