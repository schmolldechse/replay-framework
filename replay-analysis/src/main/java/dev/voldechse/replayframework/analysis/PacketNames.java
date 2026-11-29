package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Names of the clientbound play packets by ID, from the recording's
 * diagnostics; without them a packet shows its ID.
 */
public final class PacketNames {

    /** No names: every packet shows its ID. */
    public static final PacketNames NONE = new PacketNames(Map.of());

    private static final String PREFIX = "play.clientbound.";

    private final Map<Integer, String> names;

    private PacketNames(Map<Integer, String> names) {
        this.names = Map.copyOf(names);
    }

    /**
     * Takes the names from the packet table of the diagnostics.
     *
     * @param diagnostics the recording diagnostics, when the replay has them
     * @return the names
     */
    public static PacketNames of(Optional<RecordingDiagnostics> diagnostics) {
        if (diagnostics.isEmpty() || diagnostics.get().packets() == null) {
            return NONE;
        }
        Map<Integer, String> names = new HashMap<>();
        for (RecordingDiagnostics.PacketType packet : diagnostics.get().packets()) {
            String name = packet.name();
            names.put(packet.id(), name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name);
        }
        return new PacketNames(names);
    }

    /**
     * The name of a packet ID.
     *
     * @param id packet ID
     * @return its name, or {@code #id}
     */
    public String of(int id) {
        return names.getOrDefault(id, "#" + id);
    }
}
