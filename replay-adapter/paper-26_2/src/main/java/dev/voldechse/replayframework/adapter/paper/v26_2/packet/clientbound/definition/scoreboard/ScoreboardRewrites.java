package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.scoreboard;

import dev.voldechse.replayframework.adapter.paper.v26_2.argus.value.Paper26_2Scoreboard;
import dev.voldechse.replayframework.adapter.paper.v26_2.playback.Paper26_2ReplayPacketRewriter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** The scoreboard packets with the names a replay gives teams and objectives. */
final class ScoreboardRewrites {

    private ScoreboardRewrites() {
    }

    static ClientboundSetPlayerTeamPacket team(ClientboundSetPlayerTeamPacket packet, Paper26_2ReplayPacketRewriter context) {
        Scoreboard board = new Scoreboard();
        PlayerTeam team = board.addPlayerTeam(context.mapScoreboardName(packet.getName()));
        packet.getParameters().ifPresent(parameters -> Paper26_2Scoreboard.apply(parameters, team));
        var members = packet.getPlayers().stream().map(context::mapScoreboardEntry).toList();
        if (packet.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.REMOVE) {
            return ClientboundSetPlayerTeamPacket.createRemovePacket(team);
        }
        if (packet.getTeamAction() == null) {
            // Neither a team nor a member action: the team's presentation changed.
            if (packet.getPlayerAction() == null) {
                return ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, false);
            }
            return ClientboundSetPlayerTeamPacket.createMultiplePlayerPacket(team, members, packet.getPlayerAction());
        }
        members.forEach(member -> board.addPlayerToTeam(member, team));
        return ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(
                team, packet.getTeamAction() == ClientboundSetPlayerTeamPacket.Action.ADD);
    }

    static ClientboundSetObjectivePacket objective(ClientboundSetObjectivePacket packet, Paper26_2ReplayPacketRewriter context) {
        Objective objective = new Scoreboard().addObjective(
                context.mapScoreboardName(packet.getObjectiveName()),
                ObjectiveCriteria.DUMMY,
                packet.getDisplayName(),
                packet.getRenderType(),
                false,
                packet.getNumberFormat().orElse(null));
        return new ClientboundSetObjectivePacket(objective, packet.getMethod());
    }

    static ClientboundSetDisplayObjectivePacket display(
            ClientboundSetDisplayObjectivePacket packet, Paper26_2ReplayPacketRewriter context) {
        String name = packet.getObjectiveName();
        Objective objective = name == null || name.isEmpty() ? null : new Scoreboard().addObjective(
                context.mapScoreboardName(name),
                ObjectiveCriteria.DUMMY,
                Component.empty(),
                ObjectiveCriteria.RenderType.INTEGER,
                false,
                null);
        return new ClientboundSetDisplayObjectivePacket(packet.getSlot(), objective);
    }
}
