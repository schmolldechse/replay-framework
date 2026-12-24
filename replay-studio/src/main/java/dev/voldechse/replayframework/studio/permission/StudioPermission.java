package dev.voldechse.replayframework.studio.permission;

import java.util.Objects;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;

/**
 * The permissions of Replay Studio, all of them. Each one names something a
 * player can do or see, not a command: every way to it asks for the same one.
 * Operators have them all, everybody else has none until they are given.
 */
public enum StudioPermission {
    /** The list of replays and the details of each. */
    LIST("replay.list", "See the available replays and their details"),
    /** Replays in the list that cannot be played. */
    LIST_UNAVAILABLE("replay.list.unavailable", "See failed and unfinished replays in the list"),
    /** Watching a replay, with everything that controls the own playback. */
    PLAY("replay.play", "Watch replays and control the own playback"),
    /** Starting a recording. */
    RECORD_START("replay.record.start", "Start a recording"),
    /** Ending a recording. */
    RECORD_STOP("replay.record.stop", "Stop a recording"),
    /** Deleting a replay permanently. */
    DELETE("replay.delete", "Delete replays for good"),
    /** The metadata values of a replay and their history. */
    METADATA_READ("replay.metadata.read", "Read the metadata of replays and its history"),
    /** Changing the metadata of a replay. */
    METADATA_WRITE("replay.metadata.write", "Change the metadata of replays"),
    /** Creating a diagnostics report. */
    REPORT("replay.report", "Create diagnostics reports of replays"),
    /** Reading the packets of a replay. */
    INSPECT("replay.inspect", "Read every packet of a replay, chat and inventories included"),
    /** The measurements of running recordings and playbacks. */
    DEBUG("replay.debug", "See the measurements of recordings and playbacks");

    private final String node;
    private final String description;

    StudioPermission(String node, String description) {
        this.node = node;
        this.description = description;
    }

    /** Registers every permission, so that permission plugins can list them. */
    public static void register(PluginManager plugins) {
        for (StudioPermission permission : values()) {
            // Still known after Studio was disabled and enabled again.
            if (plugins.getPermission(permission.node) == null) {
                plugins.addPermission(new Permission(
                        permission.node, permission.description, PermissionDefault.OP));
            }
        }
    }

    /** The name permission plugins use. */
    public String node() {
        return node;
    }

    /** Whether the player or console has this permission. */
    public boolean heldBy(Permissible who) {
        return Objects.requireNonNull(who, "who").hasPermission(node);
    }
}
