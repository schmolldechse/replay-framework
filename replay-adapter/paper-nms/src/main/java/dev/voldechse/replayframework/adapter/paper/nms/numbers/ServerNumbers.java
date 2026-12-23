package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryDataLoader;

/** The numbers of the running server, as a recording takes them along. */
public final class ServerNumbers {

    private static final String PLAY = "play.clientbound.";

    private ServerNumbers() {
    }

    /**
     * Names the packets and every registry the server tells its clients about
     * when they join. Those are the ones whose numbers are not fixed by the
     * version. They do not change while the server runs.
     */
    public static PayloadNumbers of(PacketRegistry packets, RegistryAccess registries) {
        Map<String, List<String>> named = new TreeMap<>();
        for (RegistryDataLoader.RegistryData<?> data : RegistryDataLoader.SYNCHRONIZED_REGISTRIES) {
            registries.lookup(data.key()).ifPresent(registry ->
                    named.put(data.key().identifier().toString(), names(registry)));
        }
        return new PayloadNumbers(packets(packets), named);
    }

    private static List<String> packets(PacketRegistry registry) {
        return registry.descriptors().stream()
                .filter(packet -> packet.phase() == PacketPhase.PLAY
                        && packet.direction() == PacketDescriptor.Direction.CLIENTBOUND)
                .sorted(Comparator.comparingInt(PacketDescriptor::packetId))
                .map(packet -> packet.typeName().substring(PLAY.length()))
                .toList();
    }

    /** The names of a registry in the order of its numbers. */
    static <T> List<String> names(Registry<T> registry) {
        List<String> names = new ArrayList<>(registry.size());
        for (T entry : registry) {
            names.add(String.valueOf(registry.getKey(entry)));
        }
        return names;
    }
}
