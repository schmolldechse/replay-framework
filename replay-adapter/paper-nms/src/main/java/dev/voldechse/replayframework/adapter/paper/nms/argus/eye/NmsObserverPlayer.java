package dev.voldechse.replayframework.adapter.paper.nms.argus.eye;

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
final class NmsObserverPlayer extends ServerPlayer implements Observer {

    NmsObserverPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }
}
