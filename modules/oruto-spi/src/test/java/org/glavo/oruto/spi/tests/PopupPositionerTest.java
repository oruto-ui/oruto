package org.glavo.oruto.spi.tests;

import org.glavo.oruto.base.geometry.IntPoint;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.PopupPositioner;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for the shared {@link PopupPositioner} geometry helper.
@NotNullByDefault
final class PopupPositionerTest {
    /// Physical work-area positioning handles scale factors, edge flipping, and oversized clamping.
    @Test
    void physicalWorkAreaPositioningAndFlipping() {
        var work = new IntRect(0, 0, 800, 600);
        var size = new Size(100f, 64f);
        var center = new PopupAnchor(new Rect(100f, 100f, 40f, 24f), new Point(4f, 8f), PopupFlipRule.FLIP_BOTH);
        assertEquals(new IntRect(150, 185, 125, 80),
                PopupPositioner.position(center, size, 1.25f, new IntPoint(20, 20), work));

        var edge = new PopupAnchor(new Rect(740f, 560f, 40f, 24f), Point.ZERO, PopupFlipRule.FLIP_BOTH);
        assertEquals(new IntRect(680, 496, 100, 64),
                PopupPositioner.position(edge, size, 1f, IntPoint.ZERO, work));

        var tiny = new IntRect(0, 0, 40, 30);
        assertEquals(tiny, PopupPositioner.position(edge, size, 1f, IntPoint.ZERO, tiny));
        assertThrows(IllegalArgumentException.class,
                () -> PopupPositioner.position(center, size, 0f, IntPoint.ZERO, work));
        assertThrows(IllegalArgumentException.class,
                () -> PopupPositioner.position(center, size, Float.NaN, IntPoint.ZERO, work));
    }

    /// Logical owner-local and bottom-up (AppKit) negative-origin screens flip independently per axis.
    @Test
    void logicalTopDownAndBottomUpFlipping() {
        var area = new Size(100f, 100f);
        for (var rule : PopupFlipRule.values()) {
            boolean flipX = rule == PopupFlipRule.FLIP_HORIZONTAL || rule == PopupFlipRule.FLIP_BOTH;
            boolean flipY = rule == PopupFlipRule.FLIP_VERTICAL || rule == PopupFlipRule.FLIP_BOTH;
            var anchor = new PopupAnchor(new Rect(85f, 80f, 10f, 10f), new Point(1f, 2f), rule);
            assertEquals(new Rect(flipX ? 64f : 70f, flipY ? 58f : 80f, 30f, 20f),
                    PopupPositioner.position(anchor, new Size(30f, 20f), area));
        }

        var screen = new Rect(-100f, 0f, 100f, 100f);
        for (var rule : PopupFlipRule.values()) {
            boolean flipX = rule == PopupFlipRule.FLIP_HORIZONTAL || rule == PopupFlipRule.FLIP_BOTH;
            boolean flipY = rule == PopupFlipRule.FLIP_VERTICAL || rule == PopupFlipRule.FLIP_BOTH;
            var anchor = new PopupAnchor(new Rect(85f, 85f, 10f, 10f), Point.ZERO, rule);
            var placed = PopupPositioner.position(anchor, new Size(20f, 20f), screen, screen, true);
            assertEquals(flipX ? -25f : -20f, placed.x());
            assertEquals(flipY ? 15f : 0f, placed.y());
        }
    }
}
