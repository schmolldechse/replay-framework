package dev.voldechse.replayframework.hook;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Hooks the server's send methods while the server loads their classes. Start
 * the server with {@code -javaagent:replay-server-hook.jar}; the jar puts
 * itself on the bootstrap class path under this name.
 */
public final class HookAgent {

    private HookAgent() {
    }

    public static void premain(String arguments, Instrumentation instrumentation) {
        Set<HookTransformer.Target> pending = new HashSet<>(HookTransformer.SERVER);
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override
            public synchronized byte[] transform(Module module, ClassLoader loader, String name,
                    Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
                byte[] changed = null;
                // One class can hold several targets; each builds on the last.
                for (HookTransformer.Target target : List.copyOf(pending)) {
                    if (!target.owner().equals(name)) {
                        continue;
                    }
                    try {
                        byte[] result = HookTransformer.transform(
                                target, changed == null ? bytes : changed, loader);
                        if (result != null) {
                            changed = result;
                            ServerHook.hooked(target);
                            pending.remove(target);
                        }
                    } catch (Throwable failure) {
                        // ServerHook.requireHooked reports the method.
                        failure.printStackTrace();
                    }
                }
                if (pending.isEmpty()) {
                    instrumentation.removeTransformer(this);
                }
                return changed;
            }
        });
    }
}
