package dev.voldechse.replayframework.hook.transform;

import static dev.voldechse.replayframework.hook.point.Insertion.answerObserverFalse;
import static dev.voldechse.replayframework.hook.point.Insertion.readFalseForObserver;
import static dev.voldechse.replayframework.hook.point.Insertion.report;
import static dev.voldechse.replayframework.hook.point.Value.argument;
import static dev.voldechse.replayframework.hook.point.Value.called;
import static dev.voldechse.replayframework.hook.point.Value.field;
import static dev.voldechse.replayframework.hook.point.Value.returned;
import static dev.voldechse.replayframework.hook.point.Value.self;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.hook.Observer;
import dev.voldechse.replayframework.hook.ServerHook;
import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.ServerMethod;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HookTransformerTest {

    private static final String OBJECT = "Ljava/lang/Object;";

    /** Stands in for a packet the server builds. */
    public static class Packet {
    }

    /** Stands in for the server's explosion. */
    public static class Explosion {
        public int explode() {
            return 3;
        }

        public int explode(int strength) {
            return strength;
        }
    }

    /** Stands in for a setting of the server. */
    public static class Setting {
        public boolean enabled = true;
    }

    /** Stands in for a player that only observes. */
    public static class Watcher implements Observer {
    }

    /** Stands in for a class of the server. */
    public static class Server {
        public final List<String> did = new ArrayList<>();
        public final Setting setting = new Setting();
        public String entity = "cow";

        public void broadcast(Object except, double x, double y, double z, double range, Object dimension,
                Object packet) {
            if (packet != null) {
                did.add("sent " + packet);
            }
        }

        public void progress(int id, Object position, int progress) {
            did.add("progress " + progress);
        }

        public int particles(Object receivers) {
            Object packet = new Packet();
            did.add("built " + (packet != null));
            return 1;
        }

        public Object explode(Object source, double strength, Object sound) {
            Explosion explosion = new Explosion();
            did.add("blocks " + explosion.explode());
            return explosion;
        }

        public int explodeWith(int strength) {
            return new Explosion().explode(strength);
        }

        public boolean hides(Object player) {
            return true;
        }

        public void update(Object player) {
            did.add("setting " + setting.enabled);
        }

        public Object set(Object position, Object state, int flags) {
            did.add("set " + state);
            return state;
        }

        public int load(boolean early) {
            if (early) {
                return 1;
            }
            did.add("loaded");
            return 2;
        }

        public void end(Collection<Object> effects) {
            did.add("ended " + effects.size());
        }
    }

    private final List<ServerEvent> heard = new ArrayList<>();
    private final ServerHook.Listener listener = heard::add;

    @BeforeEach
    void installListener() {
        ServerHook.install(listener);
    }

    @AfterEach
    void removeListener() {
        ServerHook.uninstall(listener);
    }

    @Test
    void reportsArgumentsBehindOnesThatTakeTwoSlotsAndKeepsTheMethod() throws Exception {
        Object server = load(method("broadcast", "(" + OBJECT + "DDDD" + OBJECT + OBJECT + ")V")
                .atStart(report(ServerEvent.SentAround.class,
                        argument(5), argument(1), argument(2), argument(3), argument(6))));

        call(server, "broadcast", null, 1.5, 64.0, -3.25, 16.0, "overworld", "sound");

        assertEquals(List.of(new ServerEvent.SentAround("overworld", 1.5, 64.0, -3.25, "sound")), heard);
        assertEquals(List.of("sent sound"), did(server));
    }

    @Test
    void reportsTheObjectItselfAndItsFields() throws Exception {
        Object server = load(method("progress", "(I" + OBJECT + "I)V")
                .atStart(report(ServerEvent.BlockBreaking.class, self(), argument(0), argument(1), argument(2))));
        call(server, "progress", 7, "here", 3);
        assertEquals(List.of(new ServerEvent.BlockBreaking(server, 7, "here", 3)), heard);

        heard.clear();
        call(load(method("progress", "(I" + OBJECT + "I)V").atStart(report(ServerEvent.SentToTrackers.class,
                field("entity", "Ljava/lang/String;"), argument(1)))), "progress", 7, "here", 3);
        assertEquals(List.of(new ServerEvent.SentToTrackers("cow", "here")), heard);
    }

    @Test
    void reportsAnObjectOnceItIsBuilt() throws Exception {
        Object server = load(method("particles", "(" + OBJECT + ")I").afterCall(internal(Packet.class), "<init>",
                report(ServerEvent.ParticlesSent.class, self(), argument(0), returned())));

        assertEquals(1, call(server, "particles", "everyone"));

        ServerEvent.ParticlesSent sent = assertInstanceOf(ServerEvent.ParticlesSent.class, heard.getFirst());
        assertInstanceOf(Packet.class, sent.packet());
        assertEquals("everyone", sent.receivers());
        assertEquals(List.of("built true"), did(server));
    }

    @Test
    void reportsACallWithItsObjectAndResultAndKeepsBoth() throws Exception {
        Object server = load(method("explode", "(" + OBJECT + "D" + OBJECT + ")" + OBJECT)
                .afterCall(internal(Explosion.class), "explode", report(ServerEvent.Exploded.class,
                        self(), called(), returned(), argument(0),
                        argument(2), argument(2), argument(2), argument(2))));

        Object explosion = call(server, "explode", "tnt", 4.0, "boom");

        ServerEvent.Exploded exploded = assertInstanceOf(ServerEvent.Exploded.class, heard.getFirst());
        assertSame(explosion, exploded.explosion());
        assertEquals(3, exploded.blocks());
        assertEquals("tnt", exploded.source());
        assertEquals("boom", exploded.sound());
        assertEquals(List.of("blocks 3"), did(server));
    }

    @Test
    void reportsAtEveryReturnAndKeepsWhatIsReturned() throws Exception {
        Object server = load(method("load", "(Z)I").atEnd(report(ServerEvent.EntityLoaded.class, self())));

        assertEquals(1, call(server, "load", true));
        assertEquals(2, call(server, "load", false));

        assertEquals(List.of(new ServerEvent.EntityLoaded(server), new ServerEvent.EntityLoaded(server)), heard);
    }

    @Test
    void reportsBeforeTheMethodDoesAnything() throws Exception {
        Object server = load(method("set", "(" + OBJECT + OBJECT + "I)" + OBJECT)
                .atStart(report(ServerEvent.BlockSet.class, self(), argument(0), argument(1))));

        assertEquals("chest", call(server, "set", "here", "chest", 3));
        assertEquals(List.of(new ServerEvent.BlockSet(server, "here", "chest")), heard);
    }

    @Test
    void reportsACollection() throws Exception {
        Object server = load(method("end", "(Ljava/util/Collection;)V")
                .atStart(report(ServerEvent.EffectsEnded.class, self(), argument(0))));

        call(server, "end", List.of("speed"));

        assertEquals(List.of(new ServerEvent.EffectsEnded(server, List.of("speed"))), heard);
    }

    @Test
    void anObserverIsAnsweredFalseAndAnyoneElseAsBefore() throws Exception {
        Object server = load(method("hides", "(" + OBJECT + ")Z").atStart(answerObserverFalse(0)));

        assertEquals(false, call(server, "hides", new Watcher()));
        assertEquals(true, call(server, "hides", "alex"));
    }

    @Test
    void anObserverReadsASettingAsFalse() throws Exception {
        Object server = load(method("update", "(" + OBJECT + ")V")
                .afterRead(internal(Setting.class), "enabled", readFalseForObserver(0)));

        call(server, "update", new Watcher());
        call(server, "update", "alex");

        assertEquals(List.of("setting false", "setting true"), did(server));
    }

    @Test
    void severalPointsOfOneMethodBuildOnEachOther() throws Exception {
        ServerMethod method = method("load", "(Z)I");
        Object server = load(method.atStart(report(ServerEvent.EntityLoading.class, self())),
                method.atEnd(report(ServerEvent.EntityLoaded.class, self())));

        call(server, "load", false);

        assertEquals(List.of(new ServerEvent.EntityLoading(server), new ServerEvent.EntityLoaded(server)), heard);
    }

    @Test
    void leavesAMethodWithAnotherSignatureOrWithoutThePlaceAlone() throws Exception {
        assertNull(transform(method("broadcast", "(" + OBJECT + ")V")
                .atStart(report(ServerEvent.BossBarShown.class, self())), bytes()));
        assertNull(transform(method("progress", "(I" + OBJECT + "I)V")
                .afterCall(internal(Packet.class), "<init>", report(ServerEvent.BossBarShown.class, returned())), bytes()));
    }

    /** A wrong description is found when the class is changed, not when the server runs into it. */
    @Test
    void refusesADescriptionThatDoesNotFit() {
        assertThrows(IllegalArgumentException.class, () -> report(ServerEvent.BlockSet.class, self()));
        assertThrows(IllegalStateException.class, () -> transform(method("progress", "(I" + OBJECT + "I)V")
                .atStart(report(ServerEvent.BossBarShown.class, argument(0))), bytes()));
        assertThrows(IllegalStateException.class, () -> transform(method("explodeWith", "(I)I")
                .afterCall(internal(Explosion.class), "explode",
                        report(ServerEvent.BossBarShown.class, called())), bytes()));
    }

    private static ServerMethod method(String name, String descriptor) {
        return ServerMethod.of(internal(Server.class), name, descriptor);
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static Object call(Object server, String name, Object... arguments) throws Exception {
        Method method = Arrays.stream(server.getClass().getMethods())
                .filter(candidate -> candidate.getName().equals(name))
                .findFirst()
                .orElseThrow();
        try {
            return method.invoke(server, arguments);
        } catch (InvocationTargetException failure) {
            throw new AssertionError(failure.getCause());
        }
    }

    private static Object did(Object server) throws Exception {
        return server.getClass().getField("did").get(server);
    }

    private static byte[] bytes() throws Exception {
        try (InputStream input = Server.class.getResourceAsStream("HookTransformerTest$Server.class")) {
            return input.readAllBytes();
        }
    }

    private static byte[] transform(HookPoint point, byte[] bytes) {
        return HookTransformer.transform(point, bytes, HookTransformerTest.class.getClassLoader());
    }

    /** Defines the changed copy of {@link Server} in a loader of its own. */
    private static Object load(HookPoint... points) throws Exception {
        byte[] bytes = bytes();
        for (HookPoint point : points) {
            bytes = transform(point, bytes);
        }
        byte[] changed = bytes;
        Class<?> type = new ClassLoader(HookTransformerTest.class.getClassLoader()) {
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
