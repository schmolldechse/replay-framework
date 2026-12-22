package dev.voldechse.replayframework.adapter.paper.v26_3.argus.value;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import dev.voldechse.replayframework.adapter.paper.argus.value.PlayerListValue;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The player list of a Paper 26.3 server. */
public final class Paper26_3PlayerList extends PlayerListValue<ServerPlayer> {

    @Override
    protected List<ServerPlayer> players() {
        return MinecraftServer.getServer().getPlayerList().getPlayers().stream()
                .sorted(Comparator.comparing(player -> player.getUUID().toString()))
                .toList();
    }

    @Override
    protected UUID id(ServerPlayer player) {
        return player.getUUID();
    }

    @Override
    protected List<Object> shown(ServerPlayer player) {
        GameProfile profile = player.getGameProfile();
        return List.of(
                profile.name(),
                ImmutableMultimap.copyOf(profile.properties()),
                player.connection.latency(),
                player.gameMode.getGameModeForPlayer(),
                Optional.ofNullable(player.getTabListDisplayName()),
                player.getTabListOrder());
    }

    @Override
    protected ClientboundPlayerInfoUpdatePacket add(List<ServerPlayer> players) {
        ClientboundPlayerInfoUpdatePacket live =
                ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(players);
        // A checkpoint is encoded later, on another thread.
        return new ClientboundPlayerInfoUpdatePacket(
                live.actions(),
                live.entries().stream()
                        .map(entry -> new ClientboundPlayerInfoUpdatePacket.Entry(
                                entry.profileId(),
                                detach(entry.profile()),
                                entry.listed(),
                                entry.latency(),
                                entry.gameMode(),
                                entry.displayName(),
                                entry.showHat(),
                                entry.listOrder(),
                                entry.chatSession()))
                        .toList());
    }

    @Override
    protected ClientboundPlayerInfoRemovePacket remove(List<UUID> players) {
        return new ClientboundPlayerInfoRemovePacket(players);
    }

    private static GameProfile detach(GameProfile profile) {
        return new GameProfile(
                profile.id(),
                profile.name(),
                new PropertyMap(ImmutableMultimap.copyOf(profile.properties())));
    }
}
