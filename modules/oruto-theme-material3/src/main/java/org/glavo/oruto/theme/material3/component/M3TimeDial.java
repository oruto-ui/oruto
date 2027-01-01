package org.glavo.oruto.theme.material3.component;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.TimeFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private MD3 `256x256dp` radial clock dial supporting 12h, dual-ring 24h, and minute picking
/// with shortest-arc spring interpolation, pointer drag, keyboard arrows, and rotary {@link FocusEditable}.
@NotNullByDefault
final class M3TimeDial extends Widget implements OverlayPainter, FocusEditable {
    /// Dial diameter in dp.
    static final float DIAMETER = 256f;
    /// Center coordinate in dp.
    private static final float CENTER = DIAMETER * 0.5f;
    /// Standard outer label/handle orbit radius for 12h and minutes.
    private static final float OUTER_R = 100f;
    /// Outer ring radius for 24h hours (`1..12`).
    private static final float OUTER_24_R = 102f;
    /// Inner ring radius for 24h hours (`13..23, 00`).
    private static final float INNER_24_R = 68f;
    /// Boundary radius separating inner and outer rings in 24h mode.
    private static final float RING_SPLIT_R = 85f;
    /// Selector handle diameter in dp.
    private static final float HANDLE_D = 48f;
    /// Center dot diameter in dp.
    private static final float CENTER_DOT_D = 8f;
    /// Minute dot shown inside the handle when between 5-minute marks.
    private static final float INTERMEDIATE_DOT_D = 4f;

