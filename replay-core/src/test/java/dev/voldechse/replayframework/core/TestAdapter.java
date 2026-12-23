package dev.voldechse.replayframework.core;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import java.lang.reflect.Proxy;
import java.util.Objects;
import org.bukkit.entity.Player;

/** An adapter that only reads replays: it has every part, and those for recording and viewers must not be used. */
public class TestAdapter implements ReplayAdapter {

    private final AdapterDescriptor descriptor;
    private final PacketRegistry registry;
    private final RecordedContent content;

    public TestAdapter(AdapterDescriptor descriptor, PacketRegistry registry, RecordedContent content) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.content = Objects.requireNonNull(content, "content");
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
    public final RecordedContent recordedContent() {
        return content;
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

    @Override
    public PlaybackBridge openPlayback(Player player) {
        throw new AssertionError("no viewer must be needed");
    }

    /** A part the adapter has to offer and no test calls. */
    private static <T> T unused(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, arguments) -> {
                    throw new AssertionError(method.getName() + " must not be called");
                }));
    }
}
