package dev.voldechse.replayframework.hook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

        public String entity = "cow";

        public void addPlayer(Object player) {
            sent.add("shown " + player);
        }

        public void sendToTrackingPlayersAndSelf(Object packet) {
            sent.add("tracked " + packet);
        }
    }

    private final List<Object> heard = new ArrayList<>();
    private boolean failing;

    private final ServerHook.Listener listener = new ServerHook.Listener() {
        @Override
        public void broadcast(Object dimension, double x, double y, double z, Object packet) {
            if (failing) {
                throw new IllegalStateException();
            }
            heard.add(dimension + " " + x + " " + y + " " + z + " " + packet);
        }

        @Override
        public void destroyBlockProgress(Object level, int breakerId, Object position, int progress) {
            heard.addAll(List.of(level, breakerId, position, progress));
        }

        @Override
        public void trackedSend(Object entity, Object packet) {
            heard.addAll(List.of(entity, packet));
        }

        @Override
        public void bossBar(Object bar) {
            heard.add(bar);
        }
    };

    @BeforeEach
    void installListener() {
        ServerHook.install(listener);
    }

    @AfterEach
    void removeListener() {
        ServerHook.uninstall(listener);
    }

    @Test
    void callsTheListenerAndKeepsTheMethod() throws Exception {
        Object server = load(HookTransformer.broadcast(name(), BROADCAST));
        invokeBroadcast(server);

        assertEquals(List.of("overworld 1.5 64.0 -3.25 sound"), heard);
        assertEquals(List.of("sent sound"), server.getClass().getField("sent").get(server));
    }

    @Test
    void passesTheLevelAndTheArgumentsOfAProgress() throws Exception {
        Object server = load(HookTransformer.destroyBlockProgress(name(), PROGRESS));
        server.getClass().getMethod("destroyBlockProgress", int.class, Object.class, int.class)
                .invoke(server, 7, "here", 3);

        assertEquals(List.of(server, 7, "here", 3), heard);
    }

    @Test
    void passesTheTrackedEntityAndThePacket() throws Exception {
        Object server = load(HookTransformer.trackedSend(name(), "(Ljava/lang/Object;)V", "Ljava/lang/String;"));
        server.getClass().getMethod("sendToTrackingPlayersAndSelf", Object.class).invoke(server, "sound");

        assertEquals(List.of("cow", "sound"), heard);
        assertEquals(List.of("tracked sound"), server.getClass().getField("sent").get(server));
    }

    @Test
    void namesTheBarAPlayerIsShown() throws Exception {
        Object server = load(HookTransformer.bossBar(name(), "(Ljava/lang/Object;)V"));
        server.getClass().getMethod("addPlayer", Object.class).invoke(server, "alex");

        assertEquals(List.of(server), heard);
    }

    @Test
    void aFailingListenerDoesNotStopTheSend() throws Exception {
        Object server = load(HookTransformer.broadcast(name(), BROADCAST));
        failing = true;

        invokeBroadcast(server);

        assertEquals(List.of("sent sound"), server.getClass().getField("sent").get(server));
    }

    @Test
    void leavesAClassWithAnotherSignatureAlone() throws Exception {
        assertNull(HookTransformer.transform(
                HookTransformer.broadcast(name(), "(Ljava/lang/Object;)V"), bytes(),
                getClass().getClassLoader()));
    }

    @Test
    void keepsTheFirstListener() {
        ServerHook.Listener other = new ServerHook.Listener() {
            @Override
            public void broadcast(Object dimension, double x, double y, double z, Object packet) {
            }

            @Override
            public void destroyBlockProgress(Object level, int breakerId, Object position, int progress) {
            }

            @Override
            public void trackedSend(Object entity, Object packet) {
            }

            @Override
            public void bossBar(Object bar) {
            }
        };

        assertThrows(IllegalStateException.class, () -> ServerHook.install(other));
        ServerHook.uninstall(other);
        ServerHook.broadcast("overworld", 1.5, 64.0, -3.25, "sound");

        assertEquals(List.of("overworld 1.5 64.0 -3.25 sound"), heard);
    }

    @Test
    void namesTheMethodsThatAreNotHooked() {
        List<String> loaded = new ArrayList<>();
        ClassLoader server = new ClassLoader(null) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                loaded.add(name);
                throw new ClassNotFoundException(name);
            }
        };

        IllegalStateException unhooked =
                assertThrows(IllegalStateException.class, () -> ServerHook.requireHooked(server));

        assertEquals(HookTransformer.SERVER.stream().map(target -> target.owner().replace('/', '.')).toList(),
                loaded, "a class the server has not used yet is loaded before the check");

        assertEquals("the agent did not hook PlayerList.broadcast, ServerLevel.destroyBlockProgress, "
                        + "ChunkMap$TrackedEntity.sendToTrackingPlayersAndSelf, ServerBossEvent.addPlayer",
                unhooked.getMessage());
    }

    private static void invokeBroadcast(Object server) throws Exception {
        server.getClass()
                .getMethod("broadcast", Object.class, double.class, double.class, double.class, double.class,
                        Object.class, Object.class)
                .invoke(server, null, 1.5, 64.0, -3.25, 16.0, "overworld", "sound");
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
