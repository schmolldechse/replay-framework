package dev.voldechse.replayframework.format.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.format.track.ContainerTrack;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.SubjectTrack;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackNamesTest {

    private static TrackId id(int value) {
        return new TrackId(value);
    }

    private static SubjectTrack entityTrack(int id, String type, String name) {
        return new SubjectTrack(
                id(id),
                new SubjectSpec.Entity(UUID.randomUUID(), type, name),
                List.of());
    }

    @Test
    void namesPlayersAndWorlds() {
        Map<Integer, String> names = TrackNames.of(List.of(
                new GlobalTrack(id(0)),
                new WorldTrack(id(1), "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384)),
                new WorldTrack(id(2), "minecraft:the_nether", new WorldDimension("minecraft:the_nether", 0, 256)),
                new WorldTrack(id(3), "minecraft:the_end", new WorldDimension("minecraft:the_end", 0, 256)),
                new WorldTrack(id(4), "mymod:caves", new WorldDimension("minecraft:overworld", -64, 384)),
                new ContainerTrack(id(5), "minecraft:overworld"),
                new SubjectTrack(
                        id(6), new SubjectSpec.Player(UUID.randomUUID(), "Voldechse"), List.of())));

        assertEquals(List.of("Global", "Overworld", "The Nether", "The End", "mymod:caves", "Overworld containers",
                "Voldechse"), List.copyOf(names.values()));
    }

    @Test
    void namesAnEntityAfterItsTypeAndKeepsAGivenNameBesideIt() {
        Map<Integer, String> names = TrackNames.of(List.of(
                entityTrack(1, "minecraft:chest_minecart", ""),
                entityTrack(2, "minecraft:horse", "Rudi")));

        assertEquals("Chest Minecart", names.get(1));
        assertEquals("Rudi (Horse)", names.get(2));
    }

    @Test
    void numbersOnlyTheUnnamedEntitiesOfATypeThatHasSeveral() {
        Map<Integer, String> names = TrackNames.of(List.of(
                entityTrack(1, "minecraft:chest_minecart", ""),
                entityTrack(2, "minecraft:horse", ""),
                entityTrack(3, "minecraft:chest_minecart", ""),
                entityTrack(4, "minecraft:chest_minecart", "Cargo")));

        assertEquals("Chest Minecart 1", names.get(1));
        assertEquals("Horse", names.get(2));
        assertEquals("Chest Minecart 2", names.get(3));
        assertEquals("Cargo (Chest Minecart)", names.get(4));
    }

    @Test
    void keepsTheKeyOfAnotherNamespace() {
        assertEquals("mymod:big_cat", TrackNames.type("mymod:big_cat"));
    }

    @Test
    void anEntityTypeIsANamespacedIdentifier() {
        assertThrows(IllegalArgumentException.class,
                () -> new SubjectSpec.Entity(UUID.randomUUID(), "not an id", ""));
    }
}
