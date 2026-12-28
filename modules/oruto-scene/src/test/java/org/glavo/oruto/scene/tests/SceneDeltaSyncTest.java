package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.sync.SceneDeltaEngine;
import org.glavo.oruto.scene.sync.ScenePatchOp;
import org.glavo.oruto.scene.tree.*;
import org.glavo.oruto.spi.session.ReliableRecord;
import org.glavo.oruto.spi.session.ReliableRecordKind;
import org.glavo.oruto.spi.session.SyncDeliveryMode;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies lossless in-memory patches, compaction and base-independent recovery.
@NotNullByDefault
final class SceneDeltaSyncTest {
    /// Viewport in logical units.
    private static final Size SIZE = new Size(80, 60);
    /// Local drawing and clipping area.
    private static final Rect BOX = new Rect(1, 2, 40, 40);

    /// Captures a group with stable logical identity.
    private static Scene group(long version, SceneNode... children) {
        return Scene.of(version, SIZE, 1, Color.WHITE, new GroupNode(0, List.of(children)));
    }

    /// Captures a leaf whose dependencies include both resource namespaces.
    private static DisplayListNode leaf(long id, int offset, Color color) {
        var glyph = GlyphRun.of(new FontResourceId(1), 12, new int[]{2}, new float[]{0}, new float[]{0}, BOX);
        return new DisplayListNode(id, new Point(offset, 0), DisplayList.record(canvas -> {
            canvas.fillRect(BOX, Brush.solid(color));
            canvas.drawGlyphRun(glyph, 0, 0, Brush.solid(Color.WHITE));
            canvas.drawImage(new ImageResourceId(offset + 1L), BOX);
        }));
    }

    /// Nested decorators and siblings intentionally share an ID.
    private static Scene decorated(long version, double scroll, DisplayListNode first) {
        var group = new GroupNode(3, List.of(first, leaf(3, 10, Color.BLACK), first));
        var layer = new LayerNode(3, LayerSpec.opacity(0.75f), group);
        var clip = new ClipNode(3, new RectClip(BOX), layer);
        var viewport = new ScrollNode(3, BOX, -17.125, scroll, clip);
        return Scene.of(version, new Size(120, 80), 1.25f, Color.BLACK,
                new TransformNode(3, Affine.translate(20, 3), viewport));
    }

    /// Asserts frame settings, logical structure and derived resource sets.
    private static void assertScene(Scene expected, Scene actual) {
        assertEquals(expected.commitVersion(), actual.commitVersion());
        assertEquals(expected.viewportSize(), actual.viewportSize());
        assertEquals(expected.scaleFactor(), actual.scaleFactor());
        assertEquals(expected.backgroundColor(), actual.backgroundColor());
        assertEquals(expected.root(), actual.root());
        assertEquals(expected.imageDependencies(), actual.imageDependencies());
        assertEquals(expected.fontDependencies(), actual.fontDependencies());
        assertEquals(expected.colorFlags(), actual.colorFlags());
        assertEquals(expected.peakLuminance(), actual.peakLuminance());
    }

    /// Verifies all six node kinds, reordering, root replacement and subpixel scroll precision.
    @Test
    void repeatedIdsAndSubpixelScroll() {
        var base = group(10, leaf(3, 0, Color.WHITE));
        var target = decorated(11, 20_000_000.5, leaf(3, 5, Color.BLACK));
        var first = SceneDeltaEngine.diff(9, base, target, List.of());
        assertEquals(SyncDeliveryMode.INCREMENTAL_DELTA, first.deliveryMode());
        assertNull(first.fullSnapshot());
        assertTrue(first.estimatedBytes() > 0);
        assertScene(target, SceneDeltaEngine.apply(base, first));

        var scrolled = decorated(12, 20_000_000.625, leaf(3, 5, Color.BLACK));
        var second = SceneDeltaEngine.diff(9, target, scrolled, List.of());
        assertEquals(1, second.operations().size());
        var change = assertInstanceOf(ScenePatchOp.EditNode.class, second.operations().getFirst());
        assertEquals(20_000_000.625, assertInstanceOf(ScenePatchOp.Scroll.class, change.after()).scrollY());
        assertScene(scrolled, SceneDeltaEngine.apply(target, second));
        assertScene(scrolled, SceneDeltaEngine.apply(base, SceneDeltaEngine.coalesce(first, second)));

        var last = group(13, leaf(3, 9, Color.WHITE), leaf(1, 10, Color.BLACK));
        var delta = SceneDeltaEngine.diff(9, scrolled, last, List.of());
        assertScene(last, SceneDeltaEngine.apply(scrolled, delta));
        var reordered = group(14, leaf(1, 10, Color.BLACK), leaf(3, 9, Color.WHITE));
        var order = SceneDeltaEngine.diff(9, last, reordered, List.of());
        assertEquals(1, order.operations().size());
        assertScene(reordered, SceneDeltaEngine.apply(last, order));
    }

