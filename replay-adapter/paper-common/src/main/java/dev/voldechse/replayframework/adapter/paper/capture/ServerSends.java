package dev.voldechse.replayframework.adapter.paper.capture;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * What the server sends around a position, taken where it sends it. The
 * server hands these packets to listed players only and offers no hook, so an
 * agent adds one to the running server. The agent's class is on the bootstrap
 * class path and is reached by reflection.
 */
final class ServerSends {

    private static final String HOOK = "dev.voldechse.replayframework.hook.ServerHook";
    private static final String ATTACHER = "dev.voldechse.replayframework.hook.Attacher";
    private static final String AGENT = "/replay-server-hook.jar";
    private static final int HOOKED_METHODS = 2;

    private final Class<?> hook;

    private ServerSends(Class<?> hook) {
        this.hook = hook;
    }

    /**
     * Loads the agent unless an earlier call already did.
     *
     * @throws IOException when the agent cannot be loaded or did not change the server
     */
    static ServerSends open() throws IOException {
        Class<?> hook = bootstrapHook();
        if (hook == null) {
            attach();
            hook = bootstrapHook();
        }
        if (hook == null) {
            throw new IOException("the agent did not load");
        }
        try {
            int hooked = hook.getField("hooked").getInt(null);
            if (hooked != HOOKED_METHODS) {
                throw new IOException("the agent changed " + hooked + " of " + HOOKED_METHODS + " server methods");
            }
        } catch (ReflectiveOperationException failure) {
            throw new IOException("the agent is of another version", failure);
        }
        return new ServerSends(hook);
    }

    /** Passes every broadcast and block-breaking progress to the listeners, on the sending thread. */
    void listen(BiConsumer<Object, Object> broadcasts, BiConsumer<Object, Object[]> destructions) {
        set("broadcasts", Objects.requireNonNull(broadcasts, "broadcasts"));
        set("destructions", Objects.requireNonNull(destructions, "destructions"));
    }

    void silence() {
        set("broadcasts", null);
        set("destructions", null);
    }

    private void set(String field, Object listener) {
        try {
            hook.getField(field).set(null, listener);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("the agent is of another version", failure);
        }
    }

    private static Class<?> bootstrapHook() {
        try {
            return Class.forName(HOOK, true, null);
        } catch (ClassNotFoundException absent) {
            return null;
        }
    }

    private static void attach() throws IOException {
        Path jar = Files.createTempFile("replay-server-hook", ".jar");
        jar.toFile().deleteOnExit();
        try (InputStream agent = ServerSends.class.getResourceAsStream(AGENT)) {
            if (agent == null) {
                throw new IOException("the plugin does not contain " + AGENT);
            }
            Files.copy(agent, jar, StandardCopyOption.REPLACE_EXISTING);
        }
        Process attacher = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", jar.toString(), ATTACHER,
                Long.toString(ProcessHandle.current().pid()), jar.toString())
                .redirectErrorStream(true)
                .start();
        try {
            if (!attacher.waitFor(30, TimeUnit.SECONDS)) {
                attacher.destroyForcibly();
                throw new IOException("the attach process did not finish");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while attaching", interrupted);
        }
        if (attacher.exitValue() != 0) {
            throw new IOException("the attach process failed: " + new String(
                    attacher.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
