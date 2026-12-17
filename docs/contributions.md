# Plugin contributions

A recording holds what the server itself knows. A BedWars plugin knows more:
the shopkeeper that it sends to its players as a villager made of packets, the
sidebar a packet library draws, which beds are gone. None of it exists in a
world, so none of it would be in the replay. A plugin contributes it.

A contribution is a **value**, not a stream of loose packets. It tells the
framework how to show the whole content (`state()`) and how to remove it
(`clear()`); changes in between are sent. The framework writes the whole
content when it enters a recording and into every checkpoint, and the changes
into the stream. A seek therefore shows the same as playing through.

There are two kinds:

| Kind | Content | Played by |
|---|---|---|
| packet contribution | packets of the running server | the framework, with the replay's own entity IDs, UUIDs, team names and map IDs |
| data contribution | values of your own type, written with your own codec | your listener, on the viewer's timeline |

## An example

This is the replay side of a BedWars arena plugin. It compiles against the
framework and Paper 26.3.

```java
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.contribution.ContributionScope;
import dev.voldechse.replayframework.api.contribution.ContributionService;
import dev.voldechse.replayframework.api.contribution.DataCodec;
import dev.voldechse.replayframework.api.contribution.DataContribution;
import dev.voldechse.replayframework.api.contribution.DataListener;
import dev.voldechse.replayframework.api.contribution.DataPlayback;
import dev.voldechse.replayframework.api.contribution.DataType;
import dev.voldechse.replayframework.api.contribution.PacketContribution;
import dev.voldechse.replayframework.api.contribution.PacketKey;
import dev.voldechse.replayframework.api.contribution.PacketValue;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * The replay side of a BedWars arena plugin. Three things of a round exist
 * only inside the plugin: the shopkeeper, which is a villager made of packets,
 * the sidebar, which a packet library draws, and which beds are gone.
 */
public final class ArenaReplay extends JavaPlugin implements Listener {

    private static final PacketKey SHOPKEEPER = PacketKey.of(Key.key("arena:shopkeeper"));
    private static final PacketKey SIDEBAR = PacketKey.of(Key.key("arena:sidebar"));

    /** A bed that was destroyed. */
    public record BedLost(String team, String destroyer) {
    }

    private static final DataType<BedLost> BEDS = DataType.of(Key.key("arena:bed-lost"), 1, new DataCodec<>() {
        @Override
        public void write(BedLost bed, DataOutput output) throws IOException {
            output.writeUTF(bed.team());
            output.writeUTF(bed.destroyer());
        }

        @Override
        public BedLost read(DataInput input, int version) throws IOException {
            return new BedLost(input.readUTF(), input.readUTF());
        }
    });

    private ContributionService contributions;

    @Override
    public void onEnable() {
        // The framework starts asynchronously: listen first, then look.
        getServer().getPluginManager().registerEvents(this, this);
        ReplayFramework framework = getServer().getServicesManager().load(ReplayFramework.class);
        if (framework != null) {
            setUp(framework);
        }
    }

    @EventHandler
    public void onServiceRegistered(ServiceRegisterEvent event) {
        if (event.getProvider().getProvider() instanceof ReplayFramework framework) {
            setUp(framework);
        }
    }

    private void setUp(ReplayFramework framework) {
        contributions = framework.contributions();
        contributions.register(this, SHOPKEEPER);
        contributions.register(this, SIDEBAR);
        contributions.register(this, BEDS);
        // Listeners are told what a replay holds, on every server with this plugin.
        contributions.listen(this, BEDS, new BedDisplay(this));
    }

    /**
     * The shopkeeper stands in the world whether a recording runs or not. As a
     * scene contribution it is in every recording whose observers cover it,
     * and this class never has to know which recordings exist.
     */
    public Shopkeeper spawnShopkeeper(Location location) {
        Shopkeeper shopkeeper = new Shopkeeper(location);
        BlockPosition position = new BlockPosition(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        PacketContribution recorded = contributions.packets(
                SHOPKEEPER,
                ContributionScope.scene(location.getWorld().getKey(), () -> position),
                shopkeeper);
        shopkeeper.changes = recorded::send;
        return shopkeeper;
    }

    /** What the arena adds to the recording of one round. */
    public RoundRecording recordRound(RecordingSession session) {
        Sidebar sidebar = new Sidebar();
        PacketContribution board = contributions.packets(SIDEBAR, ContributionScope.recording(session), sidebar);
        List<BedLost> lost = new ArrayList<>();
        DataContribution<BedLost> beds =
                contributions.data(BEDS, ContributionScope.recording(session), () -> List.copyOf(lost));
        return new RoundRecording(sidebar, board, lost, beds);
    }

    /** The running round calls this where it updates what its players see. */
    public record RoundRecording(
            Sidebar sidebar, PacketContribution board, List<BedLost> lost, DataContribution<BedLost> beds) {

        public void kills(String team, int kills) {
            sidebar.set(team, kills).forEach(board::send);
        }

        public void teamEliminated(String team) {
            sidebar.remove(team).ifPresent(board::send);
        }

        public void bedDestroyed(String team, Player destroyer) {
            BedLost bed = new BedLost(team, destroyer.getName());
            lost.add(bed);
            beds.send(bed);
        }

        public void end() {
            board.close();
            beds.close();
        }
    }

    /**
     * A villager that no world holds: the plugin sends it to its players by
     * packet, and the framework records the same packets.
     */
    public static final class Shopkeeper implements PacketValue {
        private final Villager villager;
        private java.util.function.Consumer<Object> changes = packet -> { };

        private Shopkeeper(Location location) {
            ServerLevel level = ((CraftWorld) location.getWorld()).getHandle();
            // Created but never added: it gets an entity ID no real entity has.
            villager = new Villager(EntityTypes.VILLAGER, level);
            villager.snapTo(location.getX(), location.getY(), location.getZ(), location.getYaw(), 0.0F);
            villager.setYHeadRot(location.getYaw());
            villager.setCustomName(net.minecraft.network.chat.Component.literal("Item Shop"));
            villager.setCustomNameVisible(true);
        }

        @Override
        public List<?> state() {
            return List.of(
                    new ClientboundAddEntityPacket(
                            villager.getId(), villager.getUUID(),
                            villager.getX(), villager.getY(), villager.getZ(),
                            villager.getXRot(), villager.getYRot(),
                            villager.getType(), 0, Vec3.ZERO, villager.getYHeadRot()),
                    new ClientboundSetEntityDataPacket(
                            villager.getId(), villager.getEntityData().getNonDefaultValues()));
        }

        @Override
        public List<?> clear() {
            return List.of(new ClientboundRemoveEntitiesPacket(villager.getId()));
        }

        /** The shopkeeper looks at its customer. */
        public void lookAt(float yaw) {
            villager.setYHeadRot(yaw);
            changes.accept(new ClientboundRotateHeadPacket(villager, (byte) (yaw * 256.0F / 360.0F)));
        }
    }

    /** The sidebar of a round: one line per team with its kills. */
    public static final class Sidebar implements PacketValue {
        private final Objective objective = new Scoreboard().addObjective(
                "arena_round",
                ObjectiveCriteria.DUMMY,
                net.minecraft.network.chat.Component.literal("BEDWARS"),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null);
        private final Map<String, Integer> lines = new LinkedHashMap<>();

        @Override
        public List<?> state() {
            List<Object> packets = new ArrayList<>();
            packets.add(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_ADD));
            packets.add(new ClientboundSetDisplayObjectivePacket(DisplaySlot.SIDEBAR, objective));
            lines.forEach((team, kills) -> packets.add(line(team, kills)));
            return packets;
        }

        @Override
        public List<?> clear() {
            return List.of(new ClientboundSetObjectivePacket(objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
        }

        private List<Object> set(String team, int kills) {
            lines.put(team, kills);
            return List.of(line(team, kills));
        }

        private Optional<Object> remove(String team) {
            return lines.remove(team) == null
                    ? Optional.empty()
                    : Optional.of(new ClientboundResetScorePacket(team, objective.getName()));
        }

        private Object line(String team, int kills) {
            return new ClientboundSetScorePacket(
                    team, objective.getName(), kills, Optional.empty(), Optional.empty());
        }
    }

    /**
     * Shows during a replay which beds are gone at the position the viewer is
     * at. An action bar fades after a few seconds, so it is sent again every
     * second until the playback ends.
     */
    private static final class BedDisplay implements DataListener<BedLost> {
        private final JavaPlugin plugin;
        private final Map<UUID, List<BedLost>> lost = new java.util.HashMap<>();
        private final Map<UUID, BukkitTask> refreshing = new java.util.HashMap<>();

        private BedDisplay(JavaPlugin plugin) {
            this.plugin = plugin;
        }

        @Override
        public void state(DataPlayback playback, List<BedLost> state) {
            lost.put(playback.viewerId(), new ArrayList<>(state));
            refresh(playback.viewerId());
        }

        @Override
        public void value(DataPlayback playback, BedLost bed, boolean catchingUp) {
            lost.computeIfAbsent(playback.viewerId(), viewer -> new ArrayList<>()).add(bed);
            refresh(playback.viewerId());
            Player viewer = Bukkit.getPlayer(playback.viewerId());
            // A seek applies what happened in between without presenting each event.
            if (!catchingUp && viewer != null) {
                viewer.showTitle(Title.title(
                        Component.text("BED DESTROYED", NamedTextColor.RED),
                        Component.text(bed.team() + " by " + bed.destroyer())));
            }
        }

        @Override
        public void end(DataPlayback playback) {
            lost.remove(playback.viewerId());
            BukkitTask task = refreshing.remove(playback.viewerId());
            if (task != null) {
                task.cancel();
            }
        }

        private void refresh(UUID viewerId) {
            refreshing.computeIfAbsent(viewerId, id -> Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                Player viewer = Bukkit.getPlayer(id);
                List<BedLost> beds = lost.get(id);
                if (viewer != null && beds != null) {
                    viewer.sendActionBar(Component.text("Beds lost: "
                            + String.join(", ", beds.stream().map(BedLost::team).toList())));
                }
            }, 0L, 20L));
        }
    }
}
```

