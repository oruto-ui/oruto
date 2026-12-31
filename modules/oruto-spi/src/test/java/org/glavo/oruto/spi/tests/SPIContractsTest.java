package org.glavo.oruto.spi.tests;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.controller.ControllerTransitions;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.RadialDeadzone;
import org.glavo.oruto.spi.controller.StickNavigationRepeater;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import org.glavo.oruto.spi.resource.ConsumerId;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.ReliableRecordKind;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.FramePacingMode;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.tray.TrayIconImage;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Boundary conditions of the portable host and session contracts.
@NotNullByDefault
final class SPIContractsTest {
    /// Queue depth and caps reject impossible scheduling requests.
    @Test
    void pacing() {
        assertEquals(new FramePacingConfig(FramePacingMode.ON_DEMAND_VSYNC, 0, 2), FramePacingConfig.DEFAULT);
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
        for (float scale : new float[]{0, -1, Float.POSITIVE_INFINITY, Float.NaN}) {
            assertThrows(IllegalArgumentException.class, () -> new SurfaceMetrics(logical, physical, scale, Rect.EMPTY));
        }
    }

    /// WindowDescriptor defaults to cursor-display centering and preserves other fields when overridden.
    @Test
    void initialPlacement() {
        var descriptor = new WindowDescriptor("Demo", new Size(800, 600), true, false);
        assertEquals(WindowInitialPlacement.CENTER_CURSOR_DISPLAY, descriptor.initialPlacement());
        var primary = descriptor.withInitialPlacement(WindowInitialPlacement.CENTER_PRIMARY);
        assertEquals("Demo", primary.title());
        assertEquals(new Size(800, 600), primary.initialLogicalSize());
        assertTrue(primary.resizable());
        assertFalse(primary.decorated());
        assertEquals(WindowInitialPlacement.CENTER_PRIMARY, primary.initialPlacement());
        assertEquals(new WindowInitialPlacement.Explicit(new Point(120f, 90f)),
                descriptor.withInitialPlacement(WindowInitialPlacement.at(120f, 90f)).initialPlacement());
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
        long g1 = QueueKey.nextGeneration();
        long g2 = QueueKey.nextGeneration();
        assertTrue(g1 > 0 && g2 > g1);
    }

    /// Shared Linux evdev keymap covers comma/period, F13-F24, and distinct L/R HID modifiers.
    @Test
    void linuxEvdevKeymapMappings() {
        assertEquals(188, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.virtualKey(51));
        assertEquals(190, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.virtualKey(52));
        assertEquals(0x36, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(51));
        assertEquals(0x37, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(52));
        assertEquals(0xE0, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(29));
        assertEquals(0xE4, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(97));
        assertEquals(0xE1, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(42));
        assertEquals(0xE5, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(54));
        assertEquals(0xE2, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(56));
        assertEquals(0xE6, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(100));
        assertEquals(0xE3, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(125));
        assertEquals(0xE7, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(126));
        for (int i = 0; i < 12; i++) {
            assertEquals(124 + i, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.virtualKey(183 + i));
            assertEquals(0x68 + i, org.glavo.oruto.spi.surface.LinuxEvdevKeymap.hidUsage(183 + i));
        }
    }

    /// Tray icon images compare and hash by pixel contents rather than array identity.
    @Test
    void trayIconEquality() {
        byte[] a = {1, 2, 3, (byte) 255};
        byte[] b = {1, 2, 3, (byte) 255};
        byte[] c = {1, 2, 4, (byte) 255};
        var first = new TrayIconImage(1, 1, a);
        var second = new TrayIconImage(1, 1, b);
        var third = new TrayIconImage(1, 1, c);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, third);
    }

    /// Switching from 3D back to pixels forces a full upload even when a partial dirty rect is supplied.
    @Test
    void externalSurface3DToPixelsForcesFullUpload() {
        try (var channel = new ExternalSurfaceChannel()) {
            byte[] initial = {10, 20, 30, 40, 10, 20, 30, 40};
            channel.submitPixels(2, 1, 8, GPUTextureFormat.RGBA8_UNORM, true, MemorySegment.ofArray(initial), List.of());
            channel.submit3D(2, 1, (dev, enc, color, depth) -> {}, null);
            byte[] updated = {50, 60, 70, 80, 90, 100, 110, 120};
            channel.submitPixels(2, 1, 8, GPUTextureFormat.RGBA8_UNORM, true,
                    MemorySegment.ofArray(updated), List.of(new IntRect(0, 0, 1, 1)));
            var frame = channel.pixelFrame();
            assertNotNull(frame);
            assertArrayEquals(updated, frame.pixels().toArray(java.lang.foreign.ValueLayout.JAVA_BYTE));
        }
    }

    /// Non-finite controller inputs are rejected or neutralized without stuck repeats or spam.
    @Test
    void controllerNonFiniteSafety() {
        assertThrows(IllegalArgumentException.class, () -> RadialDeadzone.apply(0.5f, 0f, 0.1f, Float.POSITIVE_INFINITY));
        assertEquals(0f, RadialDeadzone.applyTrigger(Float.NaN, 0.05f));
        assertEquals(1f, RadialDeadzone.applyTrigger(Float.POSITIVE_INFINITY, 0.05f));
        var repeater = new StickNavigationRepeater();
        var emitted = new AtomicInteger();
        repeater.update(1f, 0f, 0L, (action, repeat) -> {
            assertEquals(UINavigationAction.RIGHT, action);
            emitted.incrementAndGet();
        });
        assertTrue(repeater.active());
        repeater.update(Float.NaN, 0f, 100L, (action, repeat) -> emitted.incrementAndGet());
        assertFalse(repeater.active());
        assertEquals(1, emitted.get());
        var transitions = new ControllerTransitions(1L);
        var axisEvents = new AtomicInteger();
        var listener = new org.glavo.oruto.spi.controller.ControllerListener() {
            @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
                axisEvents.incrementAndGet();
            }
        };
        transitions.axis(GamepadAxis.LEFT_X, Float.NaN, 1L, listener);
        transitions.axis(GamepadAxis.LEFT_X, Float.NaN, 2L, listener);
        assertEquals(1, axisEvents.get());
    }
}
