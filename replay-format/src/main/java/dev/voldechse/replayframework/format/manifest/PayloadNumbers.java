package dev.voldechse.replayframework.format.manifest;

import dev.voldechse.replayframework.format.track.TrackValidation;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The names for the numbers in the packets of a replay, in the order of the numbers.
 *
 * <p>A packet only contains numbers, for its own type and for biomes, enchantments and variants. A server numbers the
 * entries of its data packs when it starts, so an additional data pack changes the numbers. A client receives the names
 * when it joins. A replay stores them here.</p>
 *
 * <p>Registries that come with the Minecraft version, such as items and
 * blocks, are not listed: their numbers follow from the protocol version.</p>
 *
 * @param packets the identifiers of the clientbound PLAY packets, the packet with ID <i>n</i> is at position <i>n</i>
 * @param registries the entries of each registry by its identifier, the entry with number <i>n</i> is at position <i>n</i>
 */
public record PayloadNumbers(List<String> packets, Map<String, List<String>> registries) {

    /** Validates that every number has one name, and sorts the registries. */
    public PayloadNumbers {
        packets = names(packets, "packet");
        Map<String, List<String>> sorted = new TreeMap<>();
        Objects.requireNonNull(registries, "registries").forEach((registry, entries) -> sorted.put(
                TrackValidation.requireIdentifier(registry, "registry"), names(entries, "entry of " + registry)));
        registries = Collections.unmodifiableMap(sorted);
    }

    private static List<String> names(List<String> names, String what) {
        List<String> copy = List.copyOf(Objects.requireNonNull(names, what));
        Set<String> seen = new HashSet<>();
        for (String name : copy) {
            if (!seen.add(TrackValidation.requireIdentifier(name, what))) {
                throw new IllegalArgumentException(what + " has two numbers: " + name);
            }
        }
        return copy;
    }

    @Override
    public String toString() {
        return "PayloadNumbers[" + packets.size() + " packets, " + registries.size() + " registries]";
    }
}