What each part does:

**The shopkeeper** is a scene contribution. It stands in the world whether a
recording runs or not, so the plugin never learns which recordings exist: every
recording whose observers cover its position has it, also one that starts
later. The villager is built but never added to a world, so it has an entity
ID that no real entity has. The framework gives it its own ID in the replay.
`lookAt` is an ordinary change: it is sent and recorded in order.

**The sidebar** belongs to one round, so it is bound to that recording. The
framework does not record sidebars itself, because it cannot tell whether one
is meant for everybody. `state()` lists the objective, its display slot and
every line, so a checkpoint can rebuild the sidebar alone. A team that falls
out is a `ClientboundResetScorePacket`.

**The lost beds** are the plugin's own data: nothing a client could show. The
type is registered with a version; the codec writes and reads one value. The
listener is called on the server thread, in the order of the timeline:

- `state` when a replay starts and after every seek, with the beds lost up to
  that point: forget what was shown and show these;
- `value` for each later bed. After a seek the beds between the checkpoint and
  the target come first with `catchingUp` set, so the listener applies them
  without a title for each;
- `end` when the playback ends, however it ends. The example stops its
  refreshing action bar there.

Where the plugin is not installed, a replay plays on, and
`PlaybackSession.contributions()` says that the beds were not played, and why.
Data of a newer version than the plugin reads is skipped the same way.

