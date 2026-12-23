package dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.adapter.paper.playback.ReplayIdentityMap;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerRewriter;
import dev.voldechse.replayframework.adapter.paper.playback.viewer.ViewerSimulation;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

/**
 * Version-local dispatch boundary that routes recorded frames through the
 * packet catalog. It never decodes or encodes blocked control packets.
 */
public final class NmsReplayPacketRewriter implements ViewerRewriter {

    private final ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> definitions;
    private final ReplayIdentityMap identities;
    private final Supplier<Vec3> listener;
    private final ViewerSimulation simulation = new ViewerSimulation();
    private final Map<Integer, EntityType<?>> recordedEntityTypes = new HashMap<>();

    /**
     * @param definitions the packets of the version
     * @param context the identity of the playback
     * @param reservedUuids UUIDs no replayed entity may get
     * @param reservedEntityIds entity IDs no replayed entity may get
     * @param listener where the viewer is now, from any thread
     */
    public NmsReplayPacketRewriter(
            ClientboundPacketDefinitionCatalog<NmsReplayPacketRewriter> definitions,
            PlaybackIdentityContext context,
            Set<UUID> reservedUuids,
            Set<Integer> reservedEntityIds,
            Supplier<Vec3> listener) {
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.identities = new ReplayIdentityMap(
                Objects.requireNonNull(context, "context"),
                Objects.requireNonNull(reservedUuids, "reservedUuids"),
                Objects.requireNonNull(reservedEntityIds, "reservedEntityIds"));
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    /** Where the viewer is now. */
    public Vec3 listener() {
        return listener.get();
    }

    @Override
    public PacketRewriteResult rewrite(
            RawPacketFrame frame,
            PacketDescriptor descriptor,
            PacketCodec<Object> codec) {
        return definitions.require(Objects.requireNonNull(descriptor, "descriptor").typeName())
                .handlePlayback(
                        Objects.requireNonNull(frame, "frame"),
                        descriptor,
                        Objects.requireNonNull(codec, "codec"),
                        this);
    }

    @Override
    public PacketCodec.EncodedPacket encode(
            Object rebuiltPacket,
            PacketDescriptor descriptor,
            PacketCodec<Object> codec) {
        return definitions.require(Objects.requireNonNull(descriptor, "descriptor").typeName())
                .encode(
                        Objects.requireNonNull(rebuiltPacket, "rebuiltPacket"),
                        descriptor,
                        Objects.requireNonNull(codec, "codec"));
    }

    /** Maps a recorded UUID into this playback session's isolated identity space. */
    public UUID mapUuid(UUID recordedId) {
        return identities.mapUuid(recordedId);
    }

    /** The name a replay team or objective has on the viewer's client. */
    public String mapScoreboardName(String recordedName) {
        return identities.mapScoreboardName(recordedName);
    }

    /** A team member or score owner in this playback session's identity space. */
    public String mapScoreboardEntry(String recordedEntry) {
        return identities.mapScoreboardEntry(recordedEntry);
    }

    /** Maps a recorded entity ID into this playback session's isolated ID space. */
    public int mapEntityId(int recordedId) {
        return identities.mapEntityId(recordedId);
    }

    /** Returns the recorded runtime ID behind a replay entity ID, when the replay uses it. */
    @Override
    public java.util.OptionalInt recordedEntityId(int replayId) {
        return identities.recordedEntityId(replayId);
    }

    /** Records the Paper entity type needed to interpret type-dependent metadata values. */
    public void trackEntityType(int recordedId, EntityType<?> entityType) {
        recordedEntityTypes.put(recordedId, Objects.requireNonNull(entityType, "entityType"));
    }

    /** Returns the recorded type of an entity whose spawn packet was replayed. */
    public Optional<EntityType<?>> recordedEntityType(int recordedId) {
        return Optional.ofNullable(recordedEntityTypes.get(recordedId));
    }

    /** Removes type information when the corresponding recorded entity despawns. */
    public void forgetEntityType(int recordedId) {
        recordedEntityTypes.remove(recordedId);
    }

    @Override
    public ViewerSimulation simulation() {
        return simulation;
    }

    @Override
    public void clear() {
        identities.clear();
        recordedEntityTypes.clear();
    }

    @Override
    public void resetView() {
        // Keep deterministic ID mappings for this playback session, but forget metadata types
        // because the next checkpoint snapshot rebuilds the viewer's entity set from scratch.
        recordedEntityTypes.clear();
    }
}
