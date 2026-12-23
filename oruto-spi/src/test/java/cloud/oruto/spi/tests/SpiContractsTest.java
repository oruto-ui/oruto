package cloud.oruto.spi.tests;

import cloud.oruto.base.geometry.IntSize;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.spi.CapabilityProvider;
import cloud.oruto.spi.resource.ConsumerId;
import cloud.oruto.spi.resource.QueueKey;
import cloud.oruto.spi.session.ReliableRecord;
import cloud.oruto.spi.session.ReliableRecordKind;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.FramePacingMode;
import cloud.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Boundary conditions of the portable host and session contracts.
@NotNullByDefault
final class SpiContractsTest {
    /// An extension is opt-in and queried using its type.
    @Test
    void optionalCapabilities() {
        /// Host without optional capabilities.
        @NotNullByDefault
        class Minimal implements CapabilityProvider {}
        assertNull(new Minimal().queryCapability(Runnable.class));
    }

    /// Queue depth and caps reject impossible scheduling requests.
    @Test
    void pacing() {
        assertEquals(new FramePacingConfig(FramePacingMode.ON_DEMAND_VSYNC, 0, 2), FramePacingConfig.DEFAULT);
        assertEquals(60, new FramePacingConfig(FramePacingMode.CAPPED, 60, 1).maxFps());
        for (int depth : new int[]{-1, 0, 3}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new FramePacingConfig(FramePacingMode.UNCAPPED, 0, depth));
        }
        assertThrows(IllegalArgumentException.class, () -> new FramePacingConfig(FramePacingMode.CAPPED, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new FramePacingConfig(FramePacingMode.CAPPED, -1, 2));
    }

    /// Only finite positive device scales can describe a surface.
    @Test
    void geometry() {
        var logical = new Size(80, 64);
        var physical = new IntSize(100, 80);
        var metrics = new SurfaceMetrics(logical, physical, 1.25f, Rect.EMPTY);
        assertEquals(100, metrics.physicalSize().width());
        for (float scale : new float[]{0, -1, Float.POSITIVE_INFINITY, Float.NaN}) {
            assertThrows(IllegalArgumentException.class, () -> new SurfaceMetrics(logical, physical, scale, Rect.EMPTY));
        }
    }

    /// Sequence zero is valid for the first control record.
    @Test
    void identityAndSequence() {
        var kind = ReliableRecordKind.SESSION_CONTROL;
        assertNull(new ReliableRecord(0, kind, 0, null, null).resourceKey());
        assertThrows(IllegalArgumentException.class, () -> new ReliableRecord(-1, kind, 0, null, null));
        assertThrows(IllegalArgumentException.class, () -> new ReliableRecord(0, kind, -1, null, null));
        assertThrows(IllegalArgumentException.class, () -> new QueueKey(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new QueueKey(1, -1));
        assertThrows(IllegalArgumentException.class, () -> new ConsumerId(0));
    }
}
