package dev.voldechse.replayframework.studio.permission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class StudioPermissionMockBukkitTest {

    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void theServerKnowsEveryPermissionAndGivesItToOperatorsOnly() {
        StudioPermission.register(server.getPluginManager());
        // Studio was disabled and enabled again.
        StudioPermission.register(server.getPluginManager());

        var player = server.addPlayer();
        for (StudioPermission permission : StudioPermission.values()) {
            Permission known = server.getPluginManager().getPermission(permission.node());
            assertEquals(PermissionDefault.OP, known.getDefault(), permission.node());
            assertFalse(known.getDescription().isBlank(), permission.node());
            assertFalse(permission.heldBy(player), permission.node());
        }
        player.setOp(true);
        for (StudioPermission permission : StudioPermission.values()) {
            assertTrue(permission.heldBy(player), permission.node());
        }
    }
}
