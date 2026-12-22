package dev.voldechse.replayframework.runtime.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdapterClassLoaderTest {

    /** A class every adapter in the jar has under this name. */
    public static final class Sample implements Supplier<String> {
        @Override
        public String get() {
            return getClass().getClassLoader().getName();
        }
    }

    private static final String SAMPLE = Sample.class.getName();

    @TempDir
    Path directory;
    private Path jar;

    @BeforeEach
    void packTwoAdapters() throws IOException {
        jar = directory.resolve("plugin.jar");
        try (OutputStream file = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(file)) {
            for (String version : List.of("26.2", "26.3")) {
                entry(zip, "adapters/" + version + "/" + SAMPLE.replace('.', '/') + ".class", bytes());
                entry(zip, "adapters/" + version + "/META-INF/services/java.util.function.Supplier", SAMPLE.getBytes());
            }
            entry(zip, "plugin.txt", new byte[0]);
        }
    }

    @Test
    void theArchiveNamesItsAdaptersAndTheirClasses() throws IOException {
        AdapterArchive archive = new AdapterArchive(jar);

        assertEquals(new TreeSet<>(List.of("26.2", "26.3")), archive.versions());
        assertEquals(1, archive.classes("26.3").size());
        assertEquals(List.of(), archive.classes("26.4"));
    }

    @Test
    void adaptersWithTheSameClassNamesDoNotMeet() throws Exception {
        // Without the test's own classes, as the plugin's loader does not see them either.
        try (URLClassLoader plugin = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            Class<?> older = new AdapterClassLoader(plugin, "26.2").loadClass(SAMPLE);
            Class<?> newer = new AdapterClassLoader(plugin, "26.3").loadClass(SAMPLE);

            assertNotSame(older, newer);
            assertEquals("replay-adapter-26.2", older.getClassLoader().getName());
            assertEquals("replay-adapter-26.3", newer.getClassLoader().getName());
            assertThrows(ClassNotFoundException.class, () -> plugin.loadClass(SAMPLE));
            assertThrows(ClassNotFoundException.class,
                    () -> new AdapterClassLoader(plugin, "26.4").loadClass(SAMPLE));
        }
    }

    @Test
    void findsTheServicesOfItsAdapterOnly() throws Exception {
        try (URLClassLoader plugin = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            AdapterClassLoader loader = new AdapterClassLoader(plugin, "26.3");
            Supplier<?> found = ServiceLoader.load(Supplier.class, loader).findFirst().orElseThrow();

            assertSame(loader, found.getClass().getClassLoader());
            assertEquals("replay-adapter-26.3", found.get());
        }
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static byte[] bytes() throws IOException {
        try (InputStream file = Objects.requireNonNull(
                Sample.class.getResourceAsStream('/' + SAMPLE.replace('.', '/') + ".class"))) {
            return file.readAllBytes();
        }
    }
}
