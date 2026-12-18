package dev.voldechse.replayframework.adapter.paper.v26_2.argus;

import dev.voldechse.replayframework.adapter.paper.argus.ScoreboardValue;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ScopeMembership;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.NumberFormat;
import net.minecraft.world.scores.PlayerScoreEntry;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.scoreboard.CraftScoreboard;
import org.bukkit.entity.Player;

/**
 * The scene's part of a Paper 26.2 scoreboard: the objectives of the sidebar,
 * the player list and below the names with the scores they show, and the
 * teams of scene subjects and sidebar lines. The sidebars of team colours
 * are left out: a viewer is in no team of the replay and never sees them.
 */
public final class Paper26_2Scoreboard extends ScoreboardValue {

    private static final List<DisplaySlot> SLOTS =
            List.of(DisplaySlot.LIST, DisplaySlot.SIDEBAR, DisplaySlot.BELOW_NAME);
    /** The lines a client shows of a sidebar. */
    private static final int SIDEBAR_LINES = 15;

    private final Supplier<RecordingScope> coverage;
    private final ScoreboardSource source;

    public Paper26_2Scoreboard(Supplier<RecordingScope> coverage, ScoreboardSource source) {
        this.coverage = Objects.requireNonNull(coverage, "coverage");
        this.source = Objects.requireNonNull(source, "source");
    }

    /** Gives a team the parameters a packet carries. */
    public static void apply(ClientboundSetPlayerTeamPacket.Parameters parameters, PlayerTeam team) {
        team.setDisplayName(parameters.displayName());
        team.setPlayerPrefix(parameters.playerPrefix());
        team.setPlayerSuffix(parameters.playerSuffix());
        team.setNameTagVisibility(parameters.nameTagVisibility());
        team.setCollisionRule(parameters.collisionRule());
        team.setColor(parameters.color());
        team.unpackOptions(parameters.options());
    }

    @Override
    public SequencedMap<String, Item> read() {
        SequencedMap<String, Item> items = nothing();
        Scoreboard board = board();
        if (board == null) {
            return items;
        }
        // Each shown objective with the scores its slots show, an objective in two slots once.
        Map<Objective, Map<String, PlayerScoreEntry>> shown = new LinkedHashMap<>();
        for (DisplaySlot slot : SLOTS) {
            Objective objective = board.getDisplayObjective(slot);
            if (objective != null) {
                Map<String, PlayerScoreEntry> scores = shown.computeIfAbsent(objective, key -> new TreeMap<>());
                scores(board, slot, objective).forEach(score -> scores.put(score.owner(), score));
            }
        }
        Set<String> sidebarLines = Optional.ofNullable(board.getDisplayObjective(DisplaySlot.SIDEBAR))
                .map(sidebar -> shown.get(sidebar).keySet())
                .orElse(Set.of());
        board.getPlayerTeams().stream()
                .sorted(Comparator.comparing(PlayerTeam::getName))
                .forEach(team -> team(team, sidebarLines, items));
        shown.keySet().forEach(objective -> objective(objective, items));
        for (DisplaySlot slot : SLOTS) {
            Objective objective = board.getDisplayObjective(slot);
            if (objective != null) {
                display(slot, objective, items);
            }
        }
        shown.forEach((objective, scores) -> scores.values().forEach(score -> score(objective, score, items)));
        return items;
    }

