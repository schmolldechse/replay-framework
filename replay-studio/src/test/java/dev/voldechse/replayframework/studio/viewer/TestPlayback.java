package dev.voldechse.replayframework.studio.viewer;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.ObserverPlacement;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackService;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.studio.plugin.TestPlugin;
import dev.voldechse.replayframework.studio.resourcepack.StudioResourcePackService;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshots;
import dev.voldechse.replayframework.studio.viewer.snapshot.SnapshotStore;
import io.papermc.paper.entity.TeleportFlag;
import java.io.File;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** A player who watches a replay in a viewer world. The playback itself only remembers what it is told. */
public final class TestPlayback implements AutoCloseable {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(1L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    public final TestPlugin plugin;
    public final PlayerMock player;
    public final ViewerLifecycle lifecycle;
    /** What the playback was told, one word each. */
    public final List<String> told = new ArrayList<>();
    private final ServerMock server;
    private final StudioResourcePackService packs;
    private PlaybackSpeed speed = PlaybackSpeed.NORMAL;

    public TestPlayback(ServerMock server, Path folder) {
        this.server = server;
        this.plugin = TestPlugin.enabled(server, "ReplayStudio", folder);
        this.player = new PlayerMock(server, "Viewer") {
            @Override
            public void sendResourcePacks(ResourcePackRequest request) {
                request.packs().forEach(pack ->
                        request.callback().packEventReceived(pack.id(), ResourcePackStatus.SUCCESSFULLY_LOADED, this));
            }

            @Override
            public CompletableFuture<Boolean> teleportAsync(Location to, TeleportCause cause, TeleportFlag... flags) {
                return CompletableFuture.completedFuture(teleport(to, cause));
            }
        };
        server.addPlayer(player);
        this.packs = new StudioResourcePackService(plugin, new StudioResourcePackService.Configuration(
                URI.create("http://localhost/pack.zip"), "0".repeat(40), Duration.ofMinutes(1), Component.empty()));
        ViewerRecovery recovery = new ViewerRecovery(new SnapshotStore(folder.resolve("snapshots")),
                PlayerSnapshots.standard(TestItemCodec.INSTANCE), plugin.getLogger());
        this.lifecycle = new ViewerLifecycle(plugin, playbacks(), packs, recovery,
                new ViewerLifecycle.Configuration(GameMode.ADVENTURE, DEFAULTS, item -> false));
    }

    /** A server that keeps its worlds in folders, which MockBukkit leaves out. */
    public static ServerMock server(Path folder) {
        return MockBukkit.mock(new ServerMock() {
            @Override
            public File getWorldContainer() {
                return folder.toFile();
            }

            @Override
            public World createWorld(WorldCreator creator) {
                WorldMock world = new WorldMock(creator) {
                    @Override
                    public File getWorldFolder() {
                        return folder.resolve(getName()).toFile();
                    }
                };
                addWorld(world);
                return world;
            }
        });
    }

    /** Opens the replay and waits until the player is in the viewer world. */
    public PlaybackSession open() {
        CompletableFuture<PlaybackSession> opened = lifecycle.open(player, ReplayId.random()).toCompletableFuture();
        for (int tick = 0; tick < 20 && !opened.isDone(); tick++) {
            server.getScheduler().performOneTick();
        }
        return opened.join();
    }

    @Override
    public void close() {
        packs.close();
    }

    private PlaybackService playbacks() {
        return proxy(PlaybackService.class, (name, arguments) -> open((PlaybackRequest) arguments[0]));
    }

    private CompletionStage<PlaybackSession> open(PlaybackRequest request) {
        RecordedWorld recorded = new RecordedWorld(Key.key("minecraft:overworld"), "minecraft:overworld", -64, 384);
        return ((ObserverPlacement.Automatic) request.observerPlacement().orElseThrow()).worlds().worldFor(recorded).thenApply(world -> {
            player.teleport(new Location(world, 0, 70, 0));
            return session(request.replayId());
        });
    }

    private PlaybackSession session(ReplayId replay) {
        PlaybackSessionId id = PlaybackSessionId.random();
        return proxy(PlaybackSession.class, (name, arguments) -> switch (name) {
            case "id" -> id;
            case "replayId" -> replay;
            case "viewerId" -> player.getUniqueId();
            case "completion" -> new CompletableFuture<>();
            case "snapshot" -> new PlaybackSnapshot(Duration.ZERO, Duration.ofMinutes(1), speed, PlaybackStatus.PLAYING,
                    Duration.ZERO, Duration.ZERO);
            case "speed" -> {
                speed = (PlaybackSpeed) arguments[0];
                yield told.add(speed.name());
            }
            case "play" -> null;
            case "close" -> {
                told.add("close");
                yield CompletableFuture.completedFuture(null);
            }
            default -> throw new UnsupportedOperationException(name);
        });
    }

    private interface Answer {
        Object to(String name, Object[] arguments);
    }

    private static <T> T proxy(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, arguments) -> {
            Object result = answer.to(method.getName(), arguments);
            return method.getReturnType() == void.class ? null : result;
        }));
    }
}
