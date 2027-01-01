package org.glavo.oruto.scene.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.PlaneAssignmentPlanner;
import org.glavo.oruto.scene.PlaneAssignmentPlanner.Candidate;
import org.glavo.oruto.scene.PlaneAssignmentPlanner.ExternalCandidate;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link PlaneAssignmentPlanner} scoring, rejection rules, hole-punching, and atomic drop-down.
@NotNullByDefault
class PlaneAssignmentPlannerTest {
    /// Creates a minimal valid NV12 or P010 planar YUV buffer handle.
    private static PlaneBufferHandle.PlanarYUVBuffer yuv(PlanePixelFormat format, int w, int h) {
        int bps = format.primaryBytesPerPixel();
        int yStride = w * bps;
        int uvStride = ((w + 1) / 2) * 2 * bps;
        return new PlaneBufferHandle.PlanarYUVBuffer(
                w, h, format,
                MemorySegment.ofArray(new byte[yStride * h]), yStride,
                MemorySegment.ofArray(new byte[uvStride * ((h + 1) / 2)]), uvStride,
                PlaneBufferHandle.ColorMatrix.BT709,
                PlaneBufferHandle.ColorRange.LIMITED);
    }

    /// Creates a minimal valid opaque XRGB8888 buffer handle.
    private static PlaneBufferHandle.LinearRGBABuffer rgb(int w, int h) {
        int stride = w * 4;
        return new PlaneBufferHandle.LinearRGBABuffer(
                w, h, PlanePixelFormat.XRGB8888,
                MemorySegment.ofArray(new byte[stride * h]), stride);
    }