    /// Occurrence numbers survive repeated growth and distinguish every signed ID.
    @Test
    void repeatedExtremeIdsAcrossGrowth() {
        var children = new ArrayList<SceneNode>();
        for (int pass = 0; pass < 3; pass++) {
            for (long id : new long[]{0, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
                children.add(new DisplayListNode(id, new Point(children.size(), pass), DisplayList.EMPTY));
            }
            for (int i = 1; i <= 1200; i++) {
                children.add(new DisplayListNode(i, new Point(i, pass), DisplayList.EMPTY));
            }
        }
        var base = group(1, children.toArray(SceneNode[]::new));
        for (int i = 0; i < 4; i++) {
            int index = 2408 + i;
            children.set(index, leaf(children.get(index).nodeId(), i, Color.BLACK));
        }
        var target = group(2, children.toArray(SceneNode[]::new));
        var delta = SceneDeltaEngine.diff(1, base, target, List.of());
        assertEquals(4, delta.operations().size());
        for (var op : delta.operations()) {
            var key = assertInstanceOf(ScenePatchOp.EditNode.class, op).key();
            assertEquals(key.nodeId() == 0 ? 3 : 2, key.occurrence());
        }
        assertScene(target, SceneDeltaEngine.apply(base, delta));
    }

    /// Restoring metadata and the original tree cancels root changes and all interior edits.
    @Test
    void headerAndRootCancellation() {
        var first = group(0, leaf(4, 0, Color.WHITE));
        var resized = Scene.of(1, new Size(320, 200), 2, Color.BLACK, first.root());
        var resize = SceneDeltaEngine.diff(1, first, resized, List.of());
        assertEquals(1, resize.operations().size());
        assertInstanceOf(ScenePatchOp.UpdateSceneHeader.class, resize.operations().getFirst());
        assertSame(first.root(), SceneDeltaEngine.apply(first, resize).root());

        var replaced = decorated(2, 10, leaf(3, 10, Color.BLACK));
        var restored = group(3, leaf(4, 0, Color.WHITE));
        var replace = SceneDeltaEngine.diff(1, resized, replaced, List.of());
        var restore = SceneDeltaEngine.diff(1, replaced, restored, List.of());
        var delta = SceneDeltaEngine.coalesce(resize, SceneDeltaEngine.coalesce(replace, restore));
        assertTrue(delta.operations().isEmpty());
        assertScene(restored, SceneDeltaEngine.apply(first, delta));
    }

    /// Create, edit, and delete vanish together, even when reliable records span skipped versions.
    @Test
    void inverseOperationsCancelButRecordsSurvive() {
        var a = group(9);
        var b = group(10, leaf(2, 0, Color.WHITE));
        var c = group(11, leaf(2, 3, Color.BLACK));
        var d = group(12);
        var ack = new ReliableRecord(0, ReliableRecordKind.IME_ACK, 10, null, "accepted");
        var announcement = new ReliableRecord(1, ReliableRecordKind.SEMANTIC_ANNOUNCEMENT, 11, null, "ready");
        var control = new ReliableRecord(2, ReliableRecordKind.SESSION_CONTROL, 12, null, "done");
        var batch = new ArrayList<>(List.of(ack));
        var ab = SceneDeltaEngine.diff(2, a, b, batch);
        batch.clear();
        var bc = SceneDeltaEngine.diff(2, b, c, List.of(announcement));
        var cd = SceneDeltaEngine.diff(2, c, d, List.of(control));
        var ac = SceneDeltaEngine.coalesce(ab, bc);
        assertScene(c, SceneDeltaEngine.apply(a, ac));
        assertTrue(ac.operations().size() < ab.operations().size() + bc.operations().size());
        var ad = SceneDeltaEngine.coalesce(ac, cd);
        assertEquals(SyncDeliveryMode.COALESCED_DELTA, ad.deliveryMode());
        assertEquals(9, ad.baseVersion());
        assertEquals(12, ad.targetVersion());
        assertTrue(ad.operations().isEmpty());
        assertEquals(List.of(ack, announcement, control), ad.reliableRecords());
        assertThrows(UnsupportedOperationException.class, () -> ad.reliableRecords().clear());
        assertThrows(UnsupportedOperationException.class, () -> ab.operations().clear());
        assertScene(d, SceneDeltaEngine.apply(a, ad));
        assertThrows(IllegalArgumentException.class, () -> SceneDeltaEngine.coalesce(ab, cd));
        assertThrows(IllegalArgumentException.class, () -> SceneDeltaEngine.coalesce(ab,
                SceneDeltaEngine.diff(3, b, c, List.of())));
        assertThrows(IllegalArgumentException.class, () -> SceneDeltaEngine.apply(b, ad));
    }

    /// Either snapshot position yields a complete replacement, even for a receiver on the wrong version.
    @Test
    void snapshotDominatesIncrementalEdits() {
        var a = group(1);
        var b = group(2, leaf(4, 2, Color.WHITE));
        var c = group(3, leaf(5, 4, Color.BLACK));
        var ack = new ReliableRecord(1, ReliableRecordKind.IME_ACK, 2, null, null);
        var next = new ReliableRecord(2, ReliableRecordKind.SESSION_CONTROL, 3, null, null);
        var earlier = SceneDeltaEngine.snapshot(5, 1, b, List.of(ack));
        var later = SceneDeltaEngine.snapshot(5, 2, c, List.of(next));
        var first = SceneDeltaEngine.coalesce(earlier, SceneDeltaEngine.diff(5, b, c, List.of(next)));
        var second = SceneDeltaEngine.coalesce(SceneDeltaEngine.diff(5, a, b, List.of(ack)), later);
        assertSame(c, second.fullSnapshot());
        for (var result : List.of(first, second, SceneDeltaEngine.coalesce(earlier, later))) {
            assertEquals(SyncDeliveryMode.FULL_SNAPSHOT, result.deliveryMode());
            assertEquals(List.of(ack, next), result.reliableRecords());
            assertEquals(1, result.baseVersion());
            assertEquals(3, result.targetVersion());
            assertTrue(result.operations().isEmpty());
            assertScene(c, SceneDeltaEngine.apply(b, result));
        }
    }
}
