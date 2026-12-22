package dev.voldechse.replayframework.adapter.paper.protocol;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.format.PacketPhase;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Immutable packet registry built from a version adapter's protocol snapshot.
 *
 * <p>The adapter names every PLAY clientbound packet of its version, and the
 * running server must have exactly these: this, and not a version number,
 * decides whether the adapter fits a hotfix. The numeric IDs are the
 * server's. Packets of the other phases are connection control.</p>
 */
public final class PaperPacketRegistry implements PacketRegistry {

    private final PacketRegistry delegate;

    private PaperPacketRegistry(PacketRegistry delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Validates a snapshot against an adapter's catalog and builds the registry.
     *
     * @param snapshot live protocol snapshot
     * @param codecKeyPrefix the adapter's codec key prefix, for example {@code "paper-26.2/"}
     * @param catalog the adapter's clientbound PLAY definitions
     * @return the registry
     * @throws IncompatibleAdapterException naming the packets when the server's and the adapter's differ
     */
    public static PaperPacketRegistry fromSnapshot(
            ProtocolSnapshot snapshot,
            String codecKeyPrefix,
            ClientboundPacketDefinitionCatalog<?> catalog) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(codecKeyPrefix, "codecKeyPrefix");
        Objects.requireNonNull(catalog, "catalog");
        requireSamePackets(snapshot, catalog);

        List<PacketDescriptor> descriptors = new ArrayList<>(snapshot.clientboundPackets().size());
        for (ProtocolPacket packet : snapshot.clientboundPackets()) {
            validatePacket(packet);
            PacketClassification classification = classificationFor(packet, catalog);
            boolean capturedFromTraffic = packet.phase() == PacketPhase.PLAY
                    && catalog.require(packet.typeName()).captureDisposition().captures();
            String expectedCodecKey = codecKeyPrefix + packet.typeName();
            if (!expectedCodecKey.equals(packet.codecKey())) {
                throw new IncompatibleAdapterException(
                        "Paper packet codec key mismatch for " + packet.typeName());
            }
            try {
                descriptors.add(new PacketDescriptor(
                        packet.typeName(),
                        packet.phase(),
                        packet.direction(),
                        packet.packetId(),
                        classification.disposition(),
                        capturedFromTraffic,
                        classification.replayable(),
                        classification.checkpointRelevant(),
                        packet.codecKey(),
                        classification.playbackScope()));
            } catch (IllegalArgumentException exception) {
                throw new IncompatibleAdapterException(
                        "invalid Paper packet descriptor for " + packet.typeName(), exception);
            }
        }

        try {
            return new PaperPacketRegistry(PacketRegistry.of(descriptors));
        } catch (IllegalArgumentException exception) {
            throw new IncompatibleAdapterException(
                    "Paper clientbound packet registry is not unique", exception);
        }
    }

    private static void requireSamePackets(
            ProtocolSnapshot snapshot, ClientboundPacketDefinitionCatalog<?> catalog) {
        SortedSet<String> undefined = snapshot.clientboundPackets().stream()
                .filter(packet -> packet.phase() == PacketPhase.PLAY)
                .map(ProtocolPacket::typeName)
                .collect(Collectors.toCollection(TreeSet::new));
        SortedSet<String> absent = catalog.definitions().stream()
                .map(ClientboundPacketDefinition::typeName)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> shared = Set.copyOf(undefined);
        undefined.removeAll(absent);
        absent.removeAll(shared);
        if (!undefined.isEmpty() || !absent.isEmpty()) {
            throw new IncompatibleAdapterException("Minecraft " + snapshot.minecraftVersion()
                    + " has other packets than this adapter defines; unknown to the adapter: " + undefined
                    + ", missing on the server: " + absent);
        }
    }

    private static PacketClassification classificationFor(
            ProtocolPacket packet,
            ClientboundPacketDefinitionCatalog<?> catalog) {
        if (packet.phase() != PacketPhase.PLAY) {
            return PacketClassification.control();
        }
        return catalog.require(packet.typeName()).classification();
    }

    private static void validatePacket(ProtocolPacket packet) {
        if (packet == null
                || packet.direction() != PacketDescriptor.Direction.CLIENTBOUND
                || packet.packetId() < 0) {
            throw new IncompatibleAdapterException(
                    "Paper snapshot contains an invalid clientbound packet");
        }
    }

    @Override
    public List<PacketDescriptor> descriptors() {
        return delegate.descriptors();
    }

    @Override
    public Optional<PacketDescriptor> find(
            PacketPhase phase,
            PacketDescriptor.Direction direction,
            int packetId) {
        return delegate.find(phase, direction, packetId);
    }

    @Override
    public Optional<PacketDescriptor> find(String typeName) {
        return delegate.find(typeName);
    }

    @Override
    public boolean capturedFromTraffic(
            PacketPhase phase,
            PacketDescriptor.Direction direction,
            int packetId) {
        return delegate.capturedFromTraffic(phase, direction, packetId);
    }

    @Override
    public boolean replayAllowed(
            PacketPhase phase,
            PacketDescriptor.Direction direction,
            int packetId) {
        return delegate.replayAllowed(phase, direction, packetId);
    }

    @Override
    public String fingerprint() {
        return delegate.fingerprint();
    }
}
