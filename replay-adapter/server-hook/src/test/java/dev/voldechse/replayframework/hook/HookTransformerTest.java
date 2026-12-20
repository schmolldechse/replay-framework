package dev.voldechse.replayframework.hook;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import java.util.Set;
import java.util.Arrays;
import java.lang.reflect.Method;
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

    /** Stands in for the particle packet. */
    public static class Packet {
    }

    /** Stands in for the server's explosion. */
    public static class Explosion {
        public int explode() {
            return 3;
        }
    }

    /** Stands in for the vertical tracking range setting. */
    public static class RangeY {
        public boolean enabled = true;
    }

    /** Stands in for a player that only observes. */
    public static class Watcher implements Observer {
    }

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

        public int sendParticlesSource(Object receivers, Object particle) {
            Object packet = new Packet();
            sent.add("particles " + particle);
            return 1;
        }

        public Object explode0(Object source, int a, int b, int c, int d, int e, int f, int g, int h, int i,
                int j, int k, Object small, Object large, Object block, Object sound) {
            Explosion explosion = new Explosion();
            sent.add("blocks " + explosion.explode());
            return explosion;
        }

        public void addPlayer(Object player) {
            sent.add("shown " + player);
        }

        public final RangeY rangeY = new RangeY();

        public boolean shouldModify(Object player, Object chunk) {
            return true;
        }

        public void updatePlayer(Object player) {
            sent.add("range " + rangeY.enabled);
        }

        public void sendToTrackingPlayersAndSelf(Object packet) {
            sent.add("tracked " + packet);
        }

        public void blockEntityChanged(Object position) {
            sent.add("changed " + position);
        }

        public Object setBlockState(Object position, Object state, int flags) {
            sent.add("set " + position + " " + state);
            return state;
        }

        public void clearChestVehicleContent() {
            sent.add("cleared");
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

        @Override
        public void particles(Object packet, Object level, Object receivers) {
            heard.addAll(List.of(packet, receivers));
        }

        @Override
        public void explosion(Object explosion, int blocks, Object smallParticles, Object largeParticles,
                Object blockParticles, Object sound, Object source, Object level) {
            heard.addAll(List.of(explosion, blocks, smallParticles, largeParticles, blockParticles, sound, source));
        }

        @Override
        public void globalLevelEvent(Object level, int type, Object position, int data) {
            heard.addAll(List.of(type, position, data));
        }

        @Override
        public void stateChanged(Object owner, Object position, Object state) {
            heard.add(owner.getClass().getName().replaceAll(".*[.$]", "") + " " + position + " " + state);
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
    void passesThePacketOfParticlesOnceItIsBuilt() throws Exception {
        Object server = load(HookTransformer.particles(
                name(), Set.of("(Ljava/lang/Object;Ljava/lang/Object;)I"), internal(Packet.class)));
        server.getClass().getMethod("sendParticlesSource", Object.class, Object.class)
                .invoke(server, "everyone", "flame");

        assertEquals(2, heard.size());
        assertInstanceOf(Packet.class, heard.get(0));
        assertEquals("everyone", heard.get(1));
    }

    @Test
    void passesAnExplosionWithItsBlocksAndKeepsThem() throws Exception {
        String four = "Ljava/lang/Object;";
        Object server = load(HookTransformer.explosion(
                name(), "(Ljava/lang/Object;IIIIIIIIIII" + four.repeat(4) + ")Ljava/lang/Object;",
                internal(Explosion.class)));
        Object explosion = server.getClass().getMethods().length == 0 ? null : invokeExplode(server);

        assertEquals(List.of(explosion, 3, "small", "large", "debris", "boom", "tnt"), heard);
        assertEquals("blocks 3", server.getClass().getField("sent").get(server).toString().replaceAll("[\\[\\]]", ""));
    }

    @Test
    void anObserverIsNeverSentAHiddenChunkAndAPlayerStillIs() throws Exception {
        Object server = load(HookTransformer.sendsTheRealWorld(name(), "(Ljava/lang/Object;Ljava/lang/Object;)Z"));
        Method shouldModify = server.getClass().getMethod("shouldModify", Object.class, Object.class);

        assertEquals(false, shouldModify.invoke(server, new Watcher(), "chunk"));
        assertEquals(true, shouldModify.invoke(server, "alex", "chunk"));
    }

    @Test
    void anObserverReadsTheVerticalTrackingRangeAsOff() throws Exception {
        Object server = load(HookTransformer.seesEveryHeight(
                name(), "(Ljava/lang/Object;)V", internal(RangeY.class)));
        Method update = server.getClass().getMethod("updatePlayer", Object.class);

        update.invoke(server, new Watcher());
        update.invoke(server, "alex");

        assertEquals(List.of("range false", "range true"), server.getClass().getField("sent").get(server));
    }

    @Test
    void namesTheOwnerAndThePositionOfABlockEntityThatChanged() throws Exception {
        Object server = load(HookTransformer.stateChanged(
                name(), "blockEntityChanged", "(Ljava/lang/Object;)V", true, false));
        server.getClass().getMethod("blockEntityChanged", Object.class).invoke(server, "here");

        assertEquals(List.of("Server here null"), heard);
        assertEquals(List.of("changed here"), server.getClass().getField("sent").get(server));
    }

    @Test
    void namesTheBlockStateThatIsAboutToBeSetAndStillSetsIt() throws Exception {
        Object server = load(HookTransformer.stateChanged(
                name(), "setBlockState", "(Ljava/lang/Object;Ljava/lang/Object;I)Ljava/lang/Object;", true, true));
        Object returned = server.getClass().getMethod("setBlockState", Object.class, Object.class, int.class)
                .invoke(server, "here", "chest", 3);

        assertEquals("chest", returned);
        assertEquals(List.of("Server here chest"), heard);
    }

    @Test
    void namesTheOwnerAloneWhenTheMethodTakesNoPosition() throws Exception {
        Object server = load(HookTransformer.stateChanged(name(), "clearChestVehicleContent", "()V", false, false));
        server.getClass().getMethod("clearChestVehicleContent").invoke(server);

        assertEquals(List.of("Server null null"), heard);
        assertEquals(List.of("cleared"), server.getClass().getField("sent").get(server));
    }

    @Test
    void leavesAMethodWithoutTheInstructionAlone() throws Exception {
        assertNull(HookTransformer.transform(
                HookTransformer.particles(name(), Set.of("(Ljava/lang/Object;)V"), internal(Packet.class)),
                bytes(), getClass().getClassLoader()));
    }

    private static Object invokeExplode(Object server) throws Exception {
        Method explode = Arrays.stream(server.getClass().getMethods())
                .filter(method -> method.getName().equals("explode0"))
                .findFirst()
                .orElseThrow();
        return explode.invoke(server, "tnt", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "small", "large", "debris", "boom");
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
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

            @Override
            public void particles(Object packet, Object level, Object receivers) {
            }

            @Override
            public void explosion(Object explosion, int blocks, Object smallParticles, Object largeParticles,
                    Object blockParticles, Object sound, Object source, Object level) {
            }

            @Override
            public void globalLevelEvent(Object level, int type, Object position, int data) {
            }

            @Override
            public void stateChanged(Object owner, Object position, Object state) {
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

        assertEquals("the agent did not hook " + HookTransformer.SERVER.stream()
                        .map(HookTransformer.Target::method).collect(java.util.stream.Collectors.joining(", ")),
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
