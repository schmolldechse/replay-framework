package dev.voldechse.replayframework.studio.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Screens;
import dev.voldechse.replayframework.studio.gui.Theme;
import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.permission.StudioPermission;
import dev.voldechse.replayframework.studio.plugin.TestPlugin;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class ReplayMenusTest {

    @TempDir
    Path folder;

    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** A dialog can stay open while its permission is taken away. */
    @Test
    void aMenuPlaysOnlyForWhoMayPlayNow() {
        TestPlugin plugin = TestPlugin.enabled(server, "ReplayStudio", folder);
        List<String> seen = new ArrayList<>();
        ReplayMenus menus = new ReplayMenus(plugin, screens(plugin), service(),
                (player, replay) -> {
                    seen.add("opened");
                    return new CompletableFuture<>();
                }, null);
        PlayerMock player = server.addPlayer();
        Navigation click = navigation(player, seen);

        menus.play(click, ReplayId.random());
        assertEquals(List.of(), seen);

        player.addAttachment(plugin, StudioPermission.PLAY.node(), true);
        menus.play(click, ReplayId.random());
        assertEquals(List.of("closed", "opened"), seen);
    }

    private static Screens screens(TestPlugin plugin) {
        Layouts layouts = Layouts.load(ReplayMenusTest.class.getResourceAsStream("/gui-layout.properties"));
        return new Screens(plugin, layouts, new Theme(NamedTextColor.WHITE, NamedTextColor.GRAY));
    }

    private static Navigation navigation(PlayerMock player, List<String> seen) {
        return (Navigation) Proxy.newProxyInstance(Navigation.class.getClassLoader(), new Class<?>[] {Navigation.class},
                (proxy, called, arguments) -> switch (called.getName()) {
                    case "player" -> player;
                    case "close" -> {
                        seen.add("closed");
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(called.getName());
                });
    }

    private static ReplayService service() {
        return (ReplayService) Proxy.newProxyInstance(ReplayService.class.getClassLoader(),
                new Class<?>[] {ReplayService.class}, (proxy, called, arguments) -> null);
    }
}
