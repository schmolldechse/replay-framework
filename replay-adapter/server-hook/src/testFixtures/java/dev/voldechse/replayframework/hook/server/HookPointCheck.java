package dev.voldechse.replayframework.hook.server;

import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.transform.HookTransformer;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.util.ArrayList;
import java.util.List;

/** Checks the agent's hook points against the server classes on a test class path. */
public final class HookPointCheck {

    private HookPointCheck() {
    }

    /** Returns the methods this server does not have as expected, or that are broken once they are changed. */
    public static List<String> missing(ClassLoader server) throws IOException {
        List<String> missing = new ArrayList<>();
        for (HookPoint point : ServerHookPoints.ALL) {
            try (InputStream bytes = server.getResourceAsStream(point.method().owner() + ".class")) {
                byte[] changed = bytes == null
                        ? null
                        : HookTransformer.transform(point, bytes.readAllBytes(), server);
                if (changed == null) {
                    missing.add(point.method().toString());
                    continue;
                }
                List<VerifyError> errors = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                                ClassHierarchyResolver.ofResourceParsing(server)
                                        .orElse(ClassHierarchyResolver.defaultResolver())))
                        .verify(changed);
                if (!errors.isEmpty()) {
                    missing.add(point.method() + ": " + errors.getFirst().getMessage());
                }
            }
        }
        return missing;
    }
}
