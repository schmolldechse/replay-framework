package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.paper.nms.NmsAdapterProvider;

/** Opens the adapter for Minecraft 26.3. Named in {@code META-INF/services}. */
public final class NmsVersionAdapterProvider extends NmsAdapterProvider {

    public NmsVersionAdapterProvider() {
        super(new NmsAdapterVersion());
    }
}