    /// Capabilities supporting 2 underlays, 2 overlays, YUV/RGB, scaling, and rect clipping.
    private static PlaneCapabilities fullCaps(int maxUnderlays, int maxOverlays) {
        return new PlaneCapabilities(
                Set.of(PlaneRole.PRIMARY, PlaneRole.UNDERLAY, PlaneRole.OVERLAY),
                Set.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.ARGB8888, PlanePixelFormat.NV12, PlanePixelFormat.P010),
                maxUnderlays, maxOverlays,
                true, true, true, false, true,
                0.25f, 4.0f);
    }

    /// Scoring prioritizes P010 > NV12 > larger opaque RGB surface when plane slots are limited.
    @Test
    void scoringPrioritizesPlanarYUVOverRGB() {
        var planner = new PlaneAssignmentPlanner();
        var nv12 = new Candidate(1L, PlaneRole.UNDERLAY, new Rect(0, 0, 640, 360),
                new IntRect(0, 0, 640, 360), -1, 1f, Affine.IDENTITY, false, false, false, 30f,
                yuv(PlanePixelFormat.NV12, 640, 360));
        var p010 = new Candidate(2L, PlaneRole.UNDERLAY, new Rect(0, 0, 640, 360),
                new IntRect(0, 0, 640, 360), -2, 1f, Affine.IDENTITY, false, false, false, 30f,
                yuv(PlanePixelFormat.P010, 640, 360));
        var bigRgb = new Candidate(3L, PlaneRole.UNDERLAY, new Rect(0, 0, 900, 500),
                new IntRect(0, 0, 900, 500), -3, 1f, Affine.IDENTITY, false, false, false, 30f,
                rgb(900, 500));

        assertTrue(PlaneAssignmentPlanner.score(640L * 360L, 30f, PlanePixelFormat.P010)
                > PlaneAssignmentPlanner.score(640L * 360L, 30f, PlanePixelFormat.NV12));
        assertTrue(PlaneAssignmentPlanner.score(640L * 360L, 30f, PlanePixelFormat.NV12)
                > PlaneAssignmentPlanner.score(900L * 500L, 30f, PlanePixelFormat.XRGB8888));

        var plan = planner.evaluateCandidates(List.of(bigRgb, nv12, p010), List.of(), fullCaps(1, 0), null);
        assertEquals(1, plan.planes().size());
        assertEquals(2L, plan.planes().getFirst().layerId());
        assertEquals(List.of(new IntRect(0, 0, 640, 360)), plan.holePunchRects());
    }

    /// Rejects non-axis-aligned transforms, path clips, and unsupported rounded clips.
    @Test
    void rejectsNonAxisAlignedAndComplexClips() {
        var planner = new PlaneAssignmentPlanner();
        float c = (float) Math.cos(Math.PI / 4);
        float s = (float) Math.sin(Math.PI / 4);
        var rotated = new Candidate(10L, PlaneRole.UNDERLAY, new Rect(0, 0, 320, 180),
                new IntRect(0, 0, 320, 180), -1, 1f, new Affine(c, -s, 0, s, c, 0),
                false, false, false, 60f, yuv(PlanePixelFormat.NV12, 320, 180));
        var pathClipped = new Candidate(11L, PlaneRole.UNDERLAY, new Rect(0, 0, 320, 180),
                new IntRect(0, 0, 320, 180), -1, 1f, Affine.IDENTITY,
                true, false, false, 60f, yuv(PlanePixelFormat.NV12, 320, 180));
        var roundedClipped = new Candidate(12L, PlaneRole.UNDERLAY, new Rect(0, 0, 320, 180),
                new IntRect(0, 0, 320, 180), -1, 1f, Affine.IDENTITY,
                false, true, false, 60f, yuv(PlanePixelFormat.NV12, 320, 180));

        var plan = planner.evaluateCandidates(List.of(rotated, pathClipped, roundedClipped), List.of(),
                fullCaps(2, 0), null);
        assertTrue(plan.isEmpty());
        assertTrue(plan.holePunchRects().isEmpty());
    }

    /// Rejects candidates overlapping OpticalGlassSpec bounds while accepting non-overlapping ones.
    @Test
    void rejectsOpticalGlassOverlapAndEmitsHolePunchForCleanUnderlay() {
        var videoOverlapped = new ExternalSurfaceId(1);
        var videoClean = new ExternalSurfaceId(2);
        var dl = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, 800, 600), Brush.solid(Color.BLACK));
            c.drawExternalSurface(videoOverlapped, 1L, new Rect(0, 0, 320, 200));
            c.drawExternalSurface(videoClean, 1L, new Rect(400, 100, 320, 180));
            c.drawOpticalGlass(RoundedRect.of(100, 50, 120, 80, 12),
                    OpticalGlassSpec.frosted(12f, Color.srgb(1f, 1f, 1f, 0.2f)));
        });
        var scene = Scene.of(1L, new Size(800, 600), 1f, Color.BLACK, new DisplayListNode(1L, Point.ZERO, dl));
        var planner = new PlaneAssignmentPlanner();
        var buf = yuv(PlanePixelFormat.NV12, 320, 180);

        var plan = planner.evaluate(scene, null, fullCaps(2, 0), null, (id, rev) ->
                new ExternalCandidate(PlaneRole.UNDERLAY, new Rect(0, 0, 320, 180), 60f, buf));

        assertEquals(1, plan.planes().size());
        assertEquals(videoClean.value(), plan.planes().getFirst().layerId());
        assertEquals(List.of(new IntRect(400, 100, 320, 180)), plan.holePunchRects());
        assertFalse(plan.isAssigned(videoOverlapped.value()));
        assertTrue(plan.isAssigned(videoClean.value()));
    }

    /// Runs atomic validation drop-down until accepted or empty fallback.
    @Test
    void validationDropDownAndReusedPlanInstance() {
        var planner = new PlaneAssignmentPlanner();
        var high = new Candidate(1L, PlaneRole.UNDERLAY, new Rect(0, 0, 640, 360),
                new IntRect(0, 0, 640, 360), -1, 1f, Affine.IDENTITY, false, false, false, 60f,
                yuv(PlanePixelFormat.P010, 640, 360));
        var low = new Candidate(2L, PlaneRole.OVERLAY, new Rect(0, 0, 128, 128),
                new IntRect(10, 10, 128, 128), 1, 1f, Affine.IDENTITY, false, false, false, 15f,
                rgb(128, 128));
        var caps = fullCaps(1, 1);
        var calls = new AtomicInteger();
        var validator = new PlaneCompositionCapability() {
            @Override public PlaneCapabilities capabilities() { return caps; }
            @Override public boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) {
                calls.incrementAndGet();
                return planes.size() <= 1;
            }
            @Override public boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) { return true; }
            @Override public void clearAuxPlanes() {}
        };

        var plan1 = planner.evaluateCandidates(List.of(low, high), List.of(), caps, validator);
        assertEquals(2, calls.get());
        assertEquals(1, plan1.planes().size());
        assertEquals(1L, plan1.planes().getFirst().layerId());
        assertEquals(List.of(new IntRect(0, 0, 640, 360)), plan1.holePunchRects());

        // Reject everything -> clean fallback to zero auxiliary planes and zero hole punches.
        var rejectAll = new PlaneCompositionCapability() {
            @Override public PlaneCapabilities capabilities() { return caps; }
            @Override public boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) { return false; }
            @Override public boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) { return false; }
            @Override public void clearAuxPlanes() {}
        };
        var plan2 = planner.evaluateCandidates(List.of(low, high), List.of(), caps, rejectAll);
        assertSame(plan1, plan2);
        assertTrue(plan2.isEmpty());
        assertTrue(plan2.holePunchRects().isEmpty());
    }
}
