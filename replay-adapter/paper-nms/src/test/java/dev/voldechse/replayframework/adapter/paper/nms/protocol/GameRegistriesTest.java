package dev.voldechse.replayframework.adapter.paper.nms.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import net.minecraft.SharedConstants;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.Test;

/**
 * Pins the numbers recorded packets carry for items, blocks, entities and the
 * other built-in registries of the game.
 *
 * <p>Run against a hotfix, the test names the registries whose numbers moved.
 * Recordings of the hotfix and of the release are interchangeable only when
 * none that packets refer to did; see {@code docs/adapters/README.md}.</p>
 */
final class GameRegistriesTest {

    @Test
    void theNumbersOfTheGameRegistriesAreTheTestedOnes() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        SortedMap<String, String> live = new TreeMap<>();
        for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
            live.put(registry.key().identifier().toString(), contents(registry));
        }
        live.put("block_state", contents(Block.BLOCK_STATE_REGISTRY, Object::toString));
        Path written = Path.of("build", "game-registries", SharedConstants.getCurrentVersion().name() + ".txt");
        Files.createDirectories(written.getParent());
        Files.writeString(written, live.entrySet().stream()
                .map(entry -> entry.getKey() + ' ' + entry.getValue())
                .collect(Collectors.joining("\n", "", "\n")));

        String file = new NmsAdapterVersion().testedReleases().getFirst().minecraftVersion() + ".txt";
        SortedMap<String, String> tested = new TreeMap<>();
        try (InputStream stream = Objects.requireNonNull(
                getClass().getResourceAsStream("/game-registries/" + file), file)) {
            new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .forEach(line -> tested.put(line.substring(0, line.indexOf(' ')), line.substring(line.indexOf(' ') + 1)));
        }

        assertEquals(tested, live, "the live contents are in " + written.toAbsolutePath());
    }

    private static <T> String contents(Registry<T> registry) {
        return contents(registry, value -> String.valueOf(registry.getKey(value)));
    }

    /** How many entries there are, and a digest over their names in the order of their numbers. */
    private static <T> String contents(Iterable<T> entries, java.util.function.Function<T, String> name) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            int count = 0;
            for (T entry : entries) {
                digest.update(name.apply(entry).getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                count++;
            }
            return count + " " + HexFormat.of().formatHex(digest.digest(), 0, 8);
        } catch (NoSuchAlgorithmException absent) {
            throw new AssertionError("JDK must provide SHA-256", absent);
        }
    }
}
