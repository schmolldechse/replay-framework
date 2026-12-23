package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The clientbound play packets of a replay by ID: their names, which its
 * manifest has, and their capture eligibility, which only the recording's
 * diagnostics know.
 */
public final class PacketNames {

    private final List<String> names;
    private final Map<Integer, Boolean> capturedFromTraffic = new HashMap<>();

    /**
     * @param names the packet names in the order of their IDs
     * @param diagnostics the recording diagnostics, when the replay has them
     */
    public PacketNames(List<String> names, Optional<RecordingDiagnostics> diagnostics) {
        this.names = List.copyOf(names);
        diagnostics.map(RecordingDiagnostics::packets).orElse(List.of()).forEach(packet -> {
            if (packet.capturedFromTraffic() != null) {
                capturedFromTraffic.put(packet.id(), packet.capturedFromTraffic());
            }
        });
    }

    /**
     * The name of a packet ID.
     *
     * @param id packet ID
     * @return its name, or {@code #id}
     */
    public String of(int id) {
        return id < names.size() ? names.get(id) : "#" + id;
    }

    /**
     * Whether the adapter may capture a packet type before user policy.
     *
     * @param id packet ID
     * @return the persisted flag, or empty when the replay does not say
     */
    public Optional<Boolean> capturedFromTraffic(int id) {
        return Optional.ofNullable(capturedFromTraffic.get(id));
    }
}
