package dev.voldechse.replayframework.hook;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Checks the agent's targets against the server classes on a test class path. */
public final class ServerTargets {

    private ServerTargets() {
    }

    /** Returns the targets this server does not have with the expected signature. */
    public static List<String> missing(ClassLoader server) throws IOException {
        List<String> missing = new ArrayList<>();
        for (HookTransformer.Target target : HookTransformer.SERVER) {
            try (InputStream bytes = server.getResourceAsStream(target.owner() + ".class")) {
                if (bytes == null || HookTransformer.transform(target, bytes.readAllBytes(), server) == null) {
                    missing.add(target.method());
                }
            }
        }
        return missing;
    }
}
