package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.concurrent.CompletionStage;

/**
 * One replay opened for inspection. Segments are fetched from storage when a
 * query needs them; queries of one inspection run one after another.
 */
public interface PacketInspection extends AutoCloseable {

    /**
     * What can be queried.
     *
     * @return the tracks and packet types of the replay
     */
    InspectionOverview overview();

    /**
     * Lists packets of one track.
     *
     * @param query which packets
     * @return one page; it can be empty and still name a next position,
     *         because a page reads only a few segments
     */
    CompletionStage<PacketPage> packets(PacketQuery query);

    /**
     * One packet with its payload and, when the server can decode it, its
     * fields.
     *
     * @param ref a packet of a page
     * @return the packet
     */
    CompletionStage<PacketDetail> packet(PacketRef ref);

    /** Ends the inspection and removes its temporary files. */
    @Override
    void close();
}
