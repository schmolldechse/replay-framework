package dev.voldechse.replayframework.hook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HookTransformerTest {

    private static final String BROADCAST = "(Ljava/lang/Object;DDDDLjava/lang/Object;Ljava/lang/Object;)V";
    private static final String PROGRESS = "(ILjava/lang/Object;I)V";

    /** Stands in for the server's classes, with the same parameter layout. */
    public static class Server {
        public final List<String> sent = new ArrayList<>();

        public void broadcast(Object except, double x, double y, double z, double range, Object dimension,
                Object packet) {
            if (packet != null) {
                sent.add("sent " + packet);
            }
        }

        public void destroyBlockProgress(int id, Object position, int progress) {
            sent.add("progress " + progress);
        }
    }

    @AfterEach
    void removeListeners() {
        ServerHook.broadcasts = null;
        ServerHook.destructions = null;
    }

    @Test
    void callsTheListenerAndKeepsTheMethod() throws Exception {
        Object server = load(HookTransformer.broadcast(name(), BROADCAST));
        List<String> heard = new ArrayList<>();
        ServerHook.broadcasts = (dimension, packet) -> heard.add(dimension + " " + packet);

        invokeBroadcast(server);

        assertEquals(List.of("overworld sound"), heard);
        assertEquals(List.of("sent sound"), server.getClass().getField("sent").get(server));
    }

    @Test
    void passesTheLevelAndTheArgumentsOfAProgress() throws Exception {
        Object server = load(HookTransformer.destroyBlockProgress(name(), PROGRESS));
        List<Object> heard = new ArrayList<>();
        ServerHook.destructions = (level, arguments) -> {
            heard.add(level);
            heard.addAll(List.of(arguments));
        };

        server.getClass().getMethod("destroyBlockProgress", int.class, Object.class, int.class)
                .invoke(server, 7, "here", 3);

        assertEquals(List.of(server, 7, "here", 3), heard);
    }

    @Test
    void aFailingListenerDoesNotStopTheSend() throws Exception {
        Object server = load(HookTransformer.broadcast(name(), BROADCAST));
        ServerHook.broadcasts = (dimension, packet) -> {
            throw new IllegalStateException();
        };

        invokeBroadcast(server);

        assertEquals(List.of("sent sound"), server.getClass().getField("sent").get(server));
    }

    @Test
    void leavesAClassWithAnotherSignatureAlone() throws Exception {
        assertNull(HookTransformer.transform(
                HookTransformer.broadcast(name(), "(Ljava/lang/Object;)V"), bytes(),
                getClass().getClassLoader()));
    }

    private static void invokeBroadcast(Object server) throws Exception {
        server.getClass()
                .getMethod("broadcast", Object.class, double.class, double.class, double.class, double.class,
                        Object.class, Object.class)
                .invoke(server, null, 0.0, 0.0, 0.0, 16.0, "overworld", "sound");
    }

    private static String name() {
        return Server.class.getName().replace('.', '/');
    }

    private static byte[] bytes() throws Exception {
        try (InputStream input = Server.class.getResourceAsStream("HookTransformerTest$Server.class")) {
            return input.readAllBytes();
        }
    }

    /** Defines the changed copy of {@link Server} in a loader of its own. */
    private Object load(HookTransformer.Target target) throws Exception {
        byte[] changed = HookTransformer.transform(target, bytes(), getClass().getClassLoader());
        Class<?> type = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                return name.equals(Server.class.getName())
                        ? defineClass(name, changed, 0, changed.length)
                        : super.loadClass(name, resolve);
            }
        }.loadClass(Server.class.getName());
        return type.getConstructor().newInstance();
    }
}
