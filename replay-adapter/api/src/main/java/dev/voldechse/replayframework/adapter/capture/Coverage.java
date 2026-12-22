package dev.voldechse.replayframework.adapter.capture;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What a recording sees right now: rectangles over the full height of their
 * worlds. Without any it sees nothing.
 *
 * <p>This is not the scope that was requested. A scope that names a world
 * follows players through it; while none of them is there, nothing of that
 * world is seen. Whatever belongs to a recording by its place is measured
 * against its coverage: packets the server sends around a position, the
 * subjects and containers whose state is kept, and what a checkpoint holds.
 * A checkpoint therefore describes the area the stream after it describes.</p>
 *
 * @param areas the seen areas; they may overlap
 */
public record Coverage(List<Area> areas) {

    /** The coverage of a recording that sees nothing. */
    public static final Coverage NOTHING = new Coverage(List.of());

    public Coverage {
        areas = List.copyOf(Objects.requireNonNull(areas, "areas"));
    }

    /** The worlds of which anything is seen. */
    public Set<String> worlds() {
        Set<String> worlds = new LinkedHashSet<>();
        areas.forEach(area -> worlds.add(area.world()));
        return worlds;
    }

    /** The seen areas of one world. */
    public List<Area> areas(String world) {
        return areas.stream().filter(area -> area.world().equals(world)).toList();
    }

    /** Whether anything of the world is seen. */
    public boolean contains(String world) {
        return areas.stream().anyMatch(area -> area.world().equals(world));
    }

    /** Whether a position is seen; a position belongs to the block it is in. */
    public boolean contains(String world, double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        return areas.stream().anyMatch(area -> area.world().equals(world) && area.contains(blockX, blockZ));
    }

    /**
     * A rectangle of blocks over the full height of a world.
     *
     * @param world the namespaced world key
     * @param minX the lowest block X
     * @param minZ the lowest block Z
     * @param maxX the highest block X, inclusive
     * @param maxZ the highest block Z, inclusive
     */
    public record Area(String world, int minX, int minZ, int maxX, int maxZ) {
        public Area {
            Objects.requireNonNull(world, "world");
            if (maxX < minX || maxZ < minZ) {
                throw new IllegalArgumentException("an area ends before it starts");
            }
        }

        private boolean contains(int blockX, int blockZ) {
            return blockX >= minX && blockX <= maxX && blockZ >= minZ && blockZ <= maxZ;
        }

        /** Whether the area reaches into a chunk. */
        public boolean touchesChunk(int chunkX, int chunkZ) {
            return chunkX >= minX >> 4 && chunkX <= maxX >> 4 && chunkZ >= minZ >> 4 && chunkZ <= maxZ >> 4;
        }
    }
}
