package dev.voldechse.replayframework.format.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackNamesTest {

    private static TrackId id(int value) {
        return new TrackId(value);
    }

    private static TrackSubject entity() {
        return TrackSubject.entity(UUID.randomUUID());
    }

    private static SubjectStateTrack entityTrack(int id, String type, String name) {
        return TrackSpec.subjectState(
                id(id),
                SubjectSpec.entity(entity(), type, name),
                List.of());
    }

    @Test
    void namesPlayersAndWorlds() {
        Map<Integer, String> names = TrackNames.of(List.of(
                TrackSpec.global(id(0)),
                TrackSpec.world(id(1), "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384)),
                TrackSpec.world(id(2), "minecraft:the_nether", new WorldDimension("minecraft:the_nether", 0, 256)),
                TrackSpec.world(id(3), "minecraft:the_end", new WorldDimension("minecraft:the_end", 0, 256)),
                TrackSpec.world(id(4), "mymod:caves", new WorldDimension("minecraft:overworld", -64, 384)),
                TrackSpec.blockState(id(5), "minecraft:overworld"),
                TrackSpec.subjectState(
                        id(6), SubjectSpec.player(TrackSubject.player(UUID.randomUUID()), "Voldechse"), List.of())));

        assertEquals(List.of("Global", "Overworld", "The Nether", "The End", "mymod:caves", "Overworld blocks",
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
    void aTypeBelongsToAnEntityOnly() {
        assertThrows(IllegalArgumentException.class, () -> SubjectSpec.entity(
                TrackSubject.player(UUID.randomUUID()), "minecraft:player", "Steve"));
        assertThrows(IllegalArgumentException.class, () -> SubjectSpec.entity(entity(), "not an id", ""));
    }
}
