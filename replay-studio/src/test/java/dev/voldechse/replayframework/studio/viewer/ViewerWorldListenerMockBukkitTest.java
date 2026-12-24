package dev.voldechse.replayframework.studio.viewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class ViewerWorldListenerMockBukkitTest {

    @TempDir
    Path folder;

    private ServerMock server;
    private World live;
    private TestPlayback playback;

    @BeforeEach
    void setUp() {
        server = TestPlayback.server(folder);
        live = server.addSimpleWorld("live");
        playback = new TestPlayback(server, folder);
        playback.player.teleport(new Location(live, 1, 65, 1));
        playback.player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 5));
        playback.open();
    }

    @AfterEach
    void tearDown() {
        playback.close();
        MockBukkit.unmock();
    }

    @Test
    void viewersMayUseEveryCommand() {
        var command = new PlayerCommandPreprocessEvent(playback.player, "/time query daytime");
        server.getPluginManager().callEvent(command);

        assertFalse(command.isCancelled());
    }

    @Test
    void aTeleportInsideOfTheReplayOnlyMovesTheViewer() {
        World watched = playback.player.getWorld();

        assertTrue(playback.player.teleport(new Location(watched, 50, 80, -20)));

        assertEquals(new Location(watched, 50, 80, -20), playback.player.getLocation());
        assertTrue(playback.lifecycle.isViewer(playback.player.getUniqueId()));
        assertEquals(List.of(), playback.told);
    }

    @Test
    void aTeleportOutOfTheReplayEndsItAndLeadsToItsDestination() {
        Location destination = new Location(live, 200, 70, 300);

        playback.player.teleport(destination);
        server.getScheduler().performTicks(5);

        assertEquals(List.of("close"), playback.told);
        assertFalse(playback.lifecycle.isViewer(playback.player.getUniqueId()));
        assertEquals(destination, playback.player.getLocation());
        assertEquals(GameMode.SURVIVAL, playback.player.getGameMode());
        assertEquals(new ItemStack(Material.DIAMOND, 5), playback.player.getInventory().getItem(0));
    }

    @Test
    void aTeleportToAnotherViewerEndsThePlaybackAndLeadsBack() {
        World foreign = server.addSimpleWorld(ViewerWorlds.PREFIX + "somebody-else");

        playback.player.teleport(new Location(foreign, 0, 70, 0));
        server.getScheduler().performTicks(5);

        assertEquals(List.of("close"), playback.told);
        assertFalse(playback.lifecycle.isViewer(playback.player.getUniqueId()));
        assertEquals(new Location(live, 1, 65, 1), playback.player.getLocation());
    }

    @Test
    void nobodyElseGetsIntoAViewerWorld() {
        var visitor = server.addPlayer("Visitor");
        Location before = visitor.getLocation();

        assertFalse(visitor.teleport(playback.player.getLocation()));

        assertEquals(before, visitor.getLocation());
    }

    @Test
    void viewersCanFlyInEveryGameMode() {
        playback.player.setGameMode(GameMode.SURVIVAL);
        // The server takes the flight away together with the old game mode.
        playback.player.setAllowFlight(false);
        server.getScheduler().performOneTick();

        assertTrue(playback.player.getAllowFlight());
    }

    @Test
    void whoeverFallsOutOfTheReplayFlies() {
        playback.player.setFlying(false);

        server.getPluginManager().callEvent(new EntityDamageEvent(playback.player, EntityDamageEvent.DamageCause.VOID,
                DamageSource.builder(DamageType.OUT_OF_WORLD).build(), 4));

        assertTrue(playback.player.isFlying());
    }

    @Test
    void leavingThePlaybackLeadsBackToWhereThePlayerWas() {
        var left = playback.lifecycle.leave(playback.player).toCompletableFuture();
        server.getScheduler().performTicks(5);
        left.join();

        assertEquals(new Location(live, 1, 65, 1), playback.player.getLocation());
        assertFalse(playback.lifecycle.isViewer(playback.player.getUniqueId()));
    }
}
