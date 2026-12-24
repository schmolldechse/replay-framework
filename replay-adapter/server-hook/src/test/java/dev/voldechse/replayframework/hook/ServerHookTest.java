package dev.voldechse.replayframework.hook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.server.ServerHookPoints;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ServerHookTest {

    private static final ServerEvent EVENT = new ServerEvent.BossBarShown("bar");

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
    void keepsTheFirstListener() {
        ServerHook.Listener other = event -> { };

        assertThrows(IllegalStateException.class, () -> ServerHook.install(other));
        ServerHook.uninstall(other);
        ServerHook.happened(EVENT);

        assertEquals(List.of(EVENT), heard);
    }

    @Test
    void aFailingListenerDoesNotReachTheServer() {
        ServerHook.uninstall(listener);
        ServerHook.Listener failing = event -> {
            throw new IllegalStateException();
        };
        ServerHook.install(failing);

        ServerHook.happened(EVENT);

        ServerHook.uninstall(failing);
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

        assertEquals(ServerHookPoints.ALL.stream().map(point -> point.method().owner().replace('/', '.')).toList(),
                loaded, "a class the server has not used yet is loaded before the check");
        assertEquals("the agent did not hook " + ServerHookPoints.ALL.stream()
                        .map(point -> point.method().toString()).distinct().collect(Collectors.joining(", ")),
                unhooked.getMessage());
    }
}
