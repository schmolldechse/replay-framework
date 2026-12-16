package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Names and capture eligibility of the clientbound play packets by ID, from
 * the recording's diagnostics; without them a packet shows its ID and its
 * eligibility is unknown.
 */
public final class PacketNames {

    /** No names: every packet shows its ID and no capture policy is known. */
    public static final PacketNames NONE = new PacketNames(Map.of());

    private static final String PREFIX = "play.clientbound.";

    private final Map<Integer, Type> types;

    private PacketNames(Map<Integer, Type> types) {
        this.types = Map.copyOf(types);
    }

    /**
     * Takes the names and capture eligibility from the packet table of the
     * diagnostics.
     *
     * @param diagnostics the recording diagnostics, when the replay has them
     * @return the packet table
     */
    public static PacketNames of(Optional<RecordingDiagnostics> diagnostics) {
        if (diagnostics.isEmpty() || diagnostics.get().packets() == null) {
            return NONE;
        }
        Map<Integer, Type> types = new HashMap<>();
        for (RecordingDiagnostics.PacketType packet : diagnostics.get().packets()) {
            String name = packet.name();
            types.put(packet.id(), new Type(
                    name == null
                            ? "#" + packet.id()
                            : name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name,
                    packet.capturedFromTraffic()));
        }
        return new PacketNames(types);
    }

    /**
     * The name of a packet ID.
     *
     * @param id packet ID
     * @return its name, or {@code #id}
     */
    public String of(int id) {
        Type type = types.get(id);
        return type == null ? "#" + id : type.name();
    }

    /**
     * Whether the adapter may capture a packet type before user policy.
     *
     * @param id packet ID
     * @return the persisted flag, or empty when the diagnostics predate it
     */
    public Optional<Boolean> capturedFromTraffic(int id) {
        Type type = types.get(id);
        return type == null ? Optional.empty() : Optional.ofNullable(type.capturedFromTraffic());
    }

    private record Type(String name, Boolean capturedFromTraffic) {
    }
}
