package dev.voldechse.replayframework.adapter.paper.nms.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.content.NmsRecordedContent;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.RecordedRegistries;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.ServerWithDataPack;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.format.golden.GoldenReplays;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The golden replays of this adapter, read on a server that has a data pack the
 * recording server did not have.
 */
class GoldenReplayTest {

    private static final RegistryAccess SERVER = ServerWithDataPack.registries();

    @BeforeAll
    static void bindItems() {
        BuiltInRegistries.ITEM.listElements()
                .filter(item -> !item.areComponentsBound())
                .forEach(item -> item.bindComponents(DataComponentMap.EMPTY));
    }

    @Test
    void theAdapterReadsWhatItReadWhenTheyWereRecorded(@TempDir Path directory) throws IOException {
        NmsAdapterVersion version = new NmsAdapterVersion();
        PacketRegistry packets = NmsPacketRegistry.discover(version);
        Set<Integer> payloads = new TreeSet<>();
        for (GoldenReplays.GoldenReplay replay : GoldenReplays.copyTo(directory)) {
            ReplayManifest manifest = new ReplayManifestCodec().read(replay.files().resolve("manifest.json"));
            if (!manifest.adapterId().equals(version.adapterId())) {
                continue;
            }
            payloads.add(manifest.payloadVersion());
            PayloadNumbers numbers = manifest.numbers();
            RecordedRegistries recorded = RecordedRegistries.shown(SERVER, numbers, missing -> {
                throw new AssertionError(missing + " is part of Minecraft");
            });
            NmsPacketDecoder decoder = new NmsPacketDecoder(SERVER, recorded, numbers);

            String read = new GoldenContent(replay.files(), manifest,
                    new NmsRecordedContent(packets, decoder::decode, recorded, version.minecraft()), decoder, SERVER)
                    .describe();

            Path written = Path.of("build", "golden", replay.name() + ".txt");
            Files.createDirectories(written.getParent());
            Files.writeString(written, read);
            assertEquals(replay.content(), read, "what was read is in " + written.toAbsolutePath());
        }
        assertTrue(payloads.contains(version.payloadVersion()),
                "no golden replay has payload version " + version.payloadVersion() + " of " + version.adapterId());
    }
}
