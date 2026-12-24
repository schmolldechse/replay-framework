package dev.voldechse.replayframework.format;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ReadOnlyBufferException;
import org.junit.jupiter.api.Test;

final class PacketPayloadTest {

    @Test
    void cannotBeChangedThroughItsSourceOrItsViews() {
        byte[] source = {1, 2, 3};
        PacketPayload payload = PacketPayload.copyOf(source);

        source[0] = 9;
        payload.toByteArray()[1] = 9;

        assertArrayEquals(new byte[] {1, 2, 3}, payload.toByteArray());
        assertThrows(ReadOnlyBufferException.class, () -> payload.asReadOnlyBuffer().put((byte) 9));
    }

    @Test
    void isEqualByContent() throws IOException {
        PacketPayload payload = PacketPayload.owning(new byte[] {4, 5});
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        payload.writeTo(written);

        assertEquals(PacketPayload.copyOf(written.toByteArray()), payload);
        assertEquals(PacketPayload.copyOf(written.toByteArray()).hashCode(), payload.hashCode());
        assertEquals(2, payload.length());
    }
}
