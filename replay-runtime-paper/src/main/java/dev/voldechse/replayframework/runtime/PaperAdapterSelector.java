package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.adapter.PaperAdapterHandle;
import dev.voldechse.replayframework.adapter.PaperAdapterProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Selects exactly one adapter without loading another version's NMS implementation.
 *
 * <p>The protocol version is the primary compatibility key. If several
 * providers support the same protocol, an exact Minecraft version match wins;
 * otherwise the selection fails as ambiguous. Providers that do not declare a
 * protocol fall back to an exact Minecraft version match; if the server
 * protocol is unknown, the exact version is the only key. The selected adapter
 * still verifies its descriptor and registry fingerprint.</p>
 */
final class PaperAdapterSelector {

    private PaperAdapterSelector() {}

    static PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(checkpointTickBudget, "checkpointTickBudget");
        Objects.requireNonNull(playbackFailureHandler, "playbackFailureHandler");
        int protocolVersion = serverProtocolVersion();
        PaperAdapterProvider selected = select(Bukkit.getMinecraftVersion(), protocolVersion, ServiceLoader.load(
                PaperAdapterProvider.class, plugin.getClass().getClassLoader()));
        PaperAdapterHandle handle = Objects.requireNonNull(
                selected.open(plugin, checkpointTickBudget, playbackFailureHandler), "adapter provider returned null");
        try {
            Objects.requireNonNull(handle.adapter(), "adapter handle returned null adapter")
                    .verifyDescriptorAndRegistry();
            return handle;
        } catch (Throwable failure) {
            try {
                handle.close();
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    /**
     * Returns the server's protocol version. Paper exposes it only through the
     * deprecated {@link org.bukkit.UnsafeValues} API, which is the supported
     * runtime source for hotfix-safe adapter selection.
     */
    @SuppressWarnings("deprecation")
    private static int serverProtocolVersion() {
        return Bukkit.getUnsafe().getProtocolVersion();
    }

    /**
     * Pure selection; opening a provider remains confined to the server thread.
     *
     * @param minecraftVersion the exact Minecraft version reported by the server
     * @param protocolVersion the server protocol version, or
     *                        {@link PaperAdapterProvider#UNKNOWN_PROTOCOL}
     * @param providers the discovered providers
     * @return the single compatible provider
     * @throws IllegalStateException when no provider or more than one provider
     *                               matches at the most specific level
     */
    static PaperAdapterProvider select(
            String minecraftVersion, int protocolVersion, Iterable<PaperAdapterProvider> providers) {
        Objects.requireNonNull(minecraftVersion, "minecraftVersion");
        Objects.requireNonNull(providers, "providers");

        List<PaperAdapterProvider> all = new ArrayList<>();
        for (PaperAdapterProvider provider : providers) {
            all.add(Objects.requireNonNull(provider, "provider"));
        }

        if (protocolVersion < 0) {
            return selectExactVersion(minecraftVersion, all, "protocol unknown");
        }

        List<PaperAdapterProvider> protocolMatches = new ArrayList<>();
        for (PaperAdapterProvider provider : all) {
            if (provider.protocolVersion() == protocolVersion) {
                protocolMatches.add(provider);
            }
        }
        if (!protocolMatches.isEmpty()) {
            if (protocolMatches.size() == 1) {
                return protocolMatches.getFirst();
            }
            List<PaperAdapterProvider> exact = exactVersionMatches(minecraftVersion, protocolMatches);
            if (exact.size() == 1) {
                return exact.getFirst();
            }
            throw ambiguous("protocol " + protocolVersion, protocolMatches);
        }

        List<PaperAdapterProvider> legacy = new ArrayList<>();
        for (PaperAdapterProvider provider : all) {
            if (provider.protocolVersion() == PaperAdapterProvider.UNKNOWN_PROTOCOL
                    && minecraftVersion.equals(provider.minecraftVersion())) {
                legacy.add(provider);
            }
        }
        if (legacy.size() == 1) {
            return legacy.getFirst();
        }
        if (legacy.size() > 1) {
            throw ambiguous("Minecraft " + minecraftVersion, legacy);
        }
        throw new IllegalStateException("no Paper replay adapter supports Minecraft " + minecraftVersion
                + " (protocol " + protocolVersion + "); available adapters: " + describe(all));
    }

    private static PaperAdapterProvider selectExactVersion(
            String minecraftVersion, List<PaperAdapterProvider> providers, String context) {
        List<PaperAdapterProvider> exact = exactVersionMatches(minecraftVersion, providers);
        if (exact.size() == 1) {
            return exact.getFirst();
        }
        if (exact.size() > 1) {
            throw ambiguous("Minecraft " + minecraftVersion, exact);
        }
        throw new IllegalStateException("no Paper replay adapter supports Minecraft " + minecraftVersion
                + " (" + context + "); available adapters: " + describe(providers));
    }

    private static List<PaperAdapterProvider> exactVersionMatches(
            String minecraftVersion, List<PaperAdapterProvider> providers) {
        List<PaperAdapterProvider> exact = new ArrayList<>();
        for (PaperAdapterProvider provider : providers) {
            if (minecraftVersion.equals(provider.minecraftVersion())) {
                exact.add(provider);
            }
        }
        return exact;
    }

    private static IllegalStateException ambiguous(
            String supported, List<PaperAdapterProvider> providers) {
        return new IllegalStateException(
                "multiple Paper replay adapters support " + supported + ": " + describe(providers));
    }

    private static String describe(List<PaperAdapterProvider> providers) {
        if (providers.isEmpty()) {
            return "none";
        }
        StringBuilder result = new StringBuilder();
        for (PaperAdapterProvider provider : providers) {
            if (result.length() > 0) {
                result.append(", ");
            }
            int protocol = provider.protocolVersion();
            result.append(provider.minecraftVersion())
                    .append(" (protocol ")
                    .append(protocol >= 0 ? Integer.toString(protocol) : "unknown")
                    .append(')');
        }
        return result.toString();
    }
}
