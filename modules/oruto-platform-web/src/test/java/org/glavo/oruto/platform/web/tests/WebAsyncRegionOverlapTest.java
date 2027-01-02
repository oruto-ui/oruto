package org.glavo.oruto.platform.web.tests;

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
/// a 2-slot {@code AsyncSoftwareRegionRing} to stream unified Opcode 1 regions over WebSocket.
@NotNullByDefault
final class WebAsyncRegionOverlapTest {
    /// Verifies WebWindowSurface exposes a 2-slot async region capability and streams valid Opcode 1 packets.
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

                    // Expect two unified Opcode 1 packets covering (0,0,64,64) and (64,0,64,64).
                    var p0 = RasterTestDecoder.decode(tab.tile());
                    assertEquals(window.surfaceId(), p0.surfaceId());
                    assertEquals(128, p0.width());
                    assertEquals(64, p0.height());
                    assertTrue(p0.reset());
                    assertTrue(p0.copyRects().isEmpty());
                    assertEquals(1, p0.rects().size());
                    assertEquals(new IntRect(0, 0, 64, 64), p0.rects().getFirst().rect());
                    assertEquals(0x40404040, p0.rects().getFirst().pixel(0, 0));

                    var p1 = RasterTestDecoder.decode(tab.tile());
                    assertEquals(window.surfaceId(), p1.surfaceId());
                    assertTrue(p1.frameId() > p0.frameId());
                    assertEquals(128, p1.width());
                    assertEquals(64, p1.height());
                    assertFalse(p1.reset());
                    assertTrue(p1.copyRects().isEmpty());
                    assertEquals(1, p1.rects().size());
                    assertEquals(new IntRect(64, 0, 64, 64), p1.rects().getFirst().rect());
                    assertEquals(0xC0C0C0C0, p1.rects().getFirst().pixel(0, 0));
                }
            });
        }
    }
}
