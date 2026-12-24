package dev.voldechse.replayframework.adapter.paper.nms.release;

import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent.Cause;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;

/** The registries a server of this version has, without starting one. */
public final class ServerRegistries {

    private ServerRegistries() {
    }

    /**
     * Loads Minecraft's own data and one more data pack, as a server does when
     * it starts. Paper allows that once per process.
     */
    public static RegistryAccess load(Path dataPack) {
        PathPackResources added = new PathPackResources(new PackLocationInfo(
                "added", Component.literal("added"), PackSource.DEFAULT, Optional.empty()), dataPack);
        MultiPackResourceManager data = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource().fullResources(), added));
        LayeredRegistryAccess<RegistryLayer> layers = RegistryLayer.createRegistryAccess();
        List<HolderLookup.RegistryLookup<?>> known = TagLoader.buildUpdatedLookups(
                layers.getAccessForLoading(RegistryLayer.WORLD),
                TagLoader.loadTagsForExistingRegistries(data, layers.getLayer(RegistryLayer.STATIC), Cause.INITIAL));
        RegistryAccess.Frozen loaded = RegistryDataLoader.load(
                data, known, RegistryDataLoader.WORLD_REGISTRIES, Runnable::run, Cause.INITIAL).join();
        RegistryAccess.Frozen dimensions = RegistryDataLoader.load(
                data,
                Stream.concat(known.stream(), loaded.listRegistries()).toList(),
                RegistryDataLoader.DIMENSION_REGISTRIES, Runnable::run, Cause.INITIAL).join();
        return layers.replaceFrom(RegistryLayer.WORLD, loaded, dimensions).compositeAccess();
    }
}
