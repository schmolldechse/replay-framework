package dev.voldechse.replayframework.adapter.paper.v26_2;

import dev.voldechse.replayframework.adapter.PaperAdapterHandle;
import dev.voldechse.replayframework.adapter.PaperAdapterProvider;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.paper.capture.PaperCaptureBridge;
import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointAssembler;
import dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot.BukkitSnapshotServer;
import dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot.CheckpointSnapshotter;
import dev.voldechse.replayframework.adapter.paper.playback.PaperPlaybackBridge;
import dev.voldechse.replayframework.adapter.paper.protocol.PaperPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.v26_2.capture.Paper26_2CaptureHooks;
import dev.voldechse.replayframework.adapter.paper.v26_2.capture.PaperConnectionAccessor;
import dev.voldechse.replayframework.adapter.paper.v26_2.checkpoint.Paper26_2NativePacketCodec;
import dev.voldechse.replayframework.adapter.paper.v26_2.checkpoint.Paper26_2SnapshotProvider;
import dev.voldechse.replayframework.adapter.paper.v26_2.inspect.Paper26_2PacketInspector;
import dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.Paper26_2ClientboundPacketCatalog;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2PlaybackHooks;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;

/** Paper 26.2 adapter bootstrap; NMS classes are touched only by {@link #open}. */
public final class Paper26_2AdapterProvider implements PaperAdapterProvider {

    private static final int PROTOCOL_VERSION = 776;

    @Override
    public String minecraftVersion() {
        return "26.2";
    }

    @Override
    public int protocolVersion() {
        return PROTOCOL_VERSION;
    }

    @Override
    public PaperAdapterHandle open(
            JavaPlugin plugin, Duration checkpointTickBudget, Consumer<Throwable> playbackFailureHandler) {
        Objects.requireNonNull(checkpointTickBudget, "checkpointTickBudget");
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(playbackFailureHandler, "playbackFailureHandler");
        PaperConnectionAccessor accessor = new PaperConnectionAccessor();
        PaperPacketRegistry registry = Paper26_2PacketRegistry.discover();
        CheckpointSnapshotter snapshotter = null;
        Paper26_2NativePacketCodec nativePacketCodec = null;
        Paper26_2NativePacketCodec inspectionCodec = null;
        ExecutorService checkpointExecutor = null;
        try {
            nativePacketCodec = Paper26_2NativePacketCodec.create(registry);
            inspectionCodec = Paper26_2NativePacketCodec.create(registry);
            PaperCaptureBridge captureBridge = new PaperCaptureBridge(
                    plugin, new Paper26_2CaptureHooks(accessor, registry, nativePacketCodec));
            snapshotter = new CheckpointSnapshotter(
                    new Paper26_2SnapshotProvider(plugin.getServer(), captureBridge.bossBars()),
                    new BukkitSnapshotServer(plugin),
                    captureBridge::checkpointCapturePoint,
                    checkpointTickBudget);
            checkpointExecutor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(128),
                    Thread.ofPlatform().name("replay-checkpoint-", 0).factory(),
                    new ThreadPoolExecutor.AbortPolicy());
            CheckpointAssembler checkpointEncoder = new CheckpointAssembler(
                    registry, Paper26_2ClientboundPacketCatalog.catalog(), snapshotter, nativePacketCodec,
                    checkpointExecutor);
            AtomicReference<Paper26_2ReplayAdapter> adapterReference = new AtomicReference<>();
            Paper26_2ReplayAdapter adapter = new Paper26_2ReplayAdapter(
                    captureBridge,
                    checkpointEncoder,
                    player -> {
                        Paper26_2ReplayAdapter current = adapterReference.get();
                        if (current == null) {
                            throw new IllegalStateException("Paper adapter is not initialized");
                        }
                        return new PaperPlaybackBridge(
                                new Paper26_2PlaybackHooks(accessor, current.descriptor(), current.packetRegistry()),
                                player,
                                playbackFailureHandler);
                    },
                    new Paper26_2PacketInspector(inspectionCodec));
            adapterReference.set(adapter);
            return new Handle(adapter, snapshotter, nativePacketCodec, inspectionCodec, checkpointExecutor);
        } catch (Throwable failure) {
            try {
                closeResources(snapshotter, nativePacketCodec, inspectionCodec, checkpointExecutor);
            } catch (Throwable closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private static void closeResources(
            CheckpointSnapshotter snapshotter,
            Paper26_2NativePacketCodec nativePacketCodec,
            Paper26_2NativePacketCodec inspectionCodec,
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
                if (inspectionCodec != null) {
                    inspectionCodec.close();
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
        private final Paper26_2NativePacketCodec nativePacketCodec;
        private final Paper26_2NativePacketCodec inspectionCodec;
        private final ExecutorService checkpointExecutor;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Handle(ReplayAdapter adapter, CheckpointSnapshotter snapshotter,
                Paper26_2NativePacketCodec nativePacketCodec, Paper26_2NativePacketCodec inspectionCodec,
                ExecutorService checkpointExecutor) {
            this.adapter = adapter;
            this.snapshotter = snapshotter;
            this.nativePacketCodec = nativePacketCodec;
            this.inspectionCodec = inspectionCodec;
            this.checkpointExecutor = checkpointExecutor;
        }

        @Override
        public ReplayAdapter adapter() {
            return adapter;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                closeResources(snapshotter, nativePacketCodec, inspectionCodec, checkpointExecutor);
            }
        }
    }
}
