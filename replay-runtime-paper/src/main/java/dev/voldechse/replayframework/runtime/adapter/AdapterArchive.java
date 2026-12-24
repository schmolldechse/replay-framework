package dev.voldechse.replayframework.runtime.adapter;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * The adapters in the plugin jar: one directory {@code adapters/<version>/}
 * per Minecraft version, with the same class names in each.
 *
 * @param jar the plugin jar
 */
record AdapterArchive(Path jar) {

    private static final String ROOT = "adapters/";

    AdapterArchive {
        Objects.requireNonNull(jar, "jar");
    }

    /** The archive the given class was loaded from. */
    static AdapterArchive of(Class<?> plugin) throws IOException {
        try {
            return new AdapterArchive(Path.of(plugin.getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (URISyntaxException malformed) {
            throw new IOException("the plugin jar has no usable location", malformed);
        }
    }

    /** The directory of one version's adapter in the jar. */
    static String directory(String version) {
        return ROOT + version + "/";
    }

    /** The Minecraft versions with an adapter, such as {@code 26.3}. */
    SortedSet<String> versions() throws IOException {
        SortedSet<String> versions = new TreeSet<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            file.stream()
                    .map(JarEntry::getName)
                    .filter(name -> name.startsWith(ROOT) && name.indexOf('/', ROOT.length()) > 0)
                    .forEach(name -> versions.add(name.substring(ROOT.length(), name.indexOf('/', ROOT.length()))));
        }
        return versions;
    }

    /** The class files of one version's adapter. */
    List<byte[]> classes(String version) throws IOException {
        String directory = directory(version);
        List<byte[]> classes = new ArrayList<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : file.stream().toList()) {
                if (entry.getName().startsWith(directory) && entry.getName().endsWith(".class")) {
                    classes.add(file.getInputStream(entry).readAllBytes());
                }
            }
        }
        return classes;
    }
}
