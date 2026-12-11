package dev.voldechse.replayframework.adapter.paper.v26_3.state;

import dev.voldechse.replayframework.adapter.paper.state.StateAspects;
import java.util.List;
import net.minecraft.world.entity.Entity;

/** The aspects of Paper 26.3. A new aspect is a class and an entry here. */
public final class Paper26_3StateAspects {

    /** All aspects, in the order their packets are recorded. */
    public static final StateAspects<Entity> ALL = new StateAspects<>(List.of(
            new Paper26_3InventoryAspect(),
            new Paper26_3VitalsAspect(),
            new Paper26_3ExperienceAspect(),
            new Paper26_3EffectsAspect(),
            new Paper26_3ContainerAspect()));

    private Paper26_3StateAspects() {
    }
}
