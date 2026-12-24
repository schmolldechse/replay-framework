package dev.voldechse.replayframework.adapter.provider;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * NMS-free creation boundary of one adapter.
 *
 * <p>An adapter belongs to a Minecraft version and its hotfixes, such as
 * 26.3 and every 26.3.x. The runtime loads the one of the running server.
 * Whether it fits a hotfix is checked against the server itself.</p>
 */
public interface PaperAdapterProvider {

    /** The releases this adapter was tested with. A hotfix may run without being one of them. */
    List<TestedRelease> testedReleases();

    /**
     * Opens the adapter on the server thread and transfers all owned resources to the handle.
     *
     * @param checkpointTickBudget the time per server tick that checkpoints may take from the server thread
     * @throws IncompatibleAdapterException when the server's packets are not the ones the adapter defines
     */
    PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler);
}
