package dev.voldechse.replayframework.runtime.server;

import dev.voldechse.replayframework.hook.ServerHook;
import java.util.Optional;

/**
 * The Java agent the server was started with. It is the only source of sounds, level events and
 * changed state, so the framework does not run without it.
 */
public final class ServerAgent {

    private ServerAgent() {
    }

    /**
     * Describes the problem with the agent. It only knows its own list of methods and is content
     * once it has changed those, so an agent of another version would leave events out without a
     * word.
     *
     * @param version the version of this plugin
     * @param server the class loader of the server's classes
     * @return the message for the operator, empty when the server reports everything
     */
    public static Optional<String> problem(String version, ClassLoader server) {
        try {
            String agent = ServerHook.class.getPackage().getImplementationVersion();
            if (!version.equals(agent)) {
                return Optional.of("Replay Framework " + version + " needs the replay-server-hook.jar of the same"
                        + " release, but the server was started with "
                        + (agent == null ? "one without a version" : "that of " + agent));
            }
            ServerHook.requireHooked(server);
            return Optional.empty();
        } catch (NoClassDefFoundError absent) {
            return Optional.of("Replay Framework needs its Java agent. Start the server with"
                    + " -javaagent:replay-server-hook.jar before -jar");
        } catch (IllegalStateException unhooked) {
            return Optional.of("Replay Framework does not fit this server: " + unhooked.getMessage());
        }
    }
}