    /// Active format (`HOUR_12` or `HOUR_24`).
    private TimeFormat format;
    /// Active unit (`HOUR` or `MINUTE`).
    private M3TimeUnit unit;
    /// Minute snapping step (`1..30`).
    private int minuteStep;
    /// Selected hour (`0..23`).
    private int hour24;
    /// Selected minute (`0..59`).
    private int minute;
    /// Callback invoked with updated `(hour24)` when hour changes.
    private final Consumer<Integer> onHourChange;
    /// Callback invoked with updated `(minute)` when minute changes.
    private final Consumer<Integer> onMinuteChange;
    /// Callback invoked after pointer release while selecting an hour.
    private final Runnable onHourDragComplete;
    /// Smooth shortest-arc angular spring (in degrees, unwrapped for shortest path).
    private final SpringDriver angleSpring = Material3MotionScheme.springDriver();
    /// Smooth radius spring transitioning between inner/outer 24h rings.
    private final SpringDriver radiusSpring = Material3MotionScheme.springDriver();
    /// Last unwrapped target angle in degrees so repeated turns follow shortest arc.
    private float targetAngleDeg;
    /// Whether the pointer is actively dragging the clock hand.
    private boolean dragging;
    /// Constructs the radial clock dial.
    M3TimeDial(TimeFormat format, M3TimeUnit unit, int minuteStep, int hour24, int minute,
               Consumer<Integer> onHourChange, Consumer<Integer> onMinuteChange, Runnable onHourDragComplete) {
        this.format = Objects.requireNonNull(format, "format");
        this.unit = Objects.requireNonNull(unit, "unit");
        this.minuteStep = Math.clamp(minuteStep, 1, 30);
        this.hour24 = Math.floorMod(hour24, 24);
        this.minute = Math.floorMod(minute, 60);
        this.onHourChange = Objects.requireNonNull(onHourChange, "onHourChange");
        this.onMinuteChange = Objects.requireNonNull(onMinuteChange, "onMinuteChange");
        this.onHourDragComplete = Objects.requireNonNull(onHourDragComplete, "onHourDragComplete");
        this.targetAngleDeg = computeAngleDeg();
        float initR = computeRadius();
        angleSpring.snap(targetAngleDeg);
        radiusSpring.snap(initR);
        hitShape(HitShape.circle(CENTER, CENTER, CENTER));
        focusable(true);
        semanticName("Clock dial");
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            switch (e.action()) {
                case DOWN -> {
                    if (e.button() <= 1) {
                        dragging = true;
                        runtime().inputDispatcher().setPointerCapture(e.pointerId(), this, null);
                        pickFromPoint(cx.localX(), cx.localY(), true);
                        cx.stopPropagation();
                    }
                }
                case MOVE -> {
                    if (dragging) {
                        pickFromPoint(cx.localX(), cx.localY(), true);
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (dragging) {
                        dragging = false;
                        runtime().inputDispatcher().releasePointerCapture(e.pointerId());
                        if (this.unit == M3TimeUnit.HOUR) {
                            this.onHourDragComplete.run();
                        }
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> {
                    if (dragging) {
                        dragging = false;
                        runtime().inputDispatcher().releasePointerCapture(e.pointerId());
                    }
                }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) return;
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            int step = switch (e.physicalKey()) {
                case UP, RIGHT -> 1;
                case DOWN, LEFT -> -1;
                default -> 0;
            };
            if (step != 0) {
                stepValue(step);
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    /// Updates dial state without triggering callbacks.
    void sync(TimeFormat format, M3TimeUnit unit, int minuteStep, int hour24, int minute, boolean snap) {
        boolean changed = this.format != format || this.unit != unit || this.minuteStep != minuteStep
                || this.hour24 != hour24 || this.minute != minute;
        this.format = format;
        this.unit = unit;
        this.minuteStep = Math.clamp(minuteStep, 1, 30);
        this.hour24 = Math.floorMod(hour24, 24);
        this.minute = Math.floorMod(minute, 60);
        updateTarget(snap);
        if (changed) markDirty(DirtyDomain.PAINT);
    }

    /// Steps the active unit forward or backward by {@code delta} increments.
    void stepValue(int delta) {
        if (unit == M3TimeUnit.HOUR) {
            hour24 = Math.floorMod(hour24 + delta, 24);
            updateTarget(false);
            onHourChange.accept(hour24);
        } else {
            int snapped = Math.floorMod(minute + delta * minuteStep, 60);
            minute = snapped;
            updateTarget(false);
            onMinuteChange.accept(minute);
        }
        markDirty(DirtyDomain.PAINT);
    }

    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        stepValue(delta);
        return true;
    }

    /// Computes canonical clockwise angle in degrees (`0` = 12 o'clock / 00 minutes).
    private float computeAngleDeg() {
        if (unit == M3TimeUnit.HOUR) {
            return (hour24 % 12) * 30f;
        }
        return minute * 6f;
    }

    /// Computes target handle orbit radius for the current unit, format, and hour.
    private float computeRadius() {
        if (unit == M3TimeUnit.HOUR && format == TimeFormat.HOUR_24) {
            boolean inner = hour24 == 0 || hour24 >= 13;
            return inner ? INNER_24_R : OUTER_24_R;
        }
        return OUTER_R;
    }

    /// Updates shortest-arc unwrapped angle target (and snaps immediately when requested or under reduced motion).
    private void updateTarget(boolean snap) {
        float raw = computeAngleDeg();
        float delta = ((raw - targetAngleDeg) % 360f + 540f) % 360f - 180f;
        targetAngleDeg += delta;
        float r = computeRadius();
        if (snap || dragging || Material3Tokens.from(environment()).motion() == Material3MotionScheme.REDUCED) {
            angleSpring.snap(targetAngleDeg);
            radiusSpring.snap(r);
        }
    }

    /// Maps a local pointer coordinate to the nearest hour or minute value.
    private void pickFromPoint(float localX, float localY, boolean snap) {
        float dx = localX - CENTER;
        float dy = localY - CENTER;
        double dist = Math.hypot(dx, dy);
        double rad = Math.atan2(dx, -dy);
        double deg = (Math.toDegrees(rad) + 360.0) % 360.0;
        if (unit == M3TimeUnit.HOUR) {
            int pos = (int) Math.round(deg / 30.0) % 12;
            if (format == TimeFormat.HOUR_12) {
                boolean pm = hour24 >= 12;
                hour24 = (pm ? 12 : 0) + pos;
            } else {
                boolean inner = dist < RING_SPLIT_R;
                if (inner) {
                    hour24 = pos == 0 ? 0 : pos + 12;
                } else {
                    hour24 = pos == 0 ? 12 : pos;
                }
            }
            updateTarget(snap);
            onHourChange.accept(hour24);
        } else {
            int rawMin = (int) Math.round(deg / 6.0) % 60;
            int stepped = Math.floorMod(Math.round((float) rawMin / minuteStep) * minuteStep, 60);
            minute = stepped;
            updateTarget(snap);
            onMinuteChange.accept(minute);
        }
        markDirty(DirtyDomain.PAINT);
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.SLIDER;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(DIAMETER, DIAMETER));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Cache key for short numeric clock dial labels.
    private record ShapeKey(String text, float size, int weight) {}
    /// Cached shaped layouts keyed on text, size, and weight for the current font chain and locale.
    private final Map<ShapeKey, TextLayoutResult> shapeCache = new HashMap<>();
    /// Font chain backing {@link #shapeCache}.
    private @Nullable org.glavo.oruto.text.FontFallbackChain cachedFonts;
    /// Font manager revision backing {@link #shapeCache}.
    private long cachedFontRevision = -1L;
    /// Locale backing {@link #shapeCache}.
    private @Nullable Locale cachedLocale;
    /// Total layout engine invocations performed (exposed for regression tests).
    private int shapeMissCount;

    /// Returns the number of cache misses sent to the text layout engine.
    int shapeMissCount() {
        return shapeMissCount;
    }

    /// Shapes a short numeric dial label, reusing cached layouts across frames.
    private @Nullable TextLayoutResult shape(String text, float size, int weight) {
        if (text.isEmpty() || !environment().containsLocal(TextWidget.FONTS)) return null;
        var env = environment();
        var fonts = env.get(TextWidget.FONTS);
        long rev = env.containsLocal(org.glavo.oruto.core.environment.Environment.FONT_MANAGER)
                ? env.get(org.glavo.oruto.core.environment.Environment.FONT_MANAGER).revision() : 0L;
        var loc = env.get(org.glavo.oruto.core.environment.Environment.LOCALE);
        if (fonts != cachedFonts || rev != cachedFontRevision || !Objects.equals(loc, cachedLocale)) {
            shapeCache.clear();
            cachedFonts = fonts;
            cachedFontRevision = rev;
            cachedLocale = loc;
        }
        var key = new ShapeKey(text, size, weight);
        @Nullable var cached = shapeCache.get(key);
        if (cached != null) return cached;
        var style = org.glavo.oruto.text.TextStyle.builder(fonts, size)
                .variations(List.of(VariationSetting.weight(weight)))
                .build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.LTR, TextAlign.START, rev, 1);
        var result = runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        shapeCache.put(key, result);
        shapeMissCount++;
        org.glavo.oruto.theme.material3.internal.PickerShapeCacheStats.recordTimeDialMiss();
        return result;
    }

    /// Draws centered label text at `(cx, cy)`.
    private void drawLabel(Canvas canvas, String label, float cx, float cy, float fontSize, int weight, Color ink) {
        var shaped = shape(label, fontSize, weight);
        if (shaped == null) return;
        canvas.drawGlyphRuns(shaped.glyphRuns(),
                cx - shaped.extent().width() * 0.5f,
                cy - shaped.extent().height() * 0.5f,
                Brush.solid(ink));
    }

    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        var typo = tokens.typography();
        var scheme = tokens.motion();

        float cx = bounds.x() + bounds.width() * 0.5f;
        float cy = bounds.y() + bounds.height() * 0.5f;
        float scale = Math.min(bounds.width(), bounds.height()) / DIAMETER;
        float faceR = CENTER * scale;

        // Dial face.
        canvas.fillCircle(cx, cy, faceR, Brush.solid(colors.surfaceContainerHighest()));

        // Animated hand angle and radius.
        float animDeg = dragging ? targetAngleDeg
                : angleSpring.animateTo(this, targetAngleDeg, scheme.fastSpatial());
        float animR = (dragging ? computeRadius()
                : radiusSpring.animateTo(this, computeRadius(), scheme.fastSpatial())) * scale;
        double rad = Math.toRadians(animDeg);
        float hx = cx + (float) Math.sin(rad) * animR;
        float hy = cy - (float) Math.cos(rad) * animR;

        // Center dot, 2dp radial line, and 48dp selector handle.
        canvas.fillCircle(cx, cy, CENTER_DOT_D * 0.5f * scale, Brush.solid(colors.primary()));
        var pb = org.glavo.oruto.scene.Path.builder();
        pb.moveTo(cx, cy);
        pb.lineTo(hx, hy);
        canvas.strokePath(pb.build(), org.glavo.oruto.scene.Stroke.width(2f * scale), Brush.solid(colors.primary()));
        canvas.fillCircle(hx, hy, HANDLE_D * 0.5f * scale, Brush.solid(colors.primary()));

        if (unit == M3TimeUnit.MINUTE && minute % 5 != 0) {
            canvas.fillCircle(hx, hy, INTERMEDIATE_DOT_D * 0.5f * scale, Brush.solid(colors.onPrimary()));
        }

        // Numerals.
        var bodyLarge = typo.bodyLarge();
        var bodyMedium = typo.bodyMedium();
        if (unit == M3TimeUnit.HOUR) {
            if (format == TimeFormat.HOUR_12) {
                int selected12 = hour24 % 12 == 0 ? 12 : hour24 % 12;
                for (int i = 0; i < 12; i++) {
                    int value = i == 0 ? 12 : i;
                    double a = Math.toRadians(i * 30.0);
                    float lx = cx + (float) Math.sin(a) * OUTER_R * scale;
                    float ly = cy - (float) Math.cos(a) * OUTER_R * scale;
                    boolean active = value == selected12 && Math.hypot(lx - hx, ly - hy) <= HANDLE_D * 0.45f * scale;
                    drawLabel(canvas, Integer.toString(value), lx, ly,
                            bodyLarge.fontSize() * scale, bodyLarge.fontWeight(),
                            active ? colors.onPrimary() : colors.onSurface());
                }
            } else {
                // Outer ring: 12, 1..11
                for (int i = 0; i < 12; i++) {
                    int value = i == 0 ? 12 : i;
                    double a = Math.toRadians(i * 30.0);
                    float lx = cx + (float) Math.sin(a) * OUTER_24_R * scale;
                    float ly = cy - (float) Math.cos(a) * OUTER_24_R * scale;
                    boolean active = hour24 == value && Math.hypot(lx - hx, ly - hy) <= HANDLE_D * 0.45f * scale;
                    drawLabel(canvas, Integer.toString(value), lx, ly,
                            bodyLarge.fontSize() * scale, bodyLarge.fontWeight(),
                            active ? colors.onPrimary() : colors.onSurface());
                }
                // Inner ring: 00, 13..23
                for (int i = 0; i < 12; i++) {
                    int value = i == 0 ? 0 : i + 12;
                    String text = String.format("%02d", value);
                    double a = Math.toRadians(i * 30.0);
                    float lx = cx + (float) Math.sin(a) * INNER_24_R * scale;
                    float ly = cy - (float) Math.cos(a) * INNER_24_R * scale;
                    boolean active = hour24 == value && Math.hypot(lx - hx, ly - hy) <= HANDLE_D * 0.45f * scale;
                    drawLabel(canvas, text, lx, ly,
                            bodyMedium.fontSize() * scale, bodyMedium.fontWeight(),
                            active ? colors.onPrimary() : colors.onSurface());
                }
            }
        } else {
            for (int i = 0; i < 12; i++) {
                int value = i * 5;
                String text = String.format("%02d", value);
                double a = Math.toRadians(i * 30.0);
                float lx = cx + (float) Math.sin(a) * OUTER_R * scale;
                float ly = cy - (float) Math.cos(a) * OUTER_R * scale;
                boolean active = minute == value && Math.hypot(lx - hx, ly - hy) <= HANDLE_D * 0.45f * scale;
                drawLabel(canvas, text, lx, ly,
                        bodyLarge.fontSize() * scale, bodyLarge.fontWeight(),
                        active ? colors.onPrimary() : colors.onSurface());
            }
        }

        // Focus ring around the dial perimeter.
        if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
            M3Typography.outerFocusRing(this, canvas, bounds.outset(6f, 6f), bounds, faceR);
        }
    }
}