## Scopes

| Scope | Goes into | Track |
|---|---|---|
| `recording(session)` | that recording | global: visible in every world |
| `world(session, world)` | that recording | the world |
| `scene(world, position)` | every recording whose observers cover the position, also later ones | the world |

A recording must be running; a scene contribution needs none. Its position is
read every tick, so content can move. Data belongs to one recording.

## What may be contributed

| Packets | Scope |
|---|---|
| entities: add, remove, movement, data, equipment, passengers, attributes, animations | world, scene |
| teams, objectives, display slots, scores | recording |
| plugin channel messages, system chat, titles, action bar | recording |
| boss bars, player profiles, particles, sounds, level events, explosions | all |

Everything a viewer's client depends on is refused, and so are blocks and
chunks: they have one source already. `send` throws
`IllegalArgumentException` for a refused packet. Events such as sounds belong
into `send`; a checkpoint holds only what is state.

Packets are objects of the running server, so a plugin that contributes them
is bound to the Minecraft version, as every packet plugin is.

## Taking over a value

A recording or world contribution can take over `SCOREBOARD`, `BOSS_BARS` or
`PLAYER_LIST`, as the last arguments of `packets(...)`. While it does, the
framework records nothing of that value, so there are never two sources. A
packet library that manages the whole scoreboard takes over `SCOREBOARD` and
contributes teams and sidebar together. Replayed players need their profile:
whoever takes over the player list has to contribute it.

## Ownership and failures

A key belongs to the plugin that registered it. When the plugin is disabled,
its contributions are closed, their `clear()` is written, its listeners end
and its keys are free. A contribution whose `state()` or `clear()` throws loses
its content in the replay; the recording goes on. A failing listener loses its
own output, not the playback.

The manifest of a replay lists every contribution with key, plugin, kind,
data version and scope, and every frame names its source.
