package dev.voldechse.replayframework.format.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrackNamesTest {

    private static TrackSubject entity() {
        return TrackSubject.entity(UUID.randomUUID());
    }

    @Test
    void namesPlayersAndWorlds() {
        Map<Integer, String> names = TrackNames.of(List.of(
                TrackDescriptor.global(0),
                TrackDescriptor.world(1, "minecraft:overworld", new WorldDimension("minecraft:overworld", -64, 384)),
                TrackDescriptor.world(2, "minecraft:the_nether", new WorldDimension("minecraft:the_nether", 0, 256)),
                TrackDescriptor.world(3, "minecraft:the_end", new WorldDimension("minecraft:the_end", 0, 256)),
                TrackDescriptor.world(4, "mymod:caves", new WorldDimension("minecraft:overworld", -64, 384)),
                TrackDescriptor.blockState(5, "minecraft:overworld"),
                TrackDescriptor.state(6, TrackSubject.player(UUID.randomUUID()), "Voldechse")));

        assertEquals(List.of("Global", "Overworld", "The Nether", "The End", "mymod:caves", "Overworld blocks",
                "Voldechse"), List.copyOf(names.values()));
    }

    @Test
    void namesAnEntityAfterItsTypeAndKeepsAGivenNameBesideIt() {
        Map<Integer, String> names = TrackNames.of(List.of(
                TrackDescriptor.state(1, entity(), "minecraft:chest_minecart", ""),
                TrackDescriptor.state(2, entity(), "minecraft:horse", "Rudi")));

        assertEquals("Chest Minecart", names.get(1));
        assertEquals("Rudi (Horse)", names.get(2));
    }

    @Test
    void numbersOnlyTheUnnamedEntitiesOfATypeThatHasSeveral() {
        Map<Integer, String> names = TrackNames.of(List.of(
                TrackDescriptor.state(1, entity(), "minecraft:chest_minecart", ""),
                TrackDescriptor.state(2, entity(), "minecraft:horse", ""),
                TrackDescriptor.state(3, entity(), "minecraft:chest_minecart", ""),
                TrackDescriptor.state(4, entity(), "minecraft:chest_minecart", "Cargo")));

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
        assertThrows(IllegalArgumentException.class, () -> new TrackDescriptor(
                1, TrackKind.STATE, Optional.empty(), Optional.of(TrackSubject.player(UUID.randomUUID())),
                "Steve", Optional.of("minecraft:player"), Optional.empty(), java.util.List.of()));
        assertThrows(IllegalArgumentException.class, () -> TrackDescriptor.state(1, entity(), "not an id", ""));
    }
}
