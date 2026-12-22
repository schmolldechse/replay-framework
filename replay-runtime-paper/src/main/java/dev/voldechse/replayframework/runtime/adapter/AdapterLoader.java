package dev.voldechse.replayframework.runtime.adapter;

import dev.voldechse.replayframework.adapter.provider.PaperAdapterHandle;
import dev.voldechse.replayframework.adapter.provider.PaperAdapterProvider;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Opens the adapter for the running server.
 *
 * <p>An adapter belongs to a Minecraft version and all its hotfixes: 26.3
 * serves 26.3 and every 26.3.x. Neither the exact version nor the protocol
 * version decides whether it fits, for a hotfix can change either. The server
 * itself is asked: it must have every class and member the adapter uses
 * ({@link LinkageCheck}) and exactly the packets the adapter defines, which
 * the adapter compares when it opens.</p>
 */
public final class AdapterLoader {

    /** Release and hotfix, such as {@code 26.3} and {@code 26.3.1}; previews have no adapter. */
    private static final Pattern RELEASE = Pattern.compile("(\\d+\\.\\d+)(?:\\.\\d+)?");

    /** The plugin's own packages, which the adapter's directory and the plugin jar bring along. */
    private static final Set<String> OWN = Set.of("dev/voldechse/replayframework/");

    /** How many missing members a message names. */
    private static final int NAMED = 8;

    private AdapterLoader() {
    }

    /**
     * Finds, checks and opens the adapter; called on the server thread.
     *
     * @throws IllegalStateException when there is no adapter for the version, or the server lacks what it uses
     */
    public static PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler)
            throws IOException {
        Objects.requireNonNull(plugin, "plugin");
        ClassLoader pluginLoader = plugin.getClass().getClassLoader();
        AdapterArchive archive = AdapterArchive.of(plugin.getClass());
        String running = Bukkit.getMinecraftVersion();
        String version = adapterVersion(running, archive.versions());
        requireFits(version, running, LinkageCheck.missing(archive.classes(version), pluginLoader, OWN));

        PaperAdapterProvider provider = ServiceLoader
                .load(PaperAdapterProvider.class, new AdapterClassLoader(pluginLoader, version))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("the adapter for Minecraft " + version + " is incomplete"));
        PaperAdapterHandle handle = Objects.requireNonNull(
                provider.open(plugin, checkpointTickBudget, playbackFailureHandler), "adapter provider returned null");
        try {
            Objects.requireNonNull(handle.adapter(), "adapter handle returned null adapter")
                    .verifyDescriptorAndRegistry();
        } catch (Throwable failure) {
            try {
                handle.close();
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        if (!tested(running, provider.testedReleases())) {
            plugin.getLogger().warning("Minecraft " + running + " is a hotfix this build was not tested with."
                    + " It has all packets and methods the adapter for " + version + " uses.");
        }
        return handle;
    }

    /**
     * The version whose adapter serves a server.
     *
     * @param running the server's Minecraft version
     * @param available the versions with an adapter
     */
    static String adapterVersion(String running, SortedSet<String> available) {
        Matcher release = RELEASE.matcher(running);
        if (!release.matches() || !available.contains(release.group(1))) {
            throw new IllegalStateException("there is no replay adapter for Minecraft " + running
                    + "; supported are " + String.join(", ", available) + " and their hotfixes");
        }
        return release.group(1);
    }

    static void requireFits(String version, String running, SortedSet<String> missing) {
        if (missing.isEmpty()) {
            return;
        }
        String named = String.join(", ", missing.stream().limit(NAMED).toList());
        throw new IllegalStateException("the adapter for Minecraft " + version + " does not fit Minecraft " + running
                + ", which lacks " + named
                + (missing.size() > NAMED ? " and " + (missing.size() - NAMED) + " more" : ""));
    }

    static boolean tested(String running, List<TestedRelease> releases) {
        return releases.stream().anyMatch(release -> release.minecraftVersion().equals(running));
    }
}
