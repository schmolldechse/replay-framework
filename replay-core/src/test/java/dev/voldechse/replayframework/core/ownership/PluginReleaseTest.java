package dev.voldechse.replayframework.core.ownership;

import static org.junit.jupiter.api.Assertions.assertNull;

import dev.voldechse.replayframework.api.marker.MarkerKey;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import javax.tools.ToolProvider;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A disabled plugin's classes must not stay reachable from the framework. */
class PluginReleaseTest {

    private final MarkerRegistry markers = new MarkerRegistry();
    private final MetadataRegistry metadata = new MetadataRegistry(markers);
    private final ReplayEventDispatcher events = new ReplayEventDispatcher(Runnable::run, ignored -> {});

    @Test
    void releasesTheClassLoaderAndAcceptsTheReloadedPlugin(@TempDir Path directory) throws Exception {
        compile(directory);
        WeakReference<ClassLoader> first = load(directory);

        for (int attempt = 0; attempt < 50 && first.get() != null; attempt++) {
            System.gc();
            Thread.sleep(10);
        }

        assertNull(first.get(), "the class loader of the disabled plugin is still reachable");
        load(directory);
    }

    /** Loads the plugin's classes, registers everything it can and disables it. */
    @SuppressWarnings("unchecked")
    private WeakReference<ClassLoader> load(Path directory) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(
                new URL[] {directory.toUri().toURL()}, getClass().getClassLoader())) {
            Class<Object> data = (Class<Object>) loader.loadClass("PluginData");
            Plugin plugin = TestPlugin.enabled();
            metadata.register(plugin,
                    ReplayMetadataKey.of(Key.key("test:data"), data, QueryCapabilities.none()));
            markers.register(plugin, MarkerKey.of(Key.key("test:mark"), data));
            // The form of the markers is built from the plugin's codec.
            metadata.require(Key.key("replay:markers")).definition().codec().shape();
            events.subscribe(plugin, (Consumer<Object>) data
                    .getConstructor(String.class).newInstance("listener"));

            for (Owned owned : new Owned[] {metadata, markers, events}) {
                owned.retire(plugin);
                owned.purge();
            }
            return new WeakReference<>(loader);
        }
    }

    private static void compile(Path directory) throws IOException {
        Path source = directory.resolve("PluginData.java");
        Files.writeString(source, """
                public record PluginData(String name) implements java.util.function.Consumer<Object> {
                    public void accept(Object event) {
                    }
                }
                """);
        int result = ToolProvider.getSystemJavaCompiler()
                .run(null, null, null, "-d", directory.toString(), source.toString());
        if (result != 0) {
            throw new IllegalStateException("could not compile the plugin class");
        }
    }
}
