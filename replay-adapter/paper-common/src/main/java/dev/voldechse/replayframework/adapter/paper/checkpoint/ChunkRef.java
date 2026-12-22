package dev.voldechse.replayframework.adapter.paper.checkpoint;

import java.util.Comparator;

/**
 * One chunk of a checkpoint, by world and chunk coordinates.
 *
 * @param worldKey the world key
 * @param x the chunk's x coordinate
 * @param z the chunk's z coordinate
 */
public record ChunkRef(String worldKey, int x, int z) {

    /** Orders chunks by world, then x, then z, as the checkpoint lists them. */
    public static final Comparator<ChunkRef> ORDER = Comparator
            .comparing(ChunkRef::worldKey)
            .thenComparingInt(ChunkRef::x)
            .thenComparingInt(ChunkRef::z);

    public ChunkRef {
        worldKey = StableText.require(worldKey, "worldKey");
    }

    /** The chunk within its world, as one number. */
    public long key() {
        return (long) x << 32 | z & 0xFFFF_FFFFL;
    }
}
