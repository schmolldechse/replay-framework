package dev.voldechse.replayframework.hook;

import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.server.ServerHookPoints;
import dev.voldechse.replayframework.hook.transform.HookTransformer;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;

/**
 * Changes the server's classes while the server loads them. Start
 * the server with {@code -javaagent:replay-server-hook.jar}. The jar puts
 * itself on the bootstrap class path under this name.
 */
public final class HookAgent {

    private HookAgent() {
    }

    public static void premain(String arguments, Instrumentation instrumentation) {
        List<HookPoint> pending = new ArrayList<>(ServerHookPoints.ALL);
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override
            public synchronized byte[] transform(Module module, ClassLoader loader, String name,
                    Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
                byte[] changed = null;
                // One class can hold several points. Each builds on the last.
                for (HookPoint point : List.copyOf(pending)) {
                    if (!point.method().owner().equals(name)) {
                        continue;
                    }
                    try {
                        byte[] result = HookTransformer.transform(point, changed == null ? bytes : changed, loader);
                        if (result != null) {
                            changed = result;
                            ServerHook.hooked(point);
                            pending.remove(point);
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
