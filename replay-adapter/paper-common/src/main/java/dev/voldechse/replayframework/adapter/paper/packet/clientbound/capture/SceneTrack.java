package dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import java.util.Optional;

/** The scene track a packet definition writes to. */
public enum SceneTrack {

    /**
     * The scene of every world: packets that concern no place, such as a
     * tab-list entry or public chat.
     */
    GLOBAL {
        @Override
        public TrackTarget target(Optional<String> world) {
            return new TrackTarget.Global();
        }
    },

    /** The chunks, blocks and light of the world the packet was sent in. */
    TERRAIN {
        @Override
        public TrackTarget target(Optional<String> world) {
            return new TrackTarget.Terrain(required(world));
        }
    },

    /** Everything else of the world the packet was sent in. */
    WORLD {
        @Override
        public TrackTarget target(Optional<String> world) {
            return new TrackTarget.World(required(world));
        }
    };

    /**
     * The target of one packet.
     *
     * @param world the world the packet was sent in
     * @throws IncompatibleAdapterException when the track needs a world and the packet has none
     */
    public abstract TrackTarget target(Optional<String> world);

    private static String required(Optional<String> world) {
        return world.orElseThrow(() -> new IncompatibleAdapterException("a scene packet names no world"));
    }
}
