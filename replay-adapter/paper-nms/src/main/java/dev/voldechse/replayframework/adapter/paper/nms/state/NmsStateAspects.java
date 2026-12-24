package dev.voldechse.replayframework.adapter.paper.nms.state;

import dev.voldechse.replayframework.adapter.paper.state.StateAspects;
import java.util.List;
import net.minecraft.world.entity.Entity;

/** The aspects of Paper. A new aspect is a class and an entry here. */
public final class NmsStateAspects {

    /** All aspects, in the order their packets are recorded. */
    public static final StateAspects<Entity> ALL = new StateAspects<>(List.of(
            new NmsInventoryAspect(),
            new NmsVitalsAspect(),
            new NmsExperienceAspect(),
            new NmsEffectsAspect(),
            new NmsContainerAspect()));

    private NmsStateAspects() {
    }
}
