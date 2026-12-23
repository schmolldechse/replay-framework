package dev.voldechse.replayframework.adapter.paper.argus.platform;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Everything Argus needs from one Minecraft version.
 *
 * <p>Placement, merging and lifecycle are shared by all adapters. A new
 * adapter implements this interface and nothing else.</p>
 */
public interface ArgusPlatform {

    /**
     * Opens an eye. Every packet the server sends to it is passed to
     * {@code packets} as a native packet object on the server thread.
     */
    ArgusEye openEye(EyeSpec spec, Consumer<Object> packets);

    /** Returns the packets inside a bundle, or the packet itself. */
    List<Object> unbundle(Object packet);

    /** Returns the definition of a native packet, or empty when it is never captured. */
    Optional<ClientboundPacketDefinition<?>> definition(Object packet);

    /** Builds the native packet that unloads one chunk. */
    Object forgetChunk(int chunkX, int chunkZ);

    /** Builds the native packet that removes entities. */
    Object removeEntities(int[] entityIds);

    /** Builds the native packets for the status effects an entity has now; none when it has none. */
    List<Object> effects(String world, int entityId);

    /**
     * Returns the smallest horizontal distance, in blocks, within which the
     * entity tracker of a world pairs every entity type with a recipient.
     */
    int trackingRangeBlocks(String world);

    /**
     * The values of a world that Argus samples because no eye receives them.
     *
     * @param coverage what the watch that follows them sees right now
     */
    List<WatchValue<?>> worldValues(String world, Supplier<Coverage> coverage);

    /**
     * The values of the whole server, such as the player list and the
     * scoreboard.
     *
     * @param coverage what the watch that follows them sees right now
     * @param scoreboard the scoreboard of its scene
     */
    List<WatchValue<?>> serverValues(Supplier<Coverage> coverage, ScoreboardSource scoreboard);

    /** Returns every online player, read on the server thread. */
    List<PlayerAnchor> players();

    /**
     * Looks at the subjects with state of their own inside the areas of one
     * world: its players and the entities whose state no client receives
     * without opening them, such as the inventory of a llama. Every subject is
     * in the list every tick; a sample says whether its state may have changed.
     *
     * @param changed whether the server changed an object, such as an inventory
     */
    List<SubjectSample> subjects(String world, Collection<Coverage.Area> areas, Predicate<Object> changed);

    /**
     * Looks at the blocks of one chunk with state the scene does not show,
     * such as chests and their contents. Empty when the chunk is not loaded;
     * a chunk is never loaded for this.
     */
    Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ);

    /**
     * Looks at one block. Empty when no block with state is there, or its
     * chunk is not loaded.
     */
    Optional<BlockSample> blockState(String world, BlockPosition position);

    /** Whether the chunk is loaded. */
    boolean chunkLoaded(String world, int chunkX, int chunkZ);

    /** Builds the native packet that records that a block with state is gone. */
    Object blockStateRemoved(BlockPosition position);
}
