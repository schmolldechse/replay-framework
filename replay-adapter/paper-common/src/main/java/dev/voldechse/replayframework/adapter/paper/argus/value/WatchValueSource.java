package dev.voldechse.replayframework.adapter.paper.argus.value;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Follows the values of one watch or one of its worlds that Argus cannot see
 * through an eye. The first look returns every value completely, so what joins
 * a recording is right from then on; later looks return what changed.
 *
 * <p>Not thread-safe; used on the server thread only.</p>
 */
public final class WatchValueSource {

    private final List<Followed<?>> values;

    public WatchValueSource(List<WatchValue<?>> values) {
        this.values = Objects.requireNonNull(values, "values").stream()
                .<Followed<?>>map(value -> new Followed<>(value))
                .toList();
    }

    /** Returns the packets to record. Called once per server tick. */
    public List<Object> sample() {
        List<Object> packets = new ArrayList<>();
        values.forEach(value -> value.sample(packets));
        return packets;
    }

    /** Returns the packets that remove the values once they are no longer followed. */
    public List<Object> leave() {
        List<Object> packets = new ArrayList<>();
        values.forEach(value -> value.leave(packets));
        return packets;
    }

    private static final class Followed<S> {

        private final WatchValue<S> value;
        private S sent;

        private Followed(WatchValue<S> value) {
            this.value = Objects.requireNonNull(value, "value");
        }

        private void sample(List<Object> packets) {
            S current = value.read();
            List<Object> next = sent == null ? value.packets(current) : value.changes(sent, current);
            if (sent == null || !next.isEmpty()) {
                sent = current;
                packets.addAll(next);
            } else {
                sent = value.kept(sent, current);
            }
        }

        private void leave(List<Object> packets) {
            if (sent != null) {
                packets.addAll(value.leaving(sent));
                sent = null;
            }
        }
    }
}
