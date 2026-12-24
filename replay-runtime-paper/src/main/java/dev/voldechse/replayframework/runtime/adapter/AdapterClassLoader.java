package dev.voldechse.replayframework.runtime.adapter;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Enumeration;

/**
 * Loads one version's adapter from its directory in the plugin jar.
 *
 * <p>The adapters of all versions have the same class names, so the plugin's class loader must not
 * find them. They are in a directory that no class name matches. The jar belongs to the plugin's
 * class loader, so this loader has nothing to close.</p>
 */
final class AdapterClassLoader extends ClassLoader {

    static {
        registerAsParallelCapable();
    }

    private final String directory;

    /**
     * @param plugin the plugin's class loader, which sees the server and the shared modules
     * @param version the Minecraft version of the adapter, such as {@code 26.3}
     */
    AdapterClassLoader(ClassLoader plugin, String version) {
        super("replay-adapter-" + version, plugin);
        this.directory = AdapterArchive.directory(version);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        try (InputStream file = getParent().getResourceAsStream(directory + name.replace('.', '/') + ".class")) {
            if (file == null) {
                throw new ClassNotFoundException(name);
            }
            byte[] bytes = file.readAllBytes();
            return defineClass(name, bytes, 0, bytes.length);
        } catch (IOException failure) {
            throw new ClassNotFoundException(name, failure);
        }
    }

    @Override
    protected URL findResource(String name) {
        return getParent().getResource(directory + name);
    }

    @Override
    protected Enumeration<URL> findResources(String name) throws IOException {
        return getParent().getResources(directory + name);
    }
}
