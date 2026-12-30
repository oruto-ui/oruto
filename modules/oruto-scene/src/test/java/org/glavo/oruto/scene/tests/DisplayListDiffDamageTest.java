package org.glavo.oruto.scene.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.scene.BlendMode;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies multi-rect {@link DisplayList#diffDamage} precision, soundness across skipped frames,
/// backdrop lens propagation, and conservative fallback rules.
@NotNullByDefault
final class DisplayListDiffDamageTest {
    /// Computes the total area of disjoint rectangles in {@code region}.
    private static float totalArea(DamageRegion region) {
        float sum = 0f;
        for (Rect r : region.rects()) sum += r.width() * r.height();
        return sum;
    }

    /// Returns whether any rectangle in {@code region} fully contains {@code target}.
    private static boolean covers(DamageRegion region, Rect target) {
        for (Rect r : region.rects()) {
            if (r.x() <= target.x() && r.y() <= target.y()
                    && r.maxX() >= target.maxX() && r.maxY() >= target.maxY()) {
                return true;
            }
        }
        return false;
    }

    private static final Color RED = Color.srgb(1f, 0f, 0f);
    private static final Color GREEN = Color.srgb(0f, 1f, 0f);
    private static final Color BLUE = Color.srgb(0f, 0f, 1f);

    /// Identical lists emit zero rects; changing one rounded rect out of 40 emits only that rect;
    /// moving a shadow emits old and new bounds including full blur and spread halo.
    @Test
    void flatPrimitiveDiffAndShadowHalo() {
        var unchanged = DisplayList.record(c -> {
            for (int i = 0; i < 40; i++) {
                c.fillRoundedRect(new RoundedRect(new Rect(i * 12f, 10f, 10f, 10f), CornerRadii.all(2f)),
                        Brush.solid(Color.BLACK));
            }
        });
        var emptyDiff = new ArrayList<Rect>();
        assertTrue(unchanged.diffDamage(unchanged, emptyDiff::add));
        assertTrue(emptyDiff.isEmpty());

        var oneChanged = DisplayList.record(c -> {
            for (int i = 0; i < 40; i++) {
                Color color = i == 17 ? RED : Color.BLACK;
                c.fillRoundedRect(new RoundedRect(new Rect(i * 12f, 10f, 10f, 10f), CornerRadii.all(2f)),
                        Brush.solid(color));
            }
        });
        var rects = new ArrayList<Rect>();
        assertTrue(unchanged.diffDamage(oneChanged, rects::add));
        var expectedRect = new Rect(17 * 12f, 10f, 10f, 10f);
        var builder = DamageRegion.builder();
        for (Rect r : rects) builder.add(r);
        var region = builder.build();
        assertTrue(covers(region, expectedRect));
        assertEquals(expectedRect.width() * expectedRect.height(), totalArea(region), 0.5f);

        var shadowA = new Shadow(2f, 3f, 8f, 4f, Color.srgb(0f, 0f, 0f, 0.5f), false);
        var baseA = new Rect(20f, 20f, 30f, 30f);
        var baseB = new Rect(120f, 40f, 30f, 30f);
        var shListA = DisplayList.record(c -> c.drawShadow(new RoundedRect(baseA, CornerRadii.all(4f)), shadowA));
        var shListB = DisplayList.record(c -> c.drawShadow(new RoundedRect(baseB, CornerRadii.all(4f)), shadowA));
        var shRects = new ArrayList<Rect>();
        assertTrue(shListA.diffDamage(shListB, shRects::add));
        assertEquals(2, shRects.size());
        assertEquals(shadowA.expandBounds(baseA), shRects.get(0));
        assertEquals(shadowA.expandBounds(baseB), shRects.get(1));
    }

    /// Reference-identical nested child DisplayLists skip in O(1); only the 2 changed children emit bounds.
    @Test
    void nestedChildDisplayListSkipAndDiff() {
        var base = new DisplayList[40];
        for (int i = 0; i < 40; i++) {
            float x = (i % 10) * 20f;
            float y = (i / 10) * 20f;
            base[i] = DisplayList.record(c -> c.fillRect(new Rect(x, y, 16f, 16f), Brush.solid(BLUE)));
        }
        var updated = base.clone();
        updated[5] = DisplayList.record(c -> c.fillRect(new Rect(100f, 0f, 16f, 16f), Brush.solid(GREEN)));
        updated[33] = DisplayList.record(c -> c.fillRect(new Rect(60f, 60f, 16f, 16f), Brush.solid(RED)));

        var listA = DisplayList.record(c -> {
            for (var child : base) c.drawDisplayList(child);
        });
        var listB = DisplayList.record(c -> {
            for (var child : updated) c.drawDisplayList(child);
        });
        var rects = new ArrayList<Rect>();
        assertTrue(listA.diffDamage(listB, rects::add));
        assertEquals(2, rects.size());
        var regionBuilder = DamageRegion.builder();
        for (Rect r : rects) regionBuilder.add(r);
        var region = regionBuilder.build();
        assertTrue(covers(region, new Rect(100f, 0f, 16f, 16f)));
        assertTrue(covers(region, new Rect(60f, 60f, 16f, 16f)));
        assertFalse(region.intersects(new Rect(0f, 0f, 16f, 16f)));
    }

    /// Pure child-list composition supports prefix/suffix matching when middle overlays are added or moved.
    @Test
    void crosshairMultiRectDoesNotExplodeBoundingBox() {
        var bg = DisplayList.record(c -> c.fillRect(new Rect(0f, 0f, 800f, 600f), Brush.solid(Color.WHITE)));
        var h1 = DisplayList.record(c -> c.fillRect(new Rect(0f, 100f, 800f, 1f), Brush.solid(Color.BLACK)));
        var v1 = DisplayList.record(c -> c.fillRect(new Rect(200f, 0f, 1f, 600f), Brush.solid(Color.BLACK)));
        var h2 = DisplayList.record(c -> c.fillRect(new Rect(0f, 150f, 800f, 1f), Brush.solid(Color.BLACK)));
        var v2 = DisplayList.record(c -> c.fillRect(new Rect(250f, 0f, 1f, 600f), Brush.solid(Color.BLACK)));

        var scene1 = Scene.of(1L, new Size(800f, 600f), 1f, Color.WHITE, new DisplayListNode(1L, Point.ZERO,
                DisplayList.record(c -> {
                    c.drawDisplayList(bg);
                    c.drawDisplayList(h1);
                    c.drawDisplayList(v1);
                })));
        var scene2 = Scene.of(2L, new Size(800f, 600f), 1f, Color.WHITE, new DisplayListNode(1L, Point.ZERO,
                DisplayList.record(c -> {
                    c.drawDisplayList(bg);
                    c.drawDisplayList(h2);
                    c.drawDisplayList(v2);
                })));

        var damage = SceneDamage.computeDamageRegion(scene1, scene2);
        assertTrue(damage.size() >= 4, "Expected separate crosshair strips, got " + damage.size());
        float areaRatio = totalArea(damage) / (800f * 600f);
        assertTrue(areaRatio < 0.05f, "Expected crosshair damage < 5%, got " + (areaRatio * 100f) + "%");
    }

    /// Comparing skipped frames v1 -> v3 includes both cell A and cell B with zero ghosting.
    @Test
    void skippedFrameDiffIncludesBothChanges() {
        var cellA0 = DisplayList.record(c -> c.fillRect(new Rect(10f, 10f, 20f, 20f), Brush.solid(Color.WHITE)));
        var cellA1 = DisplayList.record(c -> c.fillRect(new Rect(10f, 10f, 20f, 20f), Brush.solid(RED)));
        var cellB0 = DisplayList.record(c -> c.fillRect(new Rect(300f, 200f, 20f, 20f), Brush.solid(Color.WHITE)));
        var cellB1 = DisplayList.record(c -> c.fillRect(new Rect(300f, 200f, 20f, 20f), Brush.solid(BLUE)));

        var v1 = Scene.of(1L, new Size(400f, 300f), 1f, Color.WHITE, new DisplayListNode(1L, Point.ZERO,
                DisplayList.record(c -> {
                    c.drawDisplayList(cellA0);
                    c.drawDisplayList(cellB0);
                })));
        var v3 = Scene.of(3L, new Size(400f, 300f), 1f, Color.WHITE, new DisplayListNode(1L, Point.ZERO,
                DisplayList.record(c -> {
                    c.drawDisplayList(cellA1);
                    c.drawDisplayList(cellB1);
                })));

        var damage = SceneDamage.computeDamageRegion(v1, v3);
        assertTrue(covers(damage, new Rect(10f, 10f, 20f, 20f)));
        assertTrue(covers(damage, new Rect(300f, 200f, 20f, 20f)));
        assertFalse(damage.intersects(new Rect(150f, 100f, 20f, 20f)));
    }

    /// Partial damage from diffDamage intersecting a blurred backdrop layer halo propagates to the layer.
    @Test
    void backdropLensPropagationRespectsDiffDamage() {
        var listA = DisplayList.record(c -> {
            c.fillRect(new Rect(0f, 0f, 20f, 20f), Brush.solid(Color.WHITE));
            c.fillRect(new Rect(180f, 180f, 20f, 20f), Brush.solid(Color.WHITE));
        });
        var listB = DisplayList.record(c -> {
            c.fillRect(new Rect(0f, 0f, 20f, 20f), Brush.solid(Color.BLACK));
            c.fillRect(new Rect(180f, 180f, 20f, 20f), Brush.solid(Color.WHITE));
        });
        var lens = new LayerNode(2L, new LayerSpec(1f, BlendMode.SRC_OVER, new Rect(18f, 18f, 30f, 30f), 6f),
                new GroupNode(3L, List.of()));
        var s1 = Scene.of(1L, new Size(200f, 200f), 1f, Color.WHITE,
                new GroupNode(0L, List.of(new DisplayListNode(1L, Point.ZERO, listA), lens)));
        var s2 = Scene.of(2L, new Size(200f, 200f), 1f, Color.WHITE,
                new GroupNode(0L, List.of(new DisplayListNode(1L, Point.ZERO, listB), lens)));

        var damage = SceneDamage.computeDamageRegion(s1, s2);
        assertTrue(covers(damage, new Rect(18f, 18f, 30f, 30f)));
        assertFalse(damage.intersects(new Rect(180f, 180f, 20f, 20f)));
    }

    /// Changed transforms and exceeding the MAX_DIFF_RECTS budget fall back cleanly to full extent.
    @Test
    void conservativeFallbackOnTransformAndRectBudgetOverflow() {
        var t1 = DisplayList.record(c -> c.withTransform(Affine.translate(10f, 0f),
                inner -> inner.fillRect(new Rect(0f, 0f, 10f, 10f), Brush.solid(Color.BLACK))));
        var t2 = DisplayList.record(c -> c.withTransform(Affine.translate(20f, 0f),
                inner -> inner.fillRect(new Rect(0f, 0f, 10f, 10f), Brush.solid(Color.BLACK))));
        assertFalse(t1.diffDamage(t2, r -> {}));

        var manyA = DisplayList.record(c -> {
            for (int i = 0; i < 20; i++) {
                c.fillRect(new Rect(i * 12f, 0f, 8f, 8f), Brush.solid(Color.BLACK));
            }
        });
        var manyB = DisplayList.record(c -> {
            for (int i = 0; i < 20; i++) {
                c.fillRect(new Rect(i * 12f, 0f, 8f, 8f), Brush.solid(RED));
            }
        });
        assertFalse(manyA.diffDamage(manyB, r -> {}));

        var addedChildA = DisplayList.record(c -> {
            for (int i = 0; i < 20; i++) {
                float x = i * 10f;
                c.drawDisplayList(DisplayList.record(ch -> ch.fillRect(new Rect(x, 0f, 5f, 5f), Brush.solid(Color.BLACK))));
            }
        });
        var addedChildB = DisplayList.record(c -> {
            for (int i = 0; i < 20; i++) {
                float x = i * 10f;
                c.drawDisplayList(DisplayList.record(ch -> ch.fillRect(new Rect(x, 0f, 5f, 5f), Brush.solid(RED))));
            }
        });
        assertFalse(addedChildA.diffDamage(addedChildB, r -> {}));
    }
}
