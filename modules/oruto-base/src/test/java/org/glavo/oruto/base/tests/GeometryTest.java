package org.glavo.oruto.base.tests;

import org.glavo.oruto.base.*;
import org.glavo.oruto.base.geometry.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Geometric boundaries and transformation conventions.
@NotNullByDefault
class GeometryTest {
    /// Published tokens observe cancellation without exposing mutation.
    @Test
    void cancellation() throws InterruptedException {
        var source = new CancellationSource();
        var token = source.token();
        assertSame(token, source.token());
        assertFalse(token.isCancelled());
        var observer = Thread.startVirtualThread(() -> {
            while (!token.isCancelled() && !Thread.currentThread().isInterrupted()) {
                Thread.onSpinWait();
            }
        });
        source.cancel();
        source.cancel();
        try {
            assertTrue(observer.join(java.time.Duration.ofSeconds(5)));
        } finally {
            observer.interrupt();
        }
        assertTrue(source.isCancelled());
        assertThrows(OperationCancelledException.class, token::throwIfCancelled);
        assertSame(CancellationToken.none(), CancellationToken.none());
        CancellationToken.none().throwIfCancelled();
    }

    /// Pixel geometry is half-open and rejects integer overflow.
    @Test
    void pixels() {
        assertEquals(new IntPoint(2, -1), IntPoint.ZERO.translate(2, -1));
        assertThrows(ArithmeticException.class, () -> new IntPoint(Integer.MAX_VALUE, 1).translate(1, 0));
        assertEquals(4_900_000_000L, new IntSize(70000, 70000).pixelCount());
        assertThrows(IllegalArgumentException.class, () -> new IntSize(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new IntRect(Integer.MAX_VALUE, 0, 1, 1));
        var a = IntRect.ofSize(new IntSize(4, 5));
        var b = new IntRect(2, 2, 4, 4);
        assertTrue(a.contains(0, 0));
        assertFalse(a.contains(4, 2));
        assertTrue(a.contains(a.intersect(b)));
        assertEquals(new IntRect(2, 2, 2, 3), a.intersect(b));
        assertEquals(new IntRect(0, 0, 6, 6), a.union(b));
        assertEquals(a, a.union(IntRect.EMPTY));
        assertFalse(a.intersects(new IntRect(1, 1, 0, 1)));
        assertEquals(IntRect.EMPTY, a.intersect(new IntRect(4, 0, 1, 1)));
    }

    /// Floating geometry rejects nonfinite input and preserves empty sets.
    @Test
    void geometry() {
        var p = new Point(3, 4);
        assertEquals(5, p.distanceTo(Point.ZERO));
        assertEquals(p.scale(2), p.add(p));
        assertEquals(Point.ZERO, p.subtract(p));
        assertEquals(p.scale(0.5f), Point.ZERO.lerp(p, 0.5f));
        assertThrows(IllegalArgumentException.class, () -> new Point(Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new Size(1, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> Rect.ofLTRB(3, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> CornerRadii.all(-1));
        var rect = Rect.ofLTRB(1, 2, 7, 6);
        assertTrue(rect.contains(1, 2));
        assertFalse(rect.contains(1, 6));
        assertEquals(4, rect.centerX());
        assertEquals(4, rect.centerY());
        assertEquals(rect, rect.inset(1, 1).outset(1, 1));
        assertTrue(rect.inset(10, 10).isEmpty());
        assertEquals(rect, rect.union(Rect.EMPTY));
        assertEquals(Rect.EMPTY, rect.intersect(new Rect(7, 2, 1, 2)));
        var other = new Rect(4, 4, 5, 5);
        assertEquals(new Rect(4, 4, 3, 2), rect.intersect(other));
        assertEquals(Rect.ofLTRB(1, 2, 9, 9), rect.union(other));
        assertEquals(new CornerRadii(3, 2, 1, 1),
                RoundedRect.of(rect, new CornerRadii(6, 4, 2, 2)).normalizedRadii());
        assertEquals(CornerRadii.ZERO, RoundedRect.of(0, 0, 0, 4, 4).normalizedRadii());
    }

    /// Composition acts right to left and handles singular transforms.
    @Test
    void transforms() {
        var a = Affine.translate(4, 6).multiply(Affine.scale(-2, 3));
        assertTrue(Affine.IDENTITY.isIdentity());
        assertTrue(Affine.translate(4, 6).isTranslationOnly());
        assertTrue(a.isAxisAligned());
        assertFalse(Affine.skew(1, 0).isAxisAligned());
        assertEquals(-6, a.determinant());
        assertEquals(new Point(2, 9), a.transform(new Point(1, 1)));
        assertEquals(new Rect(0, 6, 4, 3), a.transformBounds(new Rect(0, 0, 2, 1)));
        assertNull(Affine.scale(0, 1).invert());
        var turn = Affine.rotate((float) (Math.PI / 2));
        assertEquals(1, turn.transform(new Point(1, 0)).y(), 1e-6);
        var bounds = turn.transformBounds(new Rect(0, 0, 4, 3));
        assertEquals(-3, bounds.minX(), 1e-6);
        assertEquals(4, bounds.height(), 1e-6);
        var composed = a.multiply(turn);
        var p = new Point(5, 8);
        assertEquals(0, p.distanceTo(composed.invert().transform(composed.transform(p))), 1e-5);
        assertThrows(IllegalArgumentException.class, () -> Affine.scale(Float.NaN, 1));
    }
}
