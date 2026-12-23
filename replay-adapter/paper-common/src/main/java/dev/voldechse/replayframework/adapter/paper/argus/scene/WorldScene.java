package dev.voldechse.replayframework.adapter.paper.argus.scene;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusServices;
import dev.voldechse.replayframework.adapter.paper.argus.sink.WorldSceneSink;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValueSource;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.SceneMembership;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The merged scene of one watch in one world: its eyes, their reference
 * counts and the world's sampled values.
 *
 * <p>Not thread-safe; used on the server thread only.</p>
 */
public final class WorldScene {

    private final ArgusServices services;
    private final WorldSceneSink sink;
    private final UUID observationId;
    private final String world;
    private final UUID sceneId = UUID.randomUUID();
    private final ArgusScene scene = new ArgusScene();
    private final WatchValueSource values;
    private final Map<UUID, OpenEye> eyes = new LinkedHashMap<>();

    public WorldScene(
            ArgusServices services,
            WorldSceneSink sink,
            UUID observationId,
            String world,
            Supplier<Coverage> coverage) {
        this.services = services;
        this.sink = Objects.requireNonNull(sink, "sink");
        this.observationId = observationId;
        this.world = world;
        this.values = new WatchValueSource(services.platform().worldValues(world, coverage));
    }

    String world() {
        return world;
    }

    public boolean isEmpty() {
        return eyes.isEmpty();
    }

    /** The current position and view of every open eye. */
    public List<EyeSpec> eyes() {
        return eyes.values().stream().map(OpenEye::spec).toList();
    }

    /** Opens an eye and returns its identity within this scene. */
    public UUID openEye(EyeSpec spec) {
        UUID eyeId = UUID.randomUUID();
        ArgusEye eye = services.platform().openEye(spec, packet -> observe(eyeId, packet));
        eyes.put(eyeId, new OpenEye(eye, spec));
        return eyeId;
    }

    /** Moves an eye; its view follows on the next ticks. */
    public void moveEye(UUID eyeId, double x, double y, double z) {
        OpenEye open = eyes.get(eyeId);
        if (open == null) {
            return;
        }
        EyeSpec spec = open.spec();
        if (spec.x() == x && spec.y() == y && spec.z() == z) {
            return;
        }
        open.eye().moveTo(x, y, z);
        eyes.put(eyeId, new OpenEye(open.eye(), new EyeSpec(spec.world(), x, y, z, spec.viewDistance())));
    }

    /** Closes an eye and publishes the unloads of everything only it was holding. */
    public void closeEye(UUID eyeId) {
        OpenEye open = eyes.remove(eyeId);
        if (open == null) {
            return;
        }
        // Close first: the eye must not report its own teardown.
        open.eye().close();
        ArgusScene.Released released = scene.release(eyeId);
        for (ArgusScene.ChunkPosition chunk : released.chunks()) {
            publish(services.platform().forgetChunk(chunk.x(), chunk.z()));
        }
        if (released.entityIds().length > 0) {
            publish(services.platform().removeEntities(released.entityIds()));
        }
        if (eyes.isEmpty()) {
            values.leave().forEach(this::publish);
            sink.sceneClosed(sceneId);
        }
    }

    /** Closes every eye and publishes the unloads of the whole scene. */
    public void closeAll() {
        new ArrayList<>(eyes.keySet()).forEach(this::closeEye);
    }

    /** Closes every eye without publishing anything; for shutdown. */
    public void closeQuietly() {
        for (OpenEye open : eyes.values()) {
            try {
                open.eye().close();
            } catch (RuntimeException ignored) {
                // Shutdown must reach every eye.
            }
        }
        eyes.clear();
    }

    public void tick() {
        eyes.values().forEach(open -> open.eye().tick());
        values.sample().forEach(this::publish);
    }

    /** Publishes a change of an entity no eye receives, while the scene shows the entity. */
    public void entityChanged(int entityId, List<Object> packets) {
        if (scene.holdsEntity(entityId)) {
            packets.forEach(this::publish);
        }
    }

    void publish(Object packet) {
        sink.publish(observationId, sceneId, world, packet);
    }

    /** Entry point for every packet an eye receives; must not throw into the server. */
    private void observe(UUID eye, Object packet) {
        if (services.closed().getAsBoolean()) {
            return;
        }
        try {
            List<Object> parts = services.platform().unbundle(packet);
            for (Object part : parts) {
                if (!merge(eye, part) && parts.size() > 1) {
                    // A bundle pairs an entity with its initial state. When
                    // another eye already holds the entity, the rest of the
                    // bundle repeats known state.
                    return;
                }
            }
        } catch (Throwable failure) {
            services.failureHandler().accept(failure);
        }
    }

    /** @return {@code false} only when an entity spawn was a duplicate */
    private boolean merge(UUID eye, Object packet) {
        Optional<ClientboundPacketDefinition<?>> definition = services.platform().definition(packet);
        if (definition.isEmpty()) {
            return true;
        }
        switch (definition.get().distribution()) {
            case VIEW_LOCAL -> { }
            case PLAYER_ONLY -> {
                // A loop over every player the server knows also reaches the
                // eye, one packet object per recipient. The ears and the
                // server hook are the only source of these packets.
            }
            case BROADCAST -> {
                if (scene.broadcast(eye, packet, services.serverTick().getAsLong())) {
                    publish(packet);
                }
            }
            case VIEW_MEMBERSHIP -> {
                return mergeMembership(eye, packet, definition.get().sceneMembership(packet));
            }
        }
        return true;
    }

    private boolean mergeMembership(UUID eye, Object packet, SceneMembership membership) {
        switch (membership.kind()) {
            case CHUNK_GAINED -> {
                if (scene.chunkGained(eye, membership.chunkX(), membership.chunkZ())) {
                    publish(packet);
                }
            }
            case CHUNK_LOST -> {
                if (scene.chunkLost(eye, membership.chunkX(), membership.chunkZ())) {
                    publish(packet);
                }
            }
            case ENTITY_GAINED -> {
                int entityId = membership.entityIds()[0];
                if (!scene.entityGained(eye, entityId)) {
                    return false;
                }
                publish(packet);
                // The server pairs an eye with an entity without a word about its effects.
                services.platform().effects(world, entityId).forEach(this::publish);
            }
            case ENTITIES_LOST -> {
                int[] all = membership.entityIds();
                int[] gone = scene.entitiesLost(eye, all);
                if (gone.length == all.length) {
                    publish(packet);
                } else if (gone.length > 0) {
                    publish(services.platform().removeEntities(gone));
                }
            }
        }
        return true;
    }

    private record OpenEye(ArgusEye eye, EyeSpec spec) {}
}
