package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EntitySelectionTest {

    @Test
    void includesTheVehicleOfASelectedPassenger() {
        Set<Integer> selected = EntitySelection.include(
                Set.of(2),
                List.of(
                        EntitySelection.Relation.of(1),
                        new EntitySelection.Relation(2, 1, List.of(), null, List.of()),
                        new EntitySelection.Relation(1, null, List.of(2), null, List.of())));

        assertEquals(Set.of(1, 2), selected);
    }

    @Test
    void includesPassengersWhenTheirVehicleIsSelected() {
        Set<Integer> selected = EntitySelection.include(
                Set.of(1),
                List.of(new EntitySelection.Relation(1, null, List.of(2, 3), null, List.of()),
                        EntitySelection.Relation.of(2),
                        EntitySelection.Relation.of(3)));

        assertEquals(Set.of(1, 2, 3), selected);
    }

    @Test
    void followsLeashesInBothDirections() {
        Set<Integer> selected = EntitySelection.include(
                Set.of(10, 20),
                List.of(
                        new EntitySelection.Relation(10, null, List.of(), 30, List.of()),
                        new EntitySelection.Relation(30, null, List.of(), null, List.of(10)),
                        new EntitySelection.Relation(20, null, List.of(), null, List.of(40)),
                        new EntitySelection.Relation(40, null, List.of(), 20, List.of())));

        assertEquals(Set.of(10, 20, 30, 40), selected);
    }

    @Test
    void ignoresRelationsOutsideTheSelection() {
        Set<Integer> selected = EntitySelection.include(
                Set.of(1),
                List.of(
                        new EntitySelection.Relation(1, null, List.of(), null, List.of()),
                        new EntitySelection.Relation(2, 3, List.of(4), 5, List.of(6))));

        assertEquals(Set.of(1), selected);
    }
}
