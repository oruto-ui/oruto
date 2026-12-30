package org.glavo.oruto.platform.kms.tests;

import org.glavo.oruto.spi.surface.HostScrollSource;
import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.glavo.oruto.platform.kms.KMSPlatformHostProvider;
import org.glavo.oruto.platform.kms.internal.*;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.platform.kms.internal.KMSModeSelector.*;
import java.nio.file.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.kms.internal.KMSLayouts.*;
import static org.glavo.oruto.spi.surface.HostPointerAction.*;
import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static org.junit.jupiter.api.Assertions.*;

/// ABI and policy tests requiring no device nodes or native libraries.
@NotNullByDefault
class KMS45ATest {
    /// Discovery is safe even when no DRM node or native driver exists.
    @Test void discovery() {
        var provider = new KMSPlatformHostProvider();
        assertEquals("kms", provider.id());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertEquals(40, provider.priority());
        if (KMSOperatingSystem.current() == null) assertFalse(provider.isAvailable());
    }

    /// Verifies LP64 field positions against the libdrm and POSIX headers.
    @Test void layouts() {
        assertEquals(32, CREATE.byteSize());
        int offset = 0;
        for (var name : List.of("height", "width", "bpp", "flags", "handle", "pitch", "size")) {
            assertEquals(offset, CREATE.byteOffset(groupElement(name)));
            offset += 4;
        }
        assertEquals(16, MAP.byteSize());
        assertEquals(0, MAP.byteOffset(groupElement("handle")));
        assertEquals(8, MAP.byteOffset(groupElement("offset")));
        assertEquals(4, DESTROY.byteSize());
        assertEquals(0, DESTROY.byteOffset(groupElement("handle")));
        for (var os : KMSOperatingSystem.values()) {
            assertEquals(0xc02064b2L, os.ioctl(0xb2, CREATE));
            assertEquals(0xc01064b3L, os.ioctl(0xb3, MAP));
            assertEquals(0xc00464b4L, os.ioctl(0xb4, DESTROY));
        }
        assertEquals(68, MODE.byteSize());
        assertEquals(4, MODE.byteOffset(groupElement("width")));
        assertEquals(14, MODE.byteOffset(groupElement("height")));
        assertEquals(24, MODE.byteOffset(groupElement("refresh")));
        assertEquals(32, MODE.byteOffset(groupElement("type")));
        assertEquals(8, POLL.byteSize());
        assertEquals(0, POLL.byteOffset(groupElement("fd")));
        assertEquals(4, POLL.byteOffset(groupElement("events")));
        assertEquals(6, POLL.byteOffset(groupElement("revents")));
        assertEquals(80, RESOURCES.byteSize());
        assertEquals(40, RESOURCES.byteOffset(groupElement("connectors")));
        assertEquals(88, CONNECTOR.byteSize());
        assertEquals(40, CONNECTOR.byteOffset(groupElement("modes")));
        assertEquals(80, CONNECTOR.byteOffset(groupElement("encoders")));
        assertEquals(20, ENCODER.byteSize());
        assertEquals(12, ENCODER.byteOffset(groupElement("possible")));
        assertEquals(100, CRTC.byteSize());
        assertEquals(28, CRTC.byteOffset(groupElement("mode")));
        assertEquals(40, EVENTS.byteSize());
        assertEquals(16, EVENTS.byteOffset(groupElement("flip")));
    }

