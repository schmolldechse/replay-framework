package dev.voldechse.replayframework.studio.resourcepack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ResourcePackSourceTest {

    private static final String SHA1 = "ab".repeat(20);
    private static final String RELEASE = "sha1=" + SHA1 + "\nurl=https://example.invalid/release.zip\n";
    private static final String SNAPSHOT = "sha1=" + SHA1 + "\n";

    @Test
    void aReleaseKnowsWhereItsPackIs() {
        assertEquals(new ResourcePackSource(URI.create("https://example.invalid/release.zip"), SHA1),
                ResourcePackSource.resolve(Optional.empty(), properties(RELEASE)));
    }

    @Test
    void aConfiguredAddressDoesNotChangeWhichPackItIs() {
        assertEquals(new ResourcePackSource(URI.create("https://example.invalid/own.zip"), SHA1),
                ResourcePackSource.resolve(Optional.of(URI.create("https://example.invalid/own.zip")), properties(RELEASE)));
    }

    @Test
    void aBuildThatWasNotReleasedNeedsAnAddress() {
        assertThrows(IllegalStateException.class, () -> ResourcePackSource.resolve(Optional.empty(), properties(SNAPSHOT)));
        assertEquals(SHA1, ResourcePackSource.resolve(Optional.of(URI.create("http://localhost/own.zip")), properties(SNAPSHOT)).sha1());
    }

    @Test
    void theBuildWritesTheHashOfItsPack() {
        InputStream built = ResourcePackSourceTest.class.getResourceAsStream("/resource-pack.properties");

        assertTrue(ResourcePackSource.resolve(Optional.of(URI.create("http://localhost/own.zip")), built).sha1().matches("[0-9a-f]{40}"));
    }

    private static InputStream properties(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