    /**
     * The scores a slot shows: of the sidebar its first fifteen lines in the
     * client's order, of the player list those of every player, below the
     * names those of the players in the scene.
     */
    private List<PlayerScoreEntry> scores(Scoreboard board, DisplaySlot slot, Objective objective) {
        Collection<PlayerScoreEntry> all = board.listPlayerScores(objective);
        if (slot == DisplaySlot.SIDEBAR) {
            return all.stream()
                    .filter(score -> !score.isHidden())
                    .sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed()
                            .thenComparing(PlayerScoreEntry::owner, String.CASE_INSENSITIVE_ORDER))
                    .limit(SIDEBAR_LINES)
                    .toList();
        }
        Set<String> players = new HashSet<>();
        for (ServerPlayer player : MinecraftServer.getServer().getPlayerList().getPlayers()) {
            if (slot == DisplaySlot.LIST || covered(player)) {
                players.add(player.getScoreboardName());
            }
        }
        return all.stream().filter(score -> players.contains(score.owner())).toList();
    }

    private Scoreboard board() {
        if (source instanceof ScoreboardSource.PlayerBoard own) {
            Player player = Bukkit.getPlayer(own.player());
            return player == null ? null : ((CraftScoreboard) player.getScoreboard()).getHandle();
        }
        return MinecraftServer.getServer().getScoreboard();
    }

    private void team(PlayerTeam team, Set<String> sidebarLines, SequencedMap<String, Item> items) {
        // The lines of a sidebar take their text from the team they are in.
        List<String> members = team.getPlayers().stream()
                .filter(entry -> sidebarLines.contains(entry) || inScene(entry))
                .sorted()
                .toList();
        if (members.isEmpty()) {
            return;
        }
        ClientboundSetPlayerTeamPacket.Parameters parameters = new ClientboundSetPlayerTeamPacket.Parameters(team);
        String name = team.getName();
        // A team of the scene only, so that no packet names anyone outside it.
        Supplier<PlayerTeam> shown = () -> {
            Scoreboard scene = new Scoreboard();
            PlayerTeam copy = scene.addPlayerTeam(name);
            apply(parameters, copy);
            members.forEach(member -> scene.addPlayerToTeam(member, copy));
            return copy;
        };
        items.put("team:" + name, new Item(
                members,
                parameters,
                () -> List.of(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(shown.get(), true)),
                () -> List.of(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(shown.get(), false)),
                () -> List.of(ClientboundSetPlayerTeamPacket.createRemovePacket(shown.get()))));
    }

    private static void objective(Objective objective, SequencedMap<String, Item> items) {
        String name = objective.getName();
        items.put("objective:" + name, new Item(
                name,
                List.of(
                        objective.getDisplayName(),
                        objective.getRenderType(),
                        Optional.ofNullable(objective.numberFormat())),
                () -> List.of(new ClientboundSetObjectivePacket(objective, 0)),
                () -> List.of(new ClientboundSetObjectivePacket(objective, 2)),
                () -> List.of(new ClientboundSetObjectivePacket(objective, 1))));
    }

    private static void display(DisplaySlot slot, Objective objective, SequencedMap<String, Item> items) {
        Supplier<List<Object>> show = () -> List.of(new ClientboundSetDisplayObjectivePacket(slot, objective));
        items.put("display:" + slot.getSerializedName(), new Item(
                objective.getName(),
                objective.getName(),
                show,
                show,
                () -> List.of(new ClientboundSetDisplayObjectivePacket(slot, null))));
    }

    private static void score(Objective objective, PlayerScoreEntry score, SequencedMap<String, Item> items) {
        String name = objective.getName();
        String owner = score.owner();
        int value = score.value();
        Optional<Component> display = Optional.ofNullable(score.display());
        Optional<NumberFormat> format = Optional.ofNullable(score.numberFormatOverride());
        Supplier<List<Object>> set = () -> List.of(new ClientboundSetScorePacket(owner, name, value, display, format));
        // The length keeps the key unique whatever characters the names hold.
        items.put("score:" + name.length() + ':' + name + ':' + owner, new Item(
                owner,
                List.of(value, display, format),
                set,
                set,
                () -> List.of(new ClientboundResetScorePacket(owner, name))));
    }

    private boolean inScene(String entry) {
        ServerPlayer player = MinecraftServer.getServer().getPlayerList().getPlayerByName(entry);
        if (player != null) {
            return covered(player);
        }
        if (entry.length() != 36) {
            return false;
        }
        try {
            UUID id = UUID.fromString(entry);
            for (ServerLevel level : MinecraftServer.getServer().getAllLevels()) {
                Entity entity = level.getEntity(id);
                if (entity != null) {
                    return covered(entity);
                }
            }
            return false;
        } catch (IllegalArgumentException notAUuid) {
            return false;
        }
    }

    private boolean covered(Entity entity) {
        return ScopeMembership.contains(
                coverage.get(),
                entity.level().dimension().identifier().toString(),
                entity.getX(),
                entity.getY(),
                entity.getZ());
    }
}
