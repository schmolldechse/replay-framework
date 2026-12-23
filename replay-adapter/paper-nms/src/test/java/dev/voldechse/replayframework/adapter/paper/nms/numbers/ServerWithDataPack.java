package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.release.ServerRegistries;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.Bootstrap;
import org.bukkit.craftbukkit.CraftRegistry;

/**
 * A server that got a data pack after its replays were recorded. The entries
 * the pack adds come first in their registries, so every other number moved.
 */
public final class ServerWithDataPack {

    /** The namespace of what the data pack adds. */
    public static final String ADDED = "added";

    /** A registry the pack adds to, and the entry of Minecraft it takes a copy of. */
    private static final Map<String, String> COPIES = Map.of(
            "enchantment", "looting",
            "worldgen/biome", "desert",
            "damage_type", "magic",
            "wolf_variant", "pale",
            "painting_variant", "kebab",
            "jukebox_song", "cat");

    private static final RegistryAccess REGISTRIES = load();

    private ServerWithDataPack() {
    }

    /** The registries of the server. */
    public static RegistryAccess registries() {
        return REGISTRIES;
    }

    /** The numbers of the server before it got the data pack. */
    public static PayloadNumbers before() {
        PayloadNumbers now = ServerNumbers.of(NmsPacketRegistry.discover(new NmsAdapterVersion()), REGISTRIES);
        Map<String, List<String>> before = new TreeMap<>();
        now.registries().forEach((registry, names) -> before.put(
                registry, names.stream().filter(name -> !name.startsWith(ADDED + ":")).toList()));
        return new PayloadNumbers(now.packets(), before);
    }

    private static RegistryAccess load() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try {
            Path pack = Files.createTempDirectory("added-data-pack");
            try {
                for (Map.Entry<String, String> copy : COPIES.entrySet()) {
                    Path target = pack.resolve("data/" + ADDED + "/" + copy.getKey() + "/aaa.json");
                    Files.createDirectories(target.getParent());
                    String source = "/data/minecraft/" + copy.getKey() + "/" + copy.getValue() + ".json";
                    try (InputStream json = Objects.requireNonNull(
                            Bootstrap.class.getResourceAsStream(source), source)) {
                        Files.copy(json, target);
                    }
                }
                RegistryAccess registries = ServerRegistries.load(pack);
                // Bukkit's items and texts ask for the registries here.
                CraftRegistry.setMinecraftRegistry(registries);
                return registries;
            } finally {
                try (var files = Files.walk(pack)) {
                    for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(file);
                    }
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
