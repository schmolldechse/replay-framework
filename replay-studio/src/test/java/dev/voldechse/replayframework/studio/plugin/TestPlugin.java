package dev.voldechse.replayframework.studio.plugin;

import java.io.File;
import java.nio.file.Path;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPluginLoader;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/**
 * A plugin of any name that a test server knows and can enable and disable.
 * MockBukkit's own mock plugins are generated classes, which Java 26 does not load.
 */
@SuppressWarnings("deprecation")
public final class TestPlugin extends PluginMock {

    private TestPlugin(ServerMock server, String name, Path folder) {
        super(new JavaPluginLoader(server),
                new PluginDescriptionFile(name, "1.0", TestPlugin.class.getName()),
                folder.resolve(name).toFile(),
                new File(name + ".jar"));
    }

    /** Loads and enables a plugin. */
    public static TestPlugin enabled(ServerMock server, String name, Path folder) {
        TestPlugin plugin = new TestPlugin(server, name, folder);
        server.getPluginManager().registerLoadedPlugin(plugin);
        server.getPluginManager().enablePlugin(plugin);
        return plugin;
    }
}
