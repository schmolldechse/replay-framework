package dev.voldechse.replayframework.studio.viewer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshot;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshots;
import dev.voldechse.replayframework.studio.viewer.snapshot.SnapshotFacet;
import dev.voldechse.replayframework.studio.viewer.snapshot.SnapshotStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** Saving and restoring a viewer through the snapshot file, and the ways a playback ends. */
class ViewerRecoveryMockBukkitTest {

    @TempDir
    Path directory;

    private ServerMock server;
    private PlayerMock player;
    private SnapshotStore store;

    @BeforeEach
    void setUp() {
        assertDoesNotThrow(() -> {
            server = MockBukkit.mock();
            player = server.addPlayer("Viewer");
        });
        store = new SnapshotStore(directory);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void savingWritesTheFileBeforeThePlayerChanges() {
        ViewerRecovery recovery = recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE));
        givePlayerAState();

        recovery.save(player);

        assertTrue(store.exists(player.getUniqueId()));
        assertEquals(new ItemStack(Material.DIAMOND, 5), player.getInventory().getItem(0),
                "saving must not change the player");
    }

    @Test
    void leavingRestoresThePlayerAndDeletesTheFile() {
        ViewerRecovery recovery = recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE));
        Location original = givePlayerAState();
        PlayerSnapshot snapshot = recovery.save(player);
        enterPlayback();

        assertTrue(recovery.restore(player, snapshot));

        assertPlayerRestored(original);
        assertFalse(store.exists(player.getUniqueId()));
    }

    @Test
    void aCrashIsRestoredFromTheFileOnTheNextJoin() {
        Location original = givePlayerAState();
        recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE)).save(player);
        enterPlayback();

        // after the crash, a new plugin instance knows only the file
        ViewerRecovery afterCrash = recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE));
        assertTrue(afterCrash.recover(player));

        assertPlayerRestored(original);
        assertFalse(store.exists(player.getUniqueId()));
    }

    @Test
    void aFailedFacetKeepsTheFileForTheNextJoin() {
        List<SnapshotFacet<?>> facets = new ArrayList<>();
        facets.add(gameModeFacet());
        facets.add(new SnapshotFacet<Document>() {
            @Override
            public String id() {
                return "broken";
            }

            @Override
            public Codec<Document> codec() {
                return Codecs.DOCUMENT;
            }

            @Override
            public Document capture(Player ignored) {
                return Document.empty();
            }

            @Override
            public void restore(Player ignored, Document data) {
                throw new IllegalStateException("broken on purpose");
            }
        });
        ViewerRecovery recovery = recovery(new PlayerSnapshots(facets));
        player.setGameMode(GameMode.SURVIVAL);
        PlayerSnapshot snapshot = recovery.save(player);
        player.setGameMode(GameMode.ADVENTURE);

        assertFalse(recovery.restore(player, snapshot));

        assertEquals(GameMode.SURVIVAL, player.getGameMode(), "the other facets still come back");
        assertTrue(store.exists(player.getUniqueId()));
    }

    @Test
    void aPlayerWithAnUnrestoredFileCannotEnterAnotherPlayback() {
        ViewerRecovery recovery = recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE));
        recovery.save(player);

        assertThrows(IllegalStateException.class, () -> recovery.save(player));
    }

    @Test
    void aMissingWorldFallsBackToTheMainWorldSpawn() {
        ViewerRecovery recovery = recovery(PlayerSnapshots.standard(TestItemCodec.INSTANCE));
        var gone = server.addSimpleWorld("gone");
        player.teleport(new Location(gone, 10, 80, 10));
        PlayerSnapshot snapshot = recovery.save(player);
        player.teleport(new Location(server.getWorlds().getFirst(), 100, 90, 100));
        assertTrue(server.unloadWorld(gone, false));

        assertTrue(recovery.restore(player, snapshot));

        assertEquals(server.getWorlds().getFirst().getSpawnLocation(), player.getLocation());
    }

    private ViewerRecovery recovery(PlayerSnapshots snapshots) {
        return new ViewerRecovery(store, snapshots, Logger.getLogger("ViewerRecoveryTest"));
    }

    private Location givePlayerAState() {
        Location original = new Location(player.getWorld(), 10, 80, -5, 35, 15);
        player.teleport(original);
        player.setGameMode(GameMode.SURVIVAL);
        player.setHealth(17);
        player.setFoodLevel(13);
        player.setLevel(21);
        player.setAllowFlight(false);
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 5));
        return original;
    }

    /** What the viewer profile does to a player, in short. */
    private void enterPlayback() {
        new ViewerProfile(GameMode.ADVENTURE).apply(player);
        player.teleport(new Location(player.getWorld(), 100, 90, 100));
    }

    private void assertPlayerRestored(Location original) {
        assertEquals(original, player.getLocation());
        assertEquals(GameMode.SURVIVAL, player.getGameMode());
        assertEquals(17, player.getHealth());
        assertEquals(13, player.getFoodLevel());
        assertEquals(21, player.getLevel());
        assertFalse(player.getAllowFlight());
        assertTrue(player.hasGravity());
        assertFalse(player.isInvulnerable());
        assertEquals(new ItemStack(Material.DIAMOND, 5), player.getInventory().getItem(0));
    }

    record Mode(GameMode gameMode) {
    }

    private static SnapshotFacet<Mode> gameModeFacet() {
        return new SnapshotFacet<>() {
            @Override
            public String id() {
                return "gameMode";
            }

            @Override
            public Codec<Mode> codec() {
                return RecordCodec.of(Mode.class);
            }

            @Override
            public Mode capture(Player target) {
                return new Mode(target.getGameMode());
            }

            @Override
            public void restore(Player target, Mode mode) {
                target.setGameMode(mode.gameMode());
            }
        };
    }
}
