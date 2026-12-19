package dev.voldechse.replayframework.database.postgresql;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.plugin.Plugin;

/** A plugin that only knows its name and whether it is enabled. */
public final class TestPlugin {
    private TestPlugin() {
    }

    public static Plugin enabled() {
        return create("test", new AtomicBoolean(true));
    }

    public static Plugin create(String name, AtomicBoolean enabled) {
        return (Plugin) Proxy.newProxyInstance(TestPlugin.class.getClassLoader(), new Class<?>[] {Plugin.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isEnabled" -> enabled.get();
                    case "getName", "toString" -> name;
                    // Like PluginBase: a reloaded plugin equals its predecessor.
                    case "equals" -> arguments[0] instanceof Plugin other && name.equals(other.getName());
                    case "hashCode" -> name.hashCode();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
