package dev.voldechse.replayframework.studio.framework;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.studio.plugin.TestPlugin;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/**
 * What Studio learns about the framework.
 *
 * <p>That Paper reports a plugin before its classes go cannot be seen here:
 * MockBukkit disables the plugin first and reports it afterwards.</p>
 */
class FrameworkWatchMockBukkitTest {

    @TempDir
    Path folder;

    private final List<String> seen = new ArrayList<>();
    private ServerMock server;
    private Plugin framework;
    private FrameworkWatch watch;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        framework = TestPlugin.enabled(server, "ReplayFramework", folder);
        watch = new FrameworkWatch(
                TestPlugin.enabled(server, "ReplayStudio", folder),
                service -> seen.add("ready"),
                () -> seen.add("gone"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void aServicePublishedLaterIsReportedOnce() {
        watch.start();
        assertEquals(List.of(), seen);

        publish();
        publish();

        assertEquals(List.of("ready"), seen);
    }

    @Test
    void aServiceThatIsAlreadyThereIsReportedAtOnce() {
        publish();

        watch.start();

        assertEquals(List.of("ready"), seen);
    }

    @Test
    void aFrameworkThatCannotStartIsReported() {
        watch.start();

        server.getPluginManager().disablePlugin(framework);

        assertEquals(List.of("gone"), seen);
    }

    @Test
    void aFrameworkDisabledLaterIsReported() {
        watch.start();
        publish();

        server.getPluginManager().disablePlugin(framework);

        assertEquals(List.of("ready", "gone"), seen);
    }

    @Test
    void aFrameworkThatIsNotEnabledIsReportedAtOnce() {
        server.getPluginManager().disablePlugin(framework);

        watch.start();

        assertEquals(List.of("gone"), seen);
    }

    @Test
    void otherPluginsAndServicesDoNotMatter() {
        Plugin other = TestPlugin.enabled(server, "Other", folder);
        watch.start();

        server.getServicesManager().register(Runnable.class, () -> { }, other, ServicePriority.Normal);
        server.getPluginManager().disablePlugin(other);

        assertEquals(List.of(), seen);
    }

    private void publish() {
        ReplayFramework service = (ReplayFramework) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {ReplayFramework.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> null;
                });
        server.getServicesManager().register(ReplayFramework.class, service, framework, ServicePriority.Normal);
    }
}
