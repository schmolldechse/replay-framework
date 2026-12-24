package dev.voldechse.replayframework.adapter.paper.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SignatureTest {

    @Test
    void theSamePartsHaveTheSameSignature() {
        assertEquals(signature(3, 5, 8), signature(3, 5, 8));
    }

    @Test
    void theOrderAndTheNumberOfThePartsMatter() {
        assertNotEquals(signature(3, 5), signature(5, 3));
        assertNotEquals(signature(3), signature(3, 0));
        assertNotEquals(Signature.EMPTY, signature(0));
    }

    @Test
    void changesOfTwoPartsDoNotCancelEachOtherOut() {
        Set<Long> signatures = new HashSet<>();
        for (int first = 0; first < 64; first++) {
            for (int second = 0; second < 64; second++) {
                signatures.add(signature(first, second));
            }
        }
        assertEquals(64 * 64, signatures.size());
    }

    private static long signature(long... parts) {
        long signature = Signature.EMPTY;
        for (long part : parts) {
            signature = Signature.with(signature, part);
        }
        return signature;
    }
}
