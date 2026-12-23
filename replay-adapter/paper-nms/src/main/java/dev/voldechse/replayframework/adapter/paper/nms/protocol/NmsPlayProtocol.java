package dev.voldechse.replayframework.adapter.paper.nms.protocol;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.util.Objects;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.GameProtocols;

/** The PLAY clientbound protocol of the server, independent of a player connection. */
public final class NmsPlayProtocol {

    private NmsPlayProtocol() {
    }

    /**
     * Binds the protocol to registries, whose numbers its packets then carry.
     * What it returns is immutable.
     *
     * @throws IncompatibleAdapterException when the server has no such protocol
     */
    public static ProtocolInfo<?> clientbound(RegistryAccess registries) {
        Objects.requireNonNull(registries, "registries");
        try {
            return requireClientbound(GameProtocols.CLIENTBOUND_TEMPLATE.bind(
                    RegistryFriendlyByteBuf.decorator(registries)));
        } catch (IncompatibleAdapterException exception) {
            throw exception;
        } catch (RuntimeException | LinkageError exception) {
            throw new IncompatibleAdapterException("Paper clientbound protocol binding failed", exception);
        }
    }

    /** Returns the protocol when it is the PLAY clientbound one. */
    public static ProtocolInfo<?> requireClientbound(ProtocolInfo<?> protocol) {
        Objects.requireNonNull(protocol, "protocol");
        if (protocol.id() != ConnectionProtocol.PLAY
                || protocol.flow() != PacketFlow.CLIENTBOUND
                || protocol.codec() == null) {
            throw new IncompatibleAdapterException("the protocol is not PLAY clientbound");
        }
        return protocol;
    }
}
