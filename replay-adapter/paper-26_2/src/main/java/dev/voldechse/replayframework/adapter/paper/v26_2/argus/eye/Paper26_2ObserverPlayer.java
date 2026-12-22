package dev.voldechse.replayframework.adapter.paper.v26_2.argus.eye;

import com.mojang.authlib.GameProfile;
import dev.voldechse.replayframework.hook.Observer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server player of a virtual observer. The type is what tells the server
 * hook that this player is no person at a client, so the server sends it the
 * world as it is: no anti-xray, no vertical tracking range.
 */
final class Paper26_2ObserverPlayer extends ServerPlayer implements Observer {

    Paper26_2ObserverPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }
}
