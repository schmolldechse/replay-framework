package dev.voldechse.replayframework.adapter.paper.checkpoint;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import java.util.List;
import java.util.Objects;

/**
 * The detached state of one checkpoint barrier, as native packets that the
 * version's {@link CheckpointCodec} encodes off the server thread.
 *
 * @param opening the point at which state that cannot be spread was detached
 * @param closing the point at which the last chunk was detached, the
 *                checkpoint describes the state here once the frames of the
 *                window are folded in
 * @param contributions the state of each track, in the order in which the parts read it
 */
public record CheckpointSnapshot(
        CapturePoint opening, CapturePoint closing, List<Contribution> contributions) {

    public CheckpointSnapshot {
        Objects.requireNonNull(opening, "opening");
        Objects.requireNonNull(closing, "closing");
        contributions = List.copyOf(Objects.requireNonNull(contributions, "contributions"));
    }

    /**
     * The detached state of one track.
     *
     * @param target the track
     * @param packets its native packets
     */
    public record Contribution(TrackTarget target, Packets packets) {
        public Contribution {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(packets, "packets");
        }
    }

    /** Native packets, by how they are ordered and encoded. */
    public sealed interface Packets {
    }

    /**
     * Packets of a scene, ordered by the family and target of their blueprints.
     *
     * @param packets the packets with their blueprint metadata
     */
    public record ScenePackets(List<PacketBlueprint> packets) implements Packets {
        public ScenePackets {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }

    /**
     * The chunks of a terrain. Each is a part of its own, ordered like a scene.
     *
     * @param chunks the chunks, in checkpoint order
     */
    public record ChunkPackets(List<Chunk> chunks) implements Packets {
        public ChunkPackets {
            chunks = List.copyOf(Objects.requireNonNull(chunks, "chunks"));
        }

        /**
         * One chunk.
         *
         * @param chunk where it is
         * @param packets its packets with their blueprint metadata
         */
        public record Chunk(ChunkRef chunk, List<PacketBlueprint> packets) {
            public Chunk {
                Objects.requireNonNull(chunk, "chunk");
                packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
            }
        }
    }

    /**
     * Packets of a state that no scene shows, in the order in which they were read.
     *
     * @param packets the native packets
     */
    public record StatePackets(List<Object> packets) implements Packets {
        public StatePackets {
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }

    /**
     * The complete state of one subject.
     *
     * @param subject the subject and its display metadata
     * @param packets the native packets that restore its state, in order
     */
    public record Subject(CaptureSubject subject, List<Object> packets) {
        public Subject {
            Objects.requireNonNull(subject, "subject");
            packets = List.copyOf(Objects.requireNonNull(packets, "packets"));
        }
    }
}