    /// Verifies preferred modes, explicit routes, occupied controllers and density overrides.
    @Test void selection() {
        var preferred = new Mode(0, 1920, 1080, 60, true);
        var large = new Mode(1, 3840, 2160, 60, false);
        var fast = new Mode(2, 3840, 2160, 120, false);
        var controllers = List.of(74, 91);
        var outputs = List.of(new Connector(1, "VGA-1", false, 0, 0, 0, 3, List.of(large)),
                new Connector(2, "eDP-1", true, 0, 0, 0, 3, List.of()),
                new Connector(3, "HDMI-A-1", true, 520, 300, 74, 1, List.of(large, preferred)),
                new Connector(4, "DP-1", true, 300, 180, 0, 3, List.of(large, fast)));
        var first = KMSModeSelector.select(outputs, controllers, null, null);
        assertNotNull(first);
        assertEquals(preferred, first.mode());
        assertEquals(1f, first.scale());
        assertEquals(74, first.crtc());
        var dp = KMSModeSelector.select(outputs, controllers, "DP-1", "NaN");
        assertNotNull(dp);
        assertEquals(fast, dp.mode());
        assertEquals(2f, dp.scale());
        assertEquals(91, dp.crtc());
        assertEquals(1.5f, KMSModeSelector.select(outputs, controllers, "DP-1", "1.5").scale());
        assertNull(KMSModeSelector.select(outputs, List.of(74), "DP-1", null));
        assertNull(KMSModeSelector.select(outputs, controllers, "VGA-1", null));
    }

    /// Legacy libinput sources preserve wheel tilt, finger, continuous and fallback distinctions.
    @Test void scrollSource() {
        var state = new KMSPointerState(800, 600);
        assertEquals(HostScrollSource.WHEEL, state.scroll(0, 1, 0).scrollSource());
        assertEquals(HostScrollSource.UNKNOWN, state.scroll(0, 1, 0, 0).scrollSource());
        assertEquals(HostScrollSource.WHEEL, state.scroll(0, 1, 0, 4).scrollSource());
        assertEquals(HostScrollSource.CONTINUOUS, state.scroll(0, 1, 0, 3).scrollSource());
        var sample = state.scroll(0, 1, 0, 2);
        assertEquals(HostScrollSource.TRACKPAD, sample.scrollSource());
        assertTrue(sample.preciseScroll());
        assertEquals(HostScrollPhase.CHANGED, sample.scrollPhase());
        assertFalse(sample.momentumScroll());
    }

    /// Verifies independent contact lifetime, clamping, wheel scale and button chords.
    @Test void pointers() {
        var state = new KMSPointerState(800, 600);
        var move = state.relative(-500, 500, 0);
        assertEquals(0, move.logicalX());
        assertEquals(Math.nextDown(600f), move.logicalY());
        assertEquals(1, state.button(0x110, true, 0).buttonsMask());
        assertEquals(3, state.button(0x111, true, 0).buttonsMask());
        assertEquals(2, state.button(0x110, false, 0).buttonsMask());
        assertEquals(-48, state.scroll(0, -15, 0).scrollDeltaY());
        assertEquals(2, state.touch(0, DOWN, 1, 2, 0).pointerId());
        assertEquals(3, state.touch(1, DOWN, 3, 4, 0).pointerId());
        state.touch(0, MOVE, 900, -10, 0);
        assertEquals(Math.nextDown(800f), state.touch(0, UP, 0, 0, 0).logicalX());
        assertNull(state.touch(0, MOVE, 10, 10, 0));
        assertEquals(4, state.touch(1, CANCEL, 0, 0, 0).logicalY());
    }

    /// Checks canonical formatting and exact signature parity.
    @Test void metadata() throws Exception {
        assertEquals(KMSCall.metadata(), Files.readString(Path.of(
                "src/main/resources/META-INF/native-image/org.glavo.oruto/oruto-platform-kms/reachability-metadata.json")));
    }

    /// Android discovery does not require a display server.
    @Test
    @org.junit.jupiter.api.parallel.ResourceLock(org.junit.jupiter.api.parallel.Resources.SYSTEM_PROPERTIES)
    void androidDiscovery() {
        String previous = System.getProperty("os.name", "");
        try {
            System.setProperty("os.name", "Android");
            var kms = new org.glavo.oruto.platform.kms.KMSPlatformHostProvider();
            assertFalse(kms.isAvailable());
        } finally {
            System.setProperty("os.name", previous);
        }
    }
}
