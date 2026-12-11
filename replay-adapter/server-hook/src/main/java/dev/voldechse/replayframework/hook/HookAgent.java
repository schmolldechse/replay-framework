package dev.voldechse.replayframework.hook;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/** Hooks the server's send methods in the running JVM. */
public final class HookAgent {

    private HookAgent() {
    }

    public static void agentmain(String arguments, Instrumentation instrumentation) throws Exception {
        instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(hookJar().toFile()));
        // The one the server will see, not a copy of this class's loader.
        Class<?> hook = Class.forName("dev.voldechse.replayframework.hook.ServerHook", true, null);
        if (hook.getField("hooked").getInt(null) > 0) {
            return;
        }
        List<Class<?>> classes = new ArrayList<>();
        for (Class<?> type : instrumentation.getAllLoadedClasses()) {
            String name = type.getName().replace('.', '/');
            if (HookTransformer.SERVER.stream().anyMatch(target -> target.owner().equals(name))) {
                classes.add(type);
            }
        }
        List<String> changed = new ArrayList<>();
        ClassFileTransformer transformer = new ClassFileTransformer() {
            @Override
            public byte[] transform(Module module, ClassLoader loader, String name, Class<?> redefined,
                    ProtectionDomain domain, byte[] bytes) {
                for (HookTransformer.Target target : HookTransformer.SERVER) {
                    if (target.owner().equals(name)) {
                        try {
                            byte[] result = HookTransformer.transform(target, bytes, loader);
                            if (result != null) {
                                changed.add(name);
                            }
                            return result;
                        } catch (Throwable failure) {
                            failure.printStackTrace();
                        }
                    }
                }
                return null;
            }
        };
        instrumentation.addTransformer(transformer, true);
        if (!classes.isEmpty()) {
            instrumentation.retransformClasses(classes.toArray(Class<?>[]::new));
        }
        hook.getField("hooked").setInt(null, changed.size());
    }

    /**
     * A jar of {@link ServerHook} alone. Only that class belongs on the
     * bootstrap class path: a second copy of the agent's own classes there
     * would clash with the ones already loaded.
     */
    private static Path hookJar() throws IOException {
        Path jar = Files.createTempFile("replay-server-hook-boot", ".jar");
        jar.toFile().deleteOnExit();
        try (InputStream hook = HookAgent.class.getResourceAsStream("ServerHook.class");
                JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("dev/voldechse/replayframework/hook/ServerHook.class"));
            hook.transferTo(out);
        }
        return jar;
    }
}
