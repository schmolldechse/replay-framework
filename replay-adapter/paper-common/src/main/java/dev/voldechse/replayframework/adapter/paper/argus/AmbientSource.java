package dev.voldechse.replayframework.adapter.paper.argus;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Follows the ambient values of one world, which Argus cannot see through an
 * eye. The first look returns every value completely, so a world that joins a
 * recording is right from then on; later looks return what changed.
 *
 * <p>Not thread-safe; used on the server thread only.</p>
 */
final class AmbientSource {

    private final List<Followed<?>> values;

    AmbientSource(List<AmbientValue<?>> values) {
        this.values = Objects.requireNonNull(values, "values").stream()
                .<Followed<?>>map(value -> new Followed<>(value))
                .toList();
    }

    /** Returns the packets to record. Called once per server tick. */
    List<Object> sample() {
        List<Object> packets = new ArrayList<>();
        values.forEach(value -> value.sample(packets));
        return packets;
    }

    private static final class Followed<S> {

        private final AmbientValue<S> value;
        private S sent;

        private Followed(AmbientValue<S> value) {
            this.value = Objects.requireNonNull(value, "value");
        }

        private void sample(List<Object> packets) {
            S current = value.read();
            if (sent == null || value.changed(sent, current)) {
                sent = current;
                packets.addAll(value.packets(current));
            }
        }
    }
}
