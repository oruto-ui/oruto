package org.glavo.oruto.conformance;

import java.util.List;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Outline sink that normalizes harmless path representation differences between FreeType and Oruto.
/// Mirrors upstream fauntlet's {@code RegularizingPen}:
/// 1. Converts explicit closes into closing {@link PathElement.LineTo} commands when needed.
/// 2. Drops unused {@code moveTo} commands and degenerate zero-length {@code lineTo} segments.
/// 3. Truncates unscaled coordinates toward zero to match FreeType's integer midpoint decomposition.
@NotNullByDefault
public final class RegularizingPen implements GlyphOutlineSink {
    /// Destination list receiving regularized commands.
    private final List<PathElement> target;
    /// Whether coordinates are in scaled pixel units instead of unscaled font units.
    private boolean scaled;
    /// Whether a move command is waiting for a non-degenerate drawing command.
    private boolean hasPendingMove;
    /// Pending move coordinates.
    private float pendingX, pendingY;
    /// Start point of the current contour.
    private float lastStartX, lastStartY;
    /// Whether a previous endpoint exists in the current contour.
    private boolean hasLastEnd;
    /// Most recent endpoint in the current contour.
    private float lastEndX, lastEndY;

    /// Creates a pen writing regularized commands to {@code target}.
    public RegularizingPen(List<PathElement> target, boolean scaled) {
        this.target = target;
        this.scaled = scaled;
    }

    /// Clears the target list and resets contour state for the next glyph.
    public void reset(boolean scaled) {
        this.scaled = scaled;
        target.clear();
        hasPendingMove = false;
        hasLastEnd = false;
        pendingX = pendingY = 0.0f;
        lastStartX = lastStartY = 0.0f;
        lastEndX = lastEndY = 0.0f;
    }

    /// Normalizes signed zero and truncates unscaled coordinates toward zero.
    private float coord(float value) {
        float processed = scaled ? value : (float) (value < 0.0f ? Math.ceil(value) : Math.floor(value));
        return PathElement.normalizeZero(processed);
    }

    /// Emits any deferred move before a visible segment.
    private void flushPendingMove() {
        if (hasPendingMove) {
            target.add(new PathElement.MoveTo(pendingX, pendingY));
            hasPendingMove = false;
        }
    }

    /// Defers the contour start until a non-degenerate segment is drawn.
    @Override public void moveTo(float x, float y) {
        float nx = coord(x);
        float ny = coord(y);
        hasPendingMove = true;
        pendingX = nx;
        pendingY = ny;
        lastStartX = nx;
        lastStartY = ny;
        hasLastEnd = true;
        lastEndX = nx;
        lastEndY = ny;
    }

    /// Drops lines that end at the current point.
    @Override public void lineTo(float x, float y) {
        float nx = coord(x);
        float ny = coord(y);
        if (!hasLastEnd || lastEndX != nx || lastEndY != ny) {
            flushPendingMove();
            target.add(new PathElement.LineTo(nx, ny));
            hasLastEnd = true;
            lastEndX = nx;
            lastEndY = ny;
        }
    }

    /// Records a quadratic segment after flushing any pending move.
    @Override public void quadTo(float cx, float cy, float x, float y) {
        float ncx = coord(cx);
        float ncy = coord(cy);
        float nx = coord(x);
        float ny = coord(y);
        flushPendingMove();
        target.add(new PathElement.QuadTo(ncx, ncy, nx, ny));
        hasLastEnd = true;
        lastEndX = nx;
        lastEndY = ny;
    }

    /// Records a cubic segment after flushing any pending move.
    @Override public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
        float nc1x = coord(c1x);
        float nc1y = coord(c1y);
        float nc2x = coord(c2x);
        float nc2y = coord(c2y);
        float nx = coord(x);
        float ny = coord(y);
        flushPendingMove();
        target.add(new PathElement.CurveTo(nc1x, nc1y, nc2x, nc2y, nx, ny));
        hasLastEnd = true;
        lastEndX = nx;
        lastEndY = ny;
    }

    /// Emits a closing line when the current endpoint differs from the contour start.
    @Override public void closePath() {
        if (hasLastEnd && (lastEndX != lastStartX || lastEndY != lastStartY)) {
            target.add(new PathElement.LineTo(lastStartX, lastStartY));
            lastEndX = lastStartX;
            lastEndY = lastStartY;
        }
    }
}
