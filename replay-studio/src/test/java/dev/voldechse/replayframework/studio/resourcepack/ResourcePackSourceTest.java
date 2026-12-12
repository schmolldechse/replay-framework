package dev.voldechse.replayframework.studio.resourcepack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.URI;
import org.junit.jupiter.api.Test;

class ResourcePackSourceTest {

    @Test
    void theBuildNamesThePublishedPack() {
        ResourcePackSource source = ResourcePackSource.resolve(null, " ", builtIn());

        assertTrue(source.published());
        assertEquals("https", source.uri().getScheme());
        assertTrue(source.uri().getPath().endsWith(".zip"));
        assertTrue(source.sha1().matches("[0-9a-f]{40}"));
    }

    @Test
    void aConfiguredPackReplacesIt() {
        ResourcePackSource source = ResourcePackSource.resolve(
                "https://example.invalid/pack.zip", "AB".repeat(20), builtIn());

        assertEquals(URI.create("https://example.invalid/pack.zip"), source.uri());
        assertEquals("ab".repeat(20), source.sha1());
    }

    @Test
    void anAddressWithoutItsHashIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> ResourcePackSource.resolve("https://example.invalid/pack.zip", null, builtIn()));
    }

    private static InputStream builtIn() {
        return ResourcePackSourceTest.class.getResourceAsStream("/resource-pack.properties");
    }
}
