package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.Objects;

/**
 * Whether a world position belongs to a recording scope.
 *
 * <p>The checkpoint sources use it for online player state that no selected
 * chunk covers. A region recording must not add the state of a player outside
 * its regions, even when a dimension change put that player outside every
 * selected chunk at a barrier.</p>
 */
public final class ScopeMembership {

    private ScopeMembership() {
    }

    /**
     * Tests a live position with the same rule as packet scope filtering:
     * worlds limit the recording, regions require the floored block position
     * to be inside one of them, and an empty scope contains everything.
     */
    public static boolean contains(
            RecordingScope scope, String world, double x, double y, double z) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(world, "world");
        if (scope.worlds().isEmpty() && scope.regions().isEmpty()) {
            return true;
        }
        if (!scope.worlds().isEmpty()
                && scope.worlds().stream().noneMatch(key -> key.asString().equals(world))) {
            return false;
        }
        if (scope.regions().isEmpty()) {
            return true;
        }
        int blockX = floor(x);
        int blockY = floor(y);
        int blockZ = floor(z);
        for (CuboidRegion region : scope.regions()) {
            if (region.world().asString().equals(world)
                    && blockX >= region.min().x()
                    && blockX <= region.max().x()
                    && blockY >= region.min().y()
                    && blockY <= region.max().y()
                    && blockZ >= region.min().z()
                    && blockZ <= region.max().z()) {
                return true;
            }
        }
        return false;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
