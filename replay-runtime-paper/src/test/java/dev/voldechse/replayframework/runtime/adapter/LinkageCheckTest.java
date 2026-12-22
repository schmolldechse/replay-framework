package dev.voldechse.replayframework.runtime.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

class LinkageCheckTest {

    private static final String SERVER = Server.class.getName();

    /** What the adapter was compiled against. */
    static class Server extends Base {
        final int slots = 1;

        Server(String name) {
        }

        int tick() {
            return slots;
        }
    }

    static class Base {
        void inherited() {
        }
    }

    /** Stands for an adapter class. */
    static final class Adapter {
        int use() {
            Server server = new Server("overworld");
            server.inherited();
            Map<String, Integer> jdk = Map.of("ticks", server.tick());
            return jdk.get("ticks") + new int[] {1}.clone().length;
        }
    }

    @Test
    void anAdapterFitsTheServerItWasCompiledAgainst() throws IOException {
        assertEquals(new TreeSet<>(), missing(getClass().getClassLoader()));
    }

    @Test
    void namesTheMembersAHotfixRemoved() throws IOException {
        // The hotfix has the same class name with another constructor and no tick().
        ClassLoader hotfix = new Replacing(Map.of(SERVER, classFile(Changed.class, "Changed", "Server")));

        assertEquals(new TreeSet<>(List.of(
                        SERVER + ".<init>(Ljava/lang/String;)V",
                        SERVER + ".inherited()V",
                        SERVER + ".tick()I")),
                missing(hotfix));
    }

    @Test
    void namesAMissingClassOnceInsteadOfItsMembers() throws IOException {
        ClassLoader without = new Replacing(Map.of(SERVER, new byte[0]));

        assertEquals(new TreeSet<>(List.of(SERVER)), missing(without));
    }

    static class Changed {
        final int slots = 1;

        Changed(int name) {
        }
    }

    private static SortedSet<String> missing(ClassLoader server) throws IOException {
        return LinkageCheck.missing(
                List.of(bytes(Adapter.class)), server, Set.of(Adapter.class.getName().replace('.', '/')));
    }

    private static byte[] bytes(Class<?> type) throws IOException {
        try (InputStream file = Objects.requireNonNull(
                type.getResourceAsStream('/' + type.getName().replace('.', '/') + ".class"))) {
            return file.readAllBytes();
        }
    }

    /** The class file under another name of the same length or not; only the constant pool knows it. */
    private static byte[] classFile(Class<?> type, String from, String to) throws IOException {
        var source = java.lang.classfile.ClassFile.of();
        return source.transformClass(source.parse(bytes(type)),
                java.lang.constant.ClassDesc.of(type.getName().replace('$' + from, '$' + to)),
                java.lang.classfile.ClassTransform.ACCEPT_ALL);
    }

    /** Sees the test's classes, except the replaced ones; empty bytes stand for a class that is gone. */
    private static final class Replacing extends ClassLoader {
        private final Map<String, byte[]> replaced;

        private Replacing(Map<String, byte[]> replaced) {
            super(LinkageCheckTest.class.getClassLoader());
            this.replaced = replaced;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            byte[] bytes = replaced.get(name);
            if (bytes == null) {
                return super.loadClass(name, resolve);
            }
            if (bytes.length == 0) {
                throw new ClassNotFoundException(name);
            }
            Class<?> loaded = findLoadedClass(name);
            return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
        }
    }
}
