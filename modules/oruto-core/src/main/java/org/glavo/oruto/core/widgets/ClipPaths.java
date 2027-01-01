package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Path;
import org.jetbrains.annotations.NotNullByDefault;

/// Built-in local {@link Path} factories for {@link ClipPath} and {@link ClipPathWidget}.
@NotNullByDefault
public final class ClipPaths {
    /// Relative cubic handle length for a quarter ellipse.
    private static final float K = (float) (4.0 / 3 * Math.tan(Math.PI / 8));

    /// Static utility factories only.
    private ClipPaths() {}

    /// Inscribed circle centered within the target rectangle.
    public static Function<Rect, Path> circle() {
        return rect -> {
            float diameter = Math.min(rect.width(), rect.height());
            if (diameter <= 0f) return Path.EMPTY;
            float r = diameter * 0.5f;
            float cx = rect.x() + rect.width() * 0.5f;
            float cy = rect.y() + rect.height() * 0.5f;
            return Path.builder().addCircle(cx, cy, r).build();
        };
    }

    /// Oval inscribed to the full bounds of the target rectangle.
    public static Function<Rect, Path> oval() {
        return rect -> {
            if (rect.isEmpty()) return Path.EMPTY;
            float rx = rect.width() * 0.5f;
            float ry = rect.height() * 0.5f;
            float cx = rect.x() + rx;
            float cy = rect.y() + ry;
            float kx = K * rx;
            float ky = K * ry;
            var builder = Path.builder();
            builder.moveTo(cx + rx, cy);
            builder.cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry);
            builder.cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy);
            builder.cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry);
            builder.cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy);
            builder.closePath();
            return builder.build();
        };
    }

    /// Rounded rectangle matching {@code radii}.
    public static Function<Rect, Path> roundedRect(CornerRadii radii) {
        Objects.requireNonNull(radii, "radii");
        return rect -> rect.isEmpty() ? Path.EMPTY : Path.builder().addRoundedRect(RoundedRect.of(rect, radii)).build();
    }

    /// Regular polygon with {@code sides >= 3} inscribed in the target rectangle.
    ///
    /// {@code rotationRadians = -Math.PI / 2} places the first vertex at the top center.
    public static Function<Rect, Path> regularPolygon(int sides, float rotationRadians) {
        if (sides < 3) throw new IllegalArgumentException("sides must be >= 3");
        if (!Float.isFinite(rotationRadians)) throw new IllegalArgumentException("rotationRadians must be finite");
        return rect -> {
            float radius = Math.min(rect.width(), rect.height()) * 0.5f;
            if (radius <= 0f) return Path.EMPTY;
            float cx = rect.x() + rect.width() * 0.5f;
            float cy = rect.y() + rect.height() * 0.5f;
            var builder = Path.builder();
            double step = (Math.PI * 2.0) / sides;
            for (int i = 0; i < sides; i++) {
                double angle = rotationRadians + i * step;
                float px = cx + (float) (Math.cos(angle) * radius);
                float py = cy + (float) (Math.sin(angle) * radius);
                if (i == 0) builder.moveTo(px, py);
                else builder.lineTo(px, py);
            }
            builder.closePath();
            return builder.build();
        };
    }

    /// Regular star polygon with {@code points >= 3} outer points and {@code innerRadiusRatio} in {@code (0, 1)}.
    public static Function<Rect, Path> star(int points, float innerRadiusRatio, float rotationRadians) {
        if (points < 3) throw new IllegalArgumentException("points must be >= 3");
        if (!(innerRadiusRatio > 0f && innerRadiusRatio < 1f)) {
            throw new IllegalArgumentException("innerRadiusRatio must be in (0, 1)");
        }
        if (!Float.isFinite(rotationRadians)) throw new IllegalArgumentException("rotationRadians must be finite");
        return rect -> {
            float outer = Math.min(rect.width(), rect.height()) * 0.5f;
            if (outer <= 0f) return Path.EMPTY;
            float inner = outer * innerRadiusRatio;
            float cx = rect.x() + rect.width() * 0.5f;
            float cy = rect.y() + rect.height() * 0.5f;
            var builder = Path.builder();
            int vertices = points * 2;
            double step = Math.PI / points;
            for (int i = 0; i < vertices; i++) {
                double angle = rotationRadians + i * step;
                float r = (i & 1) == 0 ? outer : inner;
                float px = cx + (float) (Math.cos(angle) * r);
                float py = cy + (float) (Math.sin(angle) * r);
                if (i == 0) builder.moveTo(px, py);
                else builder.lineTo(px, py);
            }
            builder.closePath();
            return builder.build();
        };
    }

    /// Chamfered (beveled) rectangle cutting {@code bevel} units from each corner.
    public static Function<Rect, Path> beveledRect(float bevel) {
        if (!(bevel >= 0f && Float.isFinite(bevel))) {
            throw new IllegalArgumentException("bevel must be >= 0 and finite");
        }
        return rect -> {
            if (rect.isEmpty()) return Path.EMPTY;
            float b = Math.min(bevel, Math.min(rect.width(), rect.height()) * 0.5f);
            float l = rect.x(), t = rect.y(), r = rect.maxX(), bt = rect.maxY();
            var builder = Path.builder();
            builder.moveTo(l + b, t);
            builder.lineTo(r - b, t);
            builder.lineTo(r, t + b);
            builder.lineTo(r, bt - b);
            builder.lineTo(r - b, bt);
            builder.lineTo(l + b, bt);
            builder.lineTo(l, bt - b);
            builder.lineTo(l, t + b);
            builder.closePath();
            return builder.build();
        };
    }
}
