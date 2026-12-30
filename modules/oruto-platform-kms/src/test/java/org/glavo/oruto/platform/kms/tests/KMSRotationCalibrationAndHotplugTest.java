package org.glavo.oruto.platform.kms.tests;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.platform.kms.internal.KMSInput;
import org.glavo.oruto.platform.kms.internal.KMSModeSelector;
import org.glavo.oruto.platform.kms.internal.KMSTouchCalibration;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED;
import static org.junit.jupiter.api.Assertions.*;

/// Offline deterministic tests for KMS rotation parsing, touch calibration, and `inotify` event decoding.
@NotNullByDefault
final class KMSRotationCalibrationAndHotplugTest {
    /// Verifies DRM `"panel orientation"` and numeric override parsing.
    @Test void orientationParsing() {
        assertEquals(SurfaceRotation.DEGREES_0, KMSModeSelector.parsePanelOrientation(null));
        assertEquals(SurfaceRotation.DEGREES_0, KMSModeSelector.parsePanelOrientation("Normal"));
        assertEquals(SurfaceRotation.DEGREES_90, KMSModeSelector.parsePanelOrientation("Right Side Up"));
        assertEquals(SurfaceRotation.DEGREES_180, KMSModeSelector.parsePanelOrientation("Upside Down"));
        assertEquals(SurfaceRotation.DEGREES_270, KMSModeSelector.parsePanelOrientation("Left Side Up"));
        assertEquals(SurfaceRotation.DEGREES_0, KMSModeSelector.parsePanelOrientation("Unknown"));

        assertEquals(SurfaceRotation.DEGREES_90, KMSModeSelector.parseRotationOverride("90"));
        assertEquals(SurfaceRotation.DEGREES_270, KMSModeSelector.parseRotationOverride(" 270 "));
        assertNull(KMSModeSelector.parseRotationOverride(null));
        assertNull(KMSModeSelector.parseRotationOverride(""));
        assertNull(KMSModeSelector.parseRotationOverride("45"));
        assertNull(KMSModeSelector.parseRotationOverride("abc"));
    }

    /// Verifies affine calibration parsing, rejection of malformed/NaN input, and combined rotation mapping.
    @Test void touchCalibrationAndRotation() {
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity(null));
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity("  "));
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity("1 2 3"));
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity("1, 0, NaN, 0, 1, 0"));
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity("1, 0, Infinity, 0, 1, 0"));
        assertEquals(KMSTouchCalibration.IDENTITY, KMSTouchCalibration.parseOrIdentity("1, 0, bad, 0, 1, 0"));

        var cal = KMSTouchCalibration.parseOrIdentity("0, 1, 0,  -1, 0, 1");
        assertNotEquals(KMSTouchCalibration.IDENTITY, cal);
        var mapped = cal.apply(0.25f, 0.75f);
        assertEquals(0.75f, mapped.x(), 1e-5f);
        assertEquals(0.75f, mapped.y(), 1e-5f);

        // Inverted X touch sensor mounted on a 90-degree rotated 800x1280 display.
        var invertX = KMSTouchCalibration.parseOrIdentity("-1,0,1,0,1,0");
        Point p = KMSInput.mapNormalizedInput(0f, 0f, 800f, 1280f, invertX, SurfaceRotation.DEGREES_90);
        // invertX(0, 0) = (1, 0); DEGREES_90 inverse(1, 0) = (0, 0).
        assertEquals(0f, p.x(), 1e-4f);
        assertEquals(0f, p.y(), 1e-4f);

        assertThrows(IllegalArgumentException.class,
                () -> new KMSTouchCalibration(Float.NaN, 0f, 0f, 0f, 1f, 0f));
    }

    /// Verifies binary `inotify_event` parsing and strict `event[0-9]+` filtering.
    @Test void inotifyEventParsing() {
        byte[] raw = new byte[256];
        var seg = MemorySegment.ofArray(raw);
        int pos = 0;
        pos = writeEvent(seg, pos, KMSInput.IN_CREATE, "event12");
        pos = writeEvent(seg, pos, KMSInput.IN_CREATE, "mice");
        pos = writeEvent(seg, pos, KMSInput.IN_CREATE, "js0");
        pos = writeEvent(seg, pos, KMSInput.IN_DELETE, "event3");
        pos = writeEvent(seg, pos, KMSInput.IN_MOVED_TO, "event7");
        pos = writeEvent(seg, pos, KMSInput.IN_MOVED_FROM, "event7");
        pos = writeEvent(seg, pos, KMSInput.IN_CREATE, "eventX");

        var events = KMSInput.parseInotifyEvents(seg, pos);
        assertEquals(List.of(
                new KMSInput.HotplugEvent("event12", true),
                new KMSInput.HotplugEvent("event3", false),
                new KMSInput.HotplugEvent("event7", true),
                new KMSInput.HotplugEvent("event7", false)
        ), events);

        // Truncated header is safely ignored.
        assertTrue(KMSInput.parseInotifyEvents(seg, 8).isEmpty());
    }

    /// Encodes one Linux `struct inotify_event` record with 4-byte aligned trailing NUL padding.
    private static int writeEvent(MemorySegment seg, int offset, int mask, String name) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        int paddedLen = (nameBytes.length + 1 + 3) & ~3;
        seg.set(JAVA_INT_UNALIGNED, offset, 1);
        seg.set(JAVA_INT_UNALIGNED, offset + 4L, mask);
        seg.set(JAVA_INT_UNALIGNED, offset + 8L, 0);
        seg.set(JAVA_INT_UNALIGNED, offset + 12L, paddedLen);
        for (int i = 0; i < nameBytes.length; i++) {
            seg.set(JAVA_BYTE, offset + 16L + i, nameBytes[i]);
        }
        return offset + 16 + paddedLen;
    }
}
