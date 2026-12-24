package dev.voldechse.replayframework.adapter.paper.nms.capture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.ConstantInstruction;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.world.entity.raid.Raid;
import org.junit.jupiter.api.Test;

/**
 * The server says nowhere how it plays the horn of a raid, so the adapter
 * repeats two of its numbers. A version that changes them fails here.
 */
class RaidHornNumbersTest {

    @Test
    void theServerPlaysTheHornAsFarAwayAndAsLoudAsTheAdapterSays() throws IOException {
        Set<Object> numbers;
        try (InputStream raid = Raid.class.getResourceAsStream("Raid.class")) {
            numbers = ClassFile.of().parse(raid.readAllBytes()).methods().stream()
                    .filter(method -> method.methodName().equalsString("playSound"))
                    .flatMap(method -> method.code().orElseThrow().elementStream())
                    .filter(ConstantInstruction.class::isInstance)
                    .map(constant -> (Object) ((ConstantInstruction) constant).constantValue())
                    .collect(Collectors.toSet());
        }

        assertTrue(numbers.contains((double) NmsServerReports.RAID_HORN_DISTANCE), "distance in " + numbers);
        assertTrue(numbers.contains(NmsServerReports.RAID_HORN_VOLUME), "volume in " + numbers);
    }
}
