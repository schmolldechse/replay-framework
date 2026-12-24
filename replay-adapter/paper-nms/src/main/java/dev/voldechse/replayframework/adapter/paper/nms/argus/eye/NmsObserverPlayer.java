package dev.voldechse.replayframework.adapter.paper.nms.argus.eye;

import com.mojang.authlib.GameProfile;
import dev.voldechse.replayframework.hook.Observer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server player of a virtual observer. The server hook recognizes observers by this type. The
 * server then sends them the world without anti-xray and without a vertical tracking range.
 */
final class NmsObserverPlayer extends ServerPlayer implements Observer {

    NmsObserverPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }
}
