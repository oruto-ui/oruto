package org.glavo.oruto.platform.web.tests;

import java.nio.ByteBuffer;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SoftwarePixelLayout;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.platform.web.tests.WebProbe.run;
import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link SoftwareRegionPresentCapability} adoption on {@code WebWindowSurface} using
/// a 2-slot {@code AsyncSoftwareRegionRing} to stream Opcode 1 PNG regions over WebSocket.
@NotNullByDefault
final class WebAsyncRegionOverlapTest {
    /// Verifies WebWindowSurface exposes a 2-slot async region capability and streams valid PNG regions.
    @Test
    void streamsTwoPingPongRegionsOverWebSocket() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Regions", new Size(128, 64), true, true))) {
            var regions = Objects.requireNonNull(window.queryCapability(SoftwareRegionPresentCapability.class));
            assertTrue(regions.prefersRegionPresentation());

            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    var session = Objects.requireNonNull(regions.beginFrame(128, 64));
                    try (session) {
                        assertEquals(2, session.maxInFlightRegions());
                        assertEquals(2, session.constraints().maxInFlightRegions());
                        assertEquals(SoftwarePixelLayout.RGBA8_UNORM, session.constraints().pixelLayout());

                        var r0 = Objects.requireNonNull(session.acquireRegion(new IntRect(0, 0, 64, 64)));
                        try (r0) {
                            r0.pixels().fill((byte) 0x40);
                            r0.present();
                        }
                        var r1 = Objects.requireNonNull(session.acquireRegion(new IntRect(64, 0, 64, 64)));
                        try (r1) {
                            r1.pixels().fill((byte) 0xC0);
                            r1.present();
                        }
                        session.commitFrame(IntDamageRegion.of(new IntRect(0, 0, 128, 64)));
                        assertEquals(128L * 64L * 4L, session.lastSyncedBytes());
                    }

                    // Expect two Opcode 1 binary packets covering (0,0,64,64) and (64,0,64,64).
                    var p0 = ByteBuffer.wrap(tab.tile());
                    assertEquals((byte) 1, p0.get());
                    assertEquals(window.surfaceId(), p0.getLong());
                    long id0 = p0.getLong();
                    assertEquals(128, p0.getInt());
                    assertEquals(64, p0.getInt());
                    assertEquals(0, p0.getInt());
                    assertEquals(0, p0.getInt());
                    assertEquals(64, p0.getInt());
                    assertEquals(64, p0.getInt());
                    assertEquals((byte) 1, p0.get());

                    var p1 = ByteBuffer.wrap(tab.tile());
                    assertEquals((byte) 1, p1.get());
                    assertEquals(window.surfaceId(), p1.getLong());
                    long id1 = p1.getLong();
                    assertTrue(id1 > id0);
                    assertEquals(128, p1.getInt());
                    assertEquals(64, p1.getInt());
                    assertEquals(64, p1.getInt());
                    assertEquals(0, p1.getInt());
                    assertEquals(64, p1.getInt());
                    assertEquals(64, p1.getInt());
                    assertEquals((byte) 0, p1.get());
                }
            });
        }
    }
}
