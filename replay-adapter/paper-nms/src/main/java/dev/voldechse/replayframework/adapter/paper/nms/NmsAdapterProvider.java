package dev.voldechse.replayframework.adapter.paper.nms;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.paper.capture.PaperCaptureBridge;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointAssembler;
import dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot.BukkitSnapshotServer;
import dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot.CheckpointSnapshotter;
import dev.voldechse.replayframework.adapter.paper.nms.capture.NmsCaptureHooks;
import dev.voldechse.replayframework.adapter.paper.nms.capture.PaperConnectionAccessor;
import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NativePacketCodec;
import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NmsSnapshotProvider;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.ServerNumbers;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsProtocolIntrospector;
import dev.voldechse.replayframework.adapter.paper.nms.replay.NmsReplayPackets;
import dev.voldechse.replayframework.adapter.paper.nms.version.AdapterVersion;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.protocol.ProtocolSnapshot;
import dev.voldechse.replayframework.adapter.provider.PaperAdapterHandle;
import dev.voldechse.replayframework.adapter.provider.PaperAdapterProvider;
import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;
import org.bukkit.plugin.java.JavaPlugin;

/** Puts the adapter of a Minecraft version together. */
public abstract class NmsAdapterProvider implements PaperAdapterProvider {

    private final AdapterVersion version;

    /** @param version what the version module brings */
    protected NmsAdapterProvider(AdapterVersion version) {
        this.version = Objects.requireNonNull(version, "version");
    }

    @Override
    public final List<TestedRelease> testedReleases() {
        return version.testedReleases();
    }

    @Override
    public final PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler) {
        Objects.requireNonNull(checkpointTickBudget, "checkpointTickBudget");
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(playbackFailureHandler, "playbackFailureHandler");
        RegistryAccess registries = MinecraftServer.getServer().registryAccess();
        ProtocolSnapshot protocol = new NmsProtocolIntrospector().inspect();
        PaperPacketRegistry registry = NmsPacketRegistry.fromSnapshot(version, protocol);
        PaperConnectionAccessor accessor = new PaperConnectionAccessor();
        CheckpointSnapshotter snapshotter = null;
        NativePacketCodec nativePacketCodec = null;
        ExecutorService checkpointExecutor = null;
        try {
            nativePacketCodec = NativePacketCodec.create(registry, version.packets(), registries);
            PaperCaptureBridge captureBridge = new PaperCaptureBridge(
                    plugin, new NmsCaptureHooks(accessor, registry, nativePacketCodec, version));
            snapshotter = new CheckpointSnapshotter(
                    new NmsSnapshotProvider(plugin.getServer(), captureBridge.bossBars(), version.minecraft()),
                    new BukkitSnapshotServer(plugin),
                    captureBridge::checkpointCapturePoint,
                    checkpointTickBudget);
            checkpointExecutor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(128),
                    Thread.ofPlatform().name("replay-checkpoint-", 0).factory(),
                    new ThreadPoolExecutor.AbortPolicy());
            CheckpointAssembler checkpointEncoder = new CheckpointAssembler(
                    registry, version.packets(), snapshotter, nativePacketCodec,
                    checkpointExecutor);
            NmsReplayAdapter adapter = new NmsReplayAdapter(
                    new AdapterDescriptor(
                            version.adapterId(),
                            protocol.protocolVersion(),
                            version.payloadVersion(),
                            ServerNumbers.of(registry, registries),
                            version.payloadVersion(),
                            version.testedReleases().stream()
                                    .map(TestedRelease::protocolVersion)
                                    .collect(Collectors.toUnmodifiableSet())),
                    captureBridge,
                    checkpointEncoder,
                    new NmsReplayPackets.Server(version, registries, registry, accessor, playbackFailureHandler));
            return new Handle(adapter, snapshotter, nativePacketCodec, checkpointExecutor);
        } catch (Throwable failure) {
            try {
                closeResources(snapshotter, nativePacketCodec, checkpointExecutor);
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private static void closeResources(
            CheckpointSnapshotter snapshotter,
            NativePacketCodec nativePacketCodec,
            ExecutorService checkpointExecutor) {
        try {
            if (snapshotter != null) {
                snapshotter.close();
            }
        } finally {
            try {
                if (nativePacketCodec != null) {
                    nativePacketCodec.close();
                }
            } finally {
                if (checkpointExecutor != null) {
                    checkpointExecutor.shutdownNow();
                }
            }
        }
    }

    private static final class Handle implements PaperAdapterHandle {
        private final ReplayAdapter adapter;
        private final CheckpointSnapshotter snapshotter;
        private final NativePacketCodec nativePacketCodec;
        private final ExecutorService checkpointExecutor;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Handle(ReplayAdapter adapter, CheckpointSnapshotter snapshotter,
                NativePacketCodec nativePacketCodec, ExecutorService checkpointExecutor) {
            this.adapter = adapter;
            this.snapshotter = snapshotter;
            this.nativePacketCodec = nativePacketCodec;
            this.checkpointExecutor = checkpointExecutor;
        }

        @Override
        public ReplayAdapter adapter() {
            return adapter;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                closeResources(snapshotter, nativePacketCodec, checkpointExecutor);
            }
        }
    }
}
