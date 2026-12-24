package dev.voldechse.replayframework.studio.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.plugin.TestPlugin;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class ScreensMockBukkitTest {

    @TempDir
    Path folder;

    /** The titles of the windows the player sees one after the other, and "closed". */
    private final List<String> seen = new ArrayList<>();
    private ServerMock server;
    private Player player;
    private Screens screens;
    private Window window;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        PlayerMock viewer = new PlayerMock(server, "Viewer") {
            @Override
            public void closeDialog() {
                seen.add("closed");
            }
        };
        server.addPlayer(viewer);
        player = viewer;
        Layouts layouts = Layouts.load(ScreensMockBukkitTest.class.getResourceAsStream("/gui-layout.properties"));
        screens = new Screens(TestPlugin.enabled(server, "ReplayStudio", folder), layouts,
                new Theme(NamedTextColor.WHITE, NamedTextColor.GRAY), (shownTo, shown) -> {
                    window = shown;
                    seen.add(((net.kyori.adventure.text.TextComponent) shown.title()).content());
                });
        screens.open(player, new Page("list", new Page("details", null)));
        server.getScheduler().performTicks(1);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void leavingTheFirstScreenClosesTheDialog() {
        press(window.leave());

        assertEquals(List.of("list 0", "closed"), seen);
    }

    @Test
    void leavingAScreenAboveReturnsToTheOneBelowAsItWas() {
        press(window.buttons().get(0));
        press(window.buttons().get(1));
        press(window.leave());

        assertEquals(List.of("list 0", "list 1", "details 0", "list 1"), seen);
    }

    /** The second click arrives before the client shows the screen below. */
    @Test
    void aDoubleClickLeavesOnlyOneScreen() {
        press(window.buttons().get(1));
        Window details = window;
        press(details.leave());
        press(details.leave());

        assertEquals(List.of("list 0", "details 0", "list 0"), seen);
    }

    private void press(Window.Button button) {
        button.press().accept(player, null);
        server.getScheduler().performTicks(1);
    }

    /** A screen that counts, with a button to the screen above it. */
    private record Page(String name, Page above) implements Screen<Integer> {

        @Override
        public Integer initialState(Player player) {
            return 0;
        }

        @Override
        public ComponentLike title(Integer state) {
            return Component.text(name + " " + state);
        }

        @Override
        public String layout(Integer state) {
            return "list";
        }

        @Override
        public void render(Integer state, Canvas canvas, Navigation.Actions<Integer> actions) {
        }

        @Override
        public void controls(Integer state, Controls controls, Navigation.Actions<Integer> actions) {
            controls.button(Component.text("Count"), ButtonStyle.PLAIN,
                    (click, entered) -> actions.change(count -> count + 1).accept(click));
            controls.button(Component.text("Open"), ButtonStyle.PLAIN, (click, entered) -> click.open(above));
        }

        @Override
        public ComponentLike leaveLabel(Integer state) {
            return Component.text("Leave");
        }
    }
}
