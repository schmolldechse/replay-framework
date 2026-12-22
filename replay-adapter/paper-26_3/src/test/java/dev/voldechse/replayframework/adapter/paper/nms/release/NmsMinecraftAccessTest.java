package dev.voldechse.replayframework.adapter.paper.nms.release;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class NmsMinecraftAccessTest {

    @Test
    void aSteppedMovementGoesTheSumOfItsSteps() {
        var packet = new ClientboundMoveEntityPacket.Pos(
                7,
                new VecDelta.Stepped(List.of(
                        new VecDelta.Stepped.DeltaStep((short) 4096, (short) 0, (short) 2048, 1),
                        new VecDelta.Stepped.DeltaStep((short) 4096, (short) -4096, (short) 0, 1))),
                false);

        assertEquals(new Vec3(2, -1, 0.5), new NmsMinecraftAccess().displacement(packet));
    }
}
