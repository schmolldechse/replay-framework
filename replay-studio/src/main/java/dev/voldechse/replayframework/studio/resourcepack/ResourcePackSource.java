package dev.voldechse.replayframework.studio.resourcepack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Where clients download the pack, and the hash of the pack this plugin was built with.
 *
 * <p>The plugin writes glyphs by their numbers in this pack. In another pack the same numbers are
 * other pictures. The hash is therefore not configurable, and clients refuse every other pack.
 *
 * @param uri download address
 * @param sha1 lowercase SHA-1 of the ZIP
 */
public record ResourcePackSource(URI uri, String sha1) {

    /**
     * Takes the configured address, or the one of the release when none is configured.
     *
     * @param configured the address of the settings
     * @param builtIn what the build wrote into the plugin
     * @throws IllegalStateException when this build was never released and no address is configured
     */
    public static ResourcePackSource resolve(Optional<URI> configured, InputStream builtIn) {
        Objects.requireNonNull(builtIn, "resource-pack.properties is missing from the plugin");
        Properties properties = new Properties();
        try (builtIn) {
            properties.load(builtIn);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        URI address = configured.or(() -> Optional.ofNullable(properties.getProperty("url")).map(URI::create))
                .orElseThrow(() -> new IllegalStateException("This is not a release, so its resource pack is not"
                        + " published. Serve the ZIP of this build and set resourcePack.url in config.json"));
        return new ResourcePackSource(address, properties.getProperty("sha1"));
    }
}
