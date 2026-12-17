package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.Contributions;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes one contribution into the stream of a watch: its whole content when
 * it enters, its changes while it is there and its removal when it leaves.
 *
 * <p>{@link #send(Object)} is safe from any thread, everything else runs on
 * the server thread.</p>
 */
final class ContributionFeed {

    private static final Logger LOGGER = Logger.getLogger(ContributionFeed.class.getName());

    private final Contributions.Spec spec;
    private final Queue<Object> changes = new ConcurrentLinkedQueue<>();
    private boolean present;

    ContributionFeed(Contributions.Spec spec) {
        this.spec = Objects.requireNonNull(spec, "spec");
    }

    Contributions.Spec spec() {
        return spec;
    }

    void send(Object packet) {
        changes.add(Objects.requireNonNull(packet, "packet"));
    }

    /**
     * @param covers whether the watch covers a place
     * @param publish takes each packet to write
     */
    void tick(BiPredicate<String, dev.voldechse.replayframework.api.recording.BlockPosition> covers,
            Consumer<Object> publish) {
        boolean belongs = spec.position()
                .map(position -> covers.test(spec.world().orElseThrow().asString(), position.get()))
                .orElse(true);
        if (belongs && !present) {
            // The content as it is now holds every change made so far.
            changes.clear();
            present = true;
            read(spec.state()).forEach(publish);
        } else if (!belongs && present) {
            leave(publish);
        } else {
            for (Object change = changes.poll(); change != null; change = changes.poll()) {
                if (present) {
                    publish.accept(change);
                }
            }
        }
    }

    /** Writes what is still queued and the removal, when the content is there. */
    void leave(Consumer<Object> publish) {
        if (!present) {
            return;
        }
        for (Object change = changes.poll(); change != null; change = changes.poll()) {
            publish.accept(change);
        }
        present = false;
        read(spec.clear()).forEach(publish);
    }

    /** The content of a checkpoint; empty while it is not in the recording. */
    List<Contributions.Packet> state() {
        if (!present) {
            return List.of();
        }
        Optional<String> world = spec.world().map(key -> key.asString());
        List<Contributions.Packet> packets = new ArrayList<>();
        read(spec.state()).forEach(packet -> packets.add(new Contributions.Packet(world, spec.source(), packet)));
        return packets;
    }

    /** A failing plugin loses its content, not the recording. */
    private List<?> read(java.util.function.Supplier<List<?>> content) {
        try {
            return List.copyOf(content.get());
        } catch (RuntimeException failure) {
            LOGGER.log(Level.SEVERE, "Contribution " + spec.source() + " could not be read", failure);
            return List.of();
        }
    }
}
