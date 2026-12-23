package dev.voldechse.replayframework.runtime.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The class path of these tests has no agent; the build names its jar in {@code replay.agent}. */
class ServerAgentTest {

    private static final String VERSION = System.getProperty("replay.version");

    @Test
    void asksForTheAgentWhenThereIsNone() {
        String problem = ServerAgent.problem(VERSION, getClass().getClassLoader()).orElseThrow();

        assertTrue(problem.contains("-javaagent:replay-server-hook.jar"), problem);
    }

    @Test
    void refusesTheAgentOfAnotherRelease() throws Exception {
        assertEquals("Replay Framework 0.0.1 needs the replay-server-hook.jar of the same release,"
                + " but the server was started with that of " + VERSION, problemWithTheAgent("0.0.1"));
    }

    @Test
    void looksAtTheServerWithItsOwnAgent() throws Exception {
        String problem = problemWithTheAgent(VERSION);

        assertTrue(problem.startsWith("Replay Framework does not fit this server: the agent did not hook"), problem);
    }

    /** Asks with the jar of the agent on the class path, but without a server it could have changed. */
    private static String problemWithTheAgent(String version) throws Exception {
        URL plugin = ServerAgent.class.getProtectionDomain().getCodeSource().getLocation();
        URL agent = Path.of(System.getProperty("replay.agent")).toUri().toURL();
        try (URLClassLoader loader = new URLClassLoader(
                new URL[] {plugin, agent}, ClassLoader.getPlatformClassLoader())) {
            Optional<?> problem = (Optional<?>) loader.loadClass(ServerAgent.class.getName())
                    .getMethod("problem", String.class, ClassLoader.class)
                    .invoke(null, version, loader);
            return (String) problem.orElseThrow();
        }
    }
}
