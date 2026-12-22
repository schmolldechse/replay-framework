package dev.voldechse.replayframework.studio.framework;

import dev.voldechse.replayframework.api.ReplayFramework;
import java.util.Objects;
import java.util.function.Consumer;
import org.bukkit.Server;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.plugin.Plugin;

/**
 * Tells Studio when the framework is ready and when it goes.
 *
 * <p>The framework publishes its service some time after it was enabled, or
 * disables itself when it cannot run on this server. Its classes are gone once
 * it is disabled, so Studio cannot ask for the service again and again: it has
 * to be told, and close what uses the framework while the classes are there.</p>
 */
public final class FrameworkWatch implements Listener {

    /** The plugin's name in its {@code paper-plugin.yml}. */
    private static final String FRAMEWORK = "ReplayFramework";

    private final Plugin studio;
    private final Consumer<ReplayFramework> ready;
    private final Runnable gone;
    private boolean published;

    /**
     * @param studio the plugin that watches
     * @param ready receives the framework once, when its service is there
     * @param gone runs when the framework is disabled, while its classes are still there
     */
    public FrameworkWatch(Plugin studio, Consumer<ReplayFramework> ready, Runnable gone) {
        this.studio = Objects.requireNonNull(studio, "studio");
        this.ready = Objects.requireNonNull(ready, "ready");
        this.gone = Objects.requireNonNull(gone, "gone");
    }

    /** Begins to watch; reports at once what already happened. Called on the server thread. */
    public void start() {
        Server server = studio.getServer();
        if (!server.getPluginManager().isPluginEnabled(FRAMEWORK)) {
            gone.run();
            return;
        }
        server.getPluginManager().registerEvents(this, studio);
        ReplayFramework framework = server.getServicesManager().load(ReplayFramework.class);
        if (framework != null) {
            publish(framework);
        }
    }

    @EventHandler
    public void onServiceRegister(ServiceRegisterEvent event) {
        if (event.getProvider().getProvider() instanceof ReplayFramework framework) {
            publish(framework);
        }
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (event.getPlugin().getName().equals(FRAMEWORK)) {
            gone.run();
        }
    }

    private void publish(ReplayFramework framework) {
        if (!published) {
            published = true;
            ready.accept(framework);
        }
    }
}
