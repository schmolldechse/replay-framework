package dev.voldechse.replayframework.studio.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.viewer.TestPlayback;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class ReplayViewerListenerMockBukkitTest {

    @TempDir
    Path folder;

    private ServerMock server;
    private TestPlayback playback;
    private ReplayViewerListener listener;

    @BeforeEach
    void setUp() {
        server = TestPlayback.server(folder);
        playback = new TestPlayback(server, folder);
        ReplayEventPublisher events = silent(ReplayEventPublisher.class);
        StudioItemModels models = StudioItemModels.create();
        SubjectMenu subjects = new SubjectMenu(playback.plugin, playback.lifecycle, events);
        RecordedPlayerMenu players = new RecordedPlayerMenu(playback.plugin, playback.lifecycle, models, subjects);
        PlaybackHotbar hotbar = new PlaybackHotbar(playback.plugin, playback.lifecycle, models, players);
        PlaybackStatusRenderer renderer = new PlaybackStatusRenderer(playback.plugin, events, playback.lifecycle, hotbar,
                Layouts.load(getClass().getResourceAsStream("/gui-layout.properties")),
                new PlaybackMarkers(silent(ReplayMetadataService.class)), false);
        listener = new ReplayViewerListener(playback.plugin, hotbar, renderer, playback.lifecycle, models, players, subjects);
        listener.register();
        hotbar.install(playback.player, playback.open());
        playback.player.getInventory().setHeldItemSlot(models.item(StudioItemModels.HotbarAction.SPEED_CYCLE).slot());
    }

    @AfterEach
    void tearDown() {
        listener.close();
        playback.close();
        MockBukkit.unmock();
    }

    /** The server reports it as a click on the block and as one into the air. */
    @Test
    void aClickOnABlockChangesTheSpeedOnce() {
        click(Action.RIGHT_CLICK_BLOCK);
        click(Action.RIGHT_CLICK_AIR);
        assertEquals(List.of("DOUBLE"), playback.told);

        click(Action.RIGHT_CLICK_BLOCK);
        click(Action.RIGHT_CLICK_AIR);
        assertEquals(List.of("DOUBLE", "QUADRUPLE"), playback.told);
    }

    private void click(Action action) {
        Player player = playback.player;
        server.getPluginManager().callEvent(new PlayerInteractEvent(player, action,
                player.getInventory().getItemInMainHand(),
                action == Action.RIGHT_CLICK_BLOCK ? player.getLocation().getBlock() : null, BlockFace.UP));
    }

    private static <T> T silent(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, arguments) -> null));
    }
}
