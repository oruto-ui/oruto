package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Packed contours. Bounds include all control points without flattening curves.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Path {
    /// Path without operations.
    public static final Path EMPTY = new Path(new byte[0], new float[0]);

    /// Ordinal lookup shared by every traversal.
    private static final PathVerb @Unmodifiable [] VERBS = PathVerb.values();
    /// One verb per operation.
    private final byte @Unmodifiable [] verbs;
    /// Consecutive coordinate pairs in verb order.
    private final float @Unmodifiable [] coords;
    /// Local control hull bounds.
    private final Rect controlBounds;

    /// Takes ownership of compact arrays.
    private Path(byte[] verbs, float[] coords) {
        this.verbs = verbs;
        this.coords = coords;
        if (coords.length == 0) {
            controlBounds = Rect.EMPTY;
            return;
        }
        float left = coords[0], right = left, top = coords[1], bottom = top;
        for (int i = 2; i < coords.length; i += 2) {
            left = Math.min(left, coords[i]);
            right = Math.max(right, coords[i]);
            top = Math.min(top, coords[i + 1]);
            bottom = Math.max(bottom, coords[i + 1]);
        }
        controlBounds = Rect.ofLTRB(left, top, right, bottom);
    }

    /// Starts an empty contour builder.
    public static Builder builder() {
        return new Builder();
    }

    /// Whether there are no recorded verbs.
    public boolean isEmpty() {
        return verbs.length == 0;
    }

    /// Number of recorded verbs including implicit moves.
    public int verbCount() {
        return verbs.length;
    }

    /// Includes all endpoints and control points.
    public Rect controlBounds() {
        return controlBounds;
    }

    /// Replays directly into the sink without allocating segment objects.
    public void forEach(PathSink sink) {
        Objects.requireNonNull(sink);
        int i = 0;
        for (byte verb : verbs) {
            switch (VERBS[verb]) {
                case MOVE_TO -> sink.moveTo(coords[i++], coords[i++]);
                case LINE_TO -> sink.lineTo(coords[i++], coords[i++]);
                case QUAD_TO -> sink.quadTo(coords[i++], coords[i++], coords[i++], coords[i++]);
                case CUBIC_TO -> sink.cubicTo(coords[i++], coords[i++], coords[i++], coords[i++], coords[i++], coords[i++]);
                case CLOSE -> sink.closePath();
            }
        }
    }

    /// Maps all coordinates while preserving contour structure.
    public Path transformed(Affine transform) {
        if (transform.isIdentity() || isEmpty()) {
            return this;
        }
        float[] result = new float[coords.length];
        for (int i = 0; i < coords.length; i += 2) {
            float x = coords[i], y = coords[i + 1];
            float tx = transform.m00() * x + transform.m01() * y + transform.m02();
            float ty = transform.m10() * x + transform.m11() * y + transform.m12();
            if (!Float.isFinite(tx) || !Float.isFinite(ty)) {
                throw new IllegalArgumentException("Nonfinite transformed path coordinate");
            }
            result[i] = tx;
            result[i + 1] = ty;
        }
        return new Path(verbs, result);
    }

    /// Compares verbs and coordinates by value.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof Path p
                && Arrays.equals(verbs, p.verbs) && Arrays.equals(coords, p.coords);
    }

    /// Hashes the recorded geometry.
    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(verbs) + Arrays.hashCode(coords);
    }

    /// Missing moves start at the origin or at the last closed contour's start.
    /// Repeated closes are ignored. All coordinates must be finite.
    @NotNullByDefault
    public static final class Builder implements PathSink {
        /// Relative cubic handle length for a quarter circle.
        private static final float K = (float) (4.0 / 3 * Math.tan(Math.PI / 8));
        /// Growable verb storage.
        private byte[] verbs = new byte[16];
        /// Growable position storage.
        private float[] coords = new float[32];
        /// Used lengths of the two arrays.
        private int count, length;
        /// Current contour start.
        private float startX, startY;
        /// Whether a close would end a contour.
        private boolean open;

        /// Starts an empty path.
        private Builder() {
        }

        /// Appends a checked operation, inserting a move when necessary.
        private void append(PathVerb verb, float... values) {
            for (float value : values) {
                if (!Float.isFinite(value)) {
                    throw new IllegalArgumentException("Nonfinite path coordinate");
                }
            }
            if (!open && verb != PathVerb.MOVE_TO) {
                moveTo(startX, startY);
            }
            if (count == verbs.length) {
                verbs = Arrays.copyOf(verbs, count * 2);
            }
            if (length + values.length > coords.length) {
                coords = Arrays.copyOf(coords, coords.length * 2);
            }
            verbs[count++] = (byte) verb.ordinal();
            System.arraycopy(values, 0, coords, length, values.length);
            length += values.length;
        }

        /// Begins a new contour.
        @Override
        public void moveTo(float x, float y) {
            append(PathVerb.MOVE_TO, x, y);
            startX = x;
            startY = y;
            open = true;
        }

        /// Appends a line.
        @Override
        public void lineTo(float x, float y) {
            append(PathVerb.LINE_TO, x, y);
        }

        /// Appends a quadratic Bezier segment.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            append(PathVerb.QUAD_TO, cx, cy, x, y);
        }

        /// Appends a cubic Bezier segment.
        @Override
        public void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y) {
            append(PathVerb.CUBIC_TO, c1x, c1y, c2x, c2y, x, y);
        }

        /// Closes the current contour.
        @Override
        public void closePath() {
            if (open) {
                append(PathVerb.CLOSE);
                open = false;
            }
        }

        /// Adds a closed clockwise rectangle in screen coordinates.
        public Builder addRect(Rect rect) {
            moveTo(rect.x(), rect.y());
            lineTo(rect.maxX(), rect.y());
            lineTo(rect.maxX(), rect.maxY());
            lineTo(rect.x(), rect.maxY());
            closePath();
            return this;
        }

        /// Approximates normalized circular corners with cubic segments.
        public Builder addRoundedRect(RoundedRect rect) {
            var box = rect.bounds();
            var radii = rect.normalizedRadii();
            if (radii.isZero()) {
                return addRect(box);
            }
            float l = box.x(), t = box.y(), r = box.maxX(), b = box.maxY();
            float tl = radii.topLeft(), tr = radii.topRight();
            float bl = radii.bottomLeft(), br = radii.bottomRight();
            moveTo(l + tl, t);
            lineTo(r - tr, t);
            if (tr > 0) {
                cubicTo(r - tr + K * tr, t, r, t + tr - K * tr, r, t + tr);
            }
            lineTo(r, b - br);
            if (br > 0) {
                cubicTo(r, b - br + K * br, r - br + K * br, b, r - br, b);
            }
            lineTo(l + bl, b);
            if (bl > 0) {
                cubicTo(l + bl - K * bl, b, l, b - bl + K * bl, l, b - bl);
            }
            lineTo(l, t + tl);
            if (tl > 0) {
                cubicTo(l, t + tl - K * tl, l + tl - K * tl, t, l + tl, t);
            }
            closePath();
            return this;
        }

        /// Adds a closed four-cubic circle with nonnegative radius.
        public Builder addCircle(float cx, float cy, float radius) {
            if (!(radius >= 0) || !Float.isFinite(radius) || !Float.isFinite(cx + radius)
                    || !Float.isFinite(cx - radius) || !Float.isFinite(cy - radius) || !Float.isFinite(cy + radius)) {
                throw new IllegalArgumentException("Invalid circle");
            }
            float k = K * radius;
            moveTo(cx + radius, cy);
            cubicTo(cx + radius, cy + k, cx + k, cy + radius, cx, cy + radius);
            cubicTo(cx - k, cy + radius, cx - radius, cy + k, cx - radius, cy);
            cubicTo(cx - radius, cy - k, cx - k, cy - radius, cx, cy - radius);
            cubicTo(cx + k, cy - radius, cx + radius, cy - k, cx + radius, cy);
            closePath();
            return this;
        }

        /// Returns a compact snapshot independent of subsequent edits.
        public Path build() {
            return count == 0 ? EMPTY : new Path(Arrays.copyOf(verbs, count), Arrays.copyOf(coords, length));
        }
    }
}
