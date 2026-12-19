package dev.voldechse.replayframework.adapter;

import java.time.Duration;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;

/** NMS-free discovery and creation boundary for one Paper Minecraft version. */
public interface PaperAdapterProvider {

    /** Protocol version of a provider that does not declare one. */
    int UNKNOWN_PROTOCOL = -1;

    /**
     * Exact Minecraft version supported by this provider, such as {@code 26.2}.
     *
     * <p>This is the tie-breaker among providers that declare the same
     * {@link #protocolVersion() protocol version}.</p>
     */
    String minecraftVersion();

    /**
     * Minecraft protocol version understood by this provider, or
     * {@link #UNKNOWN_PROTOCOL} when the provider does not declare one.
     *
     * <p>The runtime uses this value to select the adapter for a Minecraft
     * version that has no exact provider, such as a Paper hotfix. The opened
     * adapter still verifies its descriptor and registry fingerprint.</p>
     */
    default int protocolVersion() {
        return UNKNOWN_PROTOCOL;
    }

    /**
     * Opens the adapter on the server thread and transfers all owned resources to the handle.
     *
     * @param checkpointTickBudget the time per server tick that checkpoints may take from the server thread
     */
    PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler);
}
