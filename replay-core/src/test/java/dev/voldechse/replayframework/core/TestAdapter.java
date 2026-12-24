package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.replay.ReplayPackets;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.lang.reflect.Proxy;
import java.util.Objects;
import java.util.function.Consumer;

/** An adapter that only reads replays: it has every part, and those for recording and viewers must not be used. */
public class TestAdapter implements ReplayAdapter {

    private final AdapterDescriptor descriptor;
    private final PacketRegistry registry;
    private final ReplayPackets packets;

    public TestAdapter(AdapterDescriptor descriptor, PacketRegistry registry, ReplayPackets packets) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.packets = Objects.requireNonNull(packets, "packets");
    }

    @Override
    public final AdapterDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public final PacketRegistry packetRegistry() {
        return registry;
    }

    @Override
    public final ReplayPackets read(PayloadNumbers numbers, Consumer<MissingEntry> missing) {
        return packets;
    }

    @Override
    public CaptureBridge captureBridge() {
        return unused(CaptureBridge.class);
    }

    @Override
    public CheckpointEncoder checkpointEncoder() {
        return unused(CheckpointEncoder.class);
    }

    @Override
    public SceneObservation sceneObservation() {
        return unused(SceneObservation.class);
    }

    /** A part the adapter has to offer and no test calls. */
    private static <T> T unused(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, arguments) -> {
                    throw new AssertionError(method.getName() + " must not be called");
                }));
    }
}
