package dev.voldechse.replayframework.studio.resourcepack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Objects;
import java.util.Properties;

/**
 * Where clients download the pack, and the hash of the pack this plugin was built with.
 *
 * <p>The plugin writes glyphs by the numbers they have in its own pack; in another one the same
 * numbers are other pictures. So the hash is never configured: a client refuses every other pack.
 *
 * @param uri download address
 * @param sha1 lowercase SHA-1 of the ZIP
 */
public record ResourcePackSource(URI uri, String sha1) {

    /**
     * Takes the configured address, or the one of the release when none is configured.
     *
     * @param url {@code resource-pack.url}, may be null or blank
     * @param builtIn what the build wrote into the plugin
     * @throws IllegalStateException when this build was never released and no address is configured
     */
    public static ResourcePackSource resolve(String url, InputStream builtIn) {
        Objects.requireNonNull(builtIn, "resource-pack.properties is missing from the plugin");
        Properties properties = new Properties();
        try (builtIn) {
            properties.load(builtIn);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        String address = url == null || url.isBlank() ? properties.getProperty("url") : url.trim();
        if (address == null) {
            throw new IllegalStateException("This is not a release, so its resource pack is published nowhere."
                    + " Serve the ZIP of this build and set resource-pack.url in config.yml");
        }
        return new ResourcePackSource(URI.create(address), properties.getProperty("sha1"));
    }
}
