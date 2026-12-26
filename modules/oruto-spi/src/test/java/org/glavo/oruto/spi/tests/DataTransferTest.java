package org.glavo.oruto.spi.tests;

import org.glavo.oruto.spi.clipboard.DataTransfer;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// MIME snapshots isolate writes and evaluate promises once.
@NotNullByDefault
final class DataTransferTest {
    /// Independent snapshots and defensive copies.
    @Test
    void ownershipAndLaziness() {
        var calls = new AtomicInteger();
        var bytes = new byte[]{1, 2};
        var builder = DataTransfer.builder().putText("greeting").putHtml("<i>hi</i>")
                .putBytes("image/png", bytes)
                .putLazy("application/oruto", () -> {
                    calls.incrementAndGet();
                    return bytes;
                });
        var data = builder.build();
        bytes[0] = 7;
        builder.putText("new");
        assertEquals("greeting", data.getText());
        assertEquals("<i>hi</i>", data.getHtml());
        assertEquals(1, data.getBytes("image/png")[0]);
        assertTrue(data.hasMime("application/oruto"));
        assertThrows(UnsupportedOperationException.class, () -> data.mimeTypes().clear());
        assertEquals(0, calls.get());
        data.getBytes("application/oruto")[0] = 99;
        bytes[0] = 42;
        assertEquals(7, data.getBytes("application/oruto")[0]);
        assertEquals(1, calls.get());
        assertNull(DataTransfer.empty().getText());
    }
}
