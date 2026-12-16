package dev.voldechse.replayframework.adapter.paper.v26_2.argus;

import dev.voldechse.replayframework.adapter.paper.argus.ScoreboardValue;
import dev.voldechse.replayframework.adapter.paper.checkpoint.ScopeMembership;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.ArrayList;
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
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.scoreboard.CraftScoreboard;
import org.bukkit.entity.Player;

/** The teams and the objective below the names of a Paper 26.2 scoreboard. */
public final class Paper26_2Scoreboard extends ScoreboardValue {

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
        board.getPlayerTeams().stream()
                .sorted(Comparator.comparing(PlayerTeam::getName))
                .forEach(team -> team(team, items));
        Objective below = board.getDisplayObjective(DisplaySlot.BELOW_NAME);
        if (below != null) {
            objective(board, below, items);
        }
        return items;
    }

    private Scoreboard board() {
        if (source instanceof ScoreboardSource.PlayerBoard own) {
            Player player = Bukkit.getPlayer(own.player());
            return player == null ? null : ((CraftScoreboard) player.getScoreboard()).getHandle();
        }
        return MinecraftServer.getServer().getScoreboard();
    }

    private void team(PlayerTeam team, SequencedMap<String, Item> items) {
        List<String> members = team.getPlayers().stream().filter(this::inScene).sorted().toList();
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

    private void objective(Scoreboard board, Objective objective, SequencedMap<String, Item> items) {
        String name = objective.getName();
        items.put("objective:" + name, new Item(
                name,
                List.of(
                        objective.getDisplayName(),
                        objective.getRenderType(),
                        Optional.ofNullable(objective.numberFormat())),
                () -> List.of(
                        new ClientboundSetObjectivePacket(objective, 0),
                        new ClientboundSetDisplayObjectivePacket(DisplaySlot.BELOW_NAME, objective)),
                () -> List.of(new ClientboundSetObjectivePacket(objective, 2)),
                () -> List.of(new ClientboundSetObjectivePacket(objective, 1))));
        // Only players show the value below their name.
        List<ServerPlayer> players = new ArrayList<>(MinecraftServer.getServer().getPlayerList().getPlayers());
        players.sort(Comparator.comparing(ServerPlayer::getScoreboardName));
        for (ServerPlayer player : players) {
            String owner = player.getScoreboardName();
            ReadOnlyScoreInfo score = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(owner), objective);
            if (score == null || !covered(player)) {
                continue;
            }
            int value = score.value();
            var format = Optional.ofNullable(score.numberFormat());
            Supplier<List<Object>> set = () -> List.of(
                    new ClientboundSetScorePacket(owner, name, value, Optional.empty(), format));
            items.put("score:" + owner, new Item(
                    name,
                    List.of(value, format),
                    set,
                    set,
                    () -> List.of(new ClientboundResetScorePacket(owner, name))));
        }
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
