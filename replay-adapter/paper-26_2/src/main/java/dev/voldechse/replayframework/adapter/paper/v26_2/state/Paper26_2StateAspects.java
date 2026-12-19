package dev.voldechse.replayframework.adapter.paper.v26_2.state;

import dev.voldechse.replayframework.adapter.paper.state.StateAspects;
import java.util.List;
import net.minecraft.world.entity.Entity;

/** The aspects of Paper 26.2. A new aspect is a class and an entry here. */
public final class Paper26_2StateAspects {

    /** All aspects, in the order their packets are recorded. */
    public static final StateAspects<Entity> ALL = new StateAspects<>(List.of(
            new Paper26_2InventoryAspect(),
            new Paper26_2VitalsAspect(),
            new Paper26_2ExperienceAspect(),
            new Paper26_2EffectsAspect(),
            new Paper26_2ContainerAspect()));

    private Paper26_2StateAspects() {
    }
}
