package org.glavo.oruto.scene3d;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.LineCap;
import org.glavo.oruto.scene.LineJoin;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Compact interactive 3D orientation cube and color-coded axis triad widget bound to {@link CameraControls3D}.
///
/// Clicking any visible cube face snaps or animates the camera to that canonical {@link CameraPreset},
/// dragging orbits the camera directly, and pressing {@code 1}–{@code 7} or arrow keys switches views when focused.
@NotNullByDefault
public final class ViewCube3DWidget extends Widget implements OverlayPainter {
    /// Default square size in logical pixels.
    public static final float DEFAULT_SIZE_DP = 88f;
    /// Pointer movement threshold distinguishing clicks from orbit drags.
    private static final float CLICK_THRESHOLD_DP = 4f;
    /// Interactive pointer cursor feedback.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.POINTER).build();

    /// Canonical face definition in local cube space.
    private record FaceDef(CameraPreset preset, Vec3 normal, Vec3[] corners, Color tint, String label) {}

    /// Projected cube face prepared for back-to-front painting and hit-testing.
    private record ProjectedFace(CameraPreset preset, float[] sx, float[] sy, float depth, float facing,
                                 Color tint, String label, float cx, float cy) {}

    /// The six unit cube faces matching Oruto's right-handed Y-up coordinate system.
    private static final FaceDef[] FACES = {
            new FaceDef(CameraPreset.FRONT, new Vec3(0f, 0f, 1f), new Vec3[] {
                    new Vec3(-1f, -1f, 1f), new Vec3(1f, -1f, 1f), new Vec3(1f, 1f, 1f), new Vec3(-1f, 1f, 1f)
            }, Color.srgb(0.24f, 0.44f, 0.80f), "F"),
            new FaceDef(CameraPreset.BACK, new Vec3(0f, 0f, -1f), new Vec3[] {
                    new Vec3(1f, -1f, -1f), new Vec3(-1f, -1f, -1f), new Vec3(-1f, 1f, -1f), new Vec3(1f, 1f, -1f)
            }, Color.srgb(0.20f, 0.34f, 0.60f), "B"),
            new FaceDef(CameraPreset.RIGHT, new Vec3(1f, 0f, 0f), new Vec3[] {
                    new Vec3(1f, -1f, 1f), new Vec3(1f, -1f, -1f), new Vec3(1f, 1f, -1f), new Vec3(1f, 1f, 1f)
            }, Color.srgb(0.80f, 0.28f, 0.28f), "R"),
            new FaceDef(CameraPreset.LEFT, new Vec3(-1f, 0f, 0f), new Vec3[] {
                    new Vec3(-1f, -1f, -1f), new Vec3(-1f, -1f, 1f), new Vec3(-1f, 1f, 1f), new Vec3(-1f, 1f, -1f)
            }, Color.srgb(0.58f, 0.22f, 0.24f), "L"),
            new FaceDef(CameraPreset.TOP, new Vec3(0f, 1f, 0f), new Vec3[] {
                    new Vec3(-1f, 1f, 1f), new Vec3(1f, 1f, 1f), new Vec3(1f, 1f, -1f), new Vec3(-1f, 1f, -1f)
            }, Color.srgb(0.26f, 0.70f, 0.36f), "T"),
            new FaceDef(CameraPreset.BOTTOM, new Vec3(0f, -1f, 0f), new Vec3[] {
                    new Vec3(-1f, -1f, -1f), new Vec3(1f, -1f, -1f), new Vec3(1f, -1f, 1f), new Vec3(-1f, -1f, 1f)
            }, Color.srgb(0.20f, 0.50f, 0.28f), "BT")
    };

    /// X axis triad stroke color.
    private static final Color AXIS_X_COLOR = Color.srgb(0.94f, 0.28f, 0.28f);
    /// Y axis triad stroke color.
    private static final Color AXIS_Y_COLOR = Color.srgb(0.28f, 0.84f, 0.38f);
    /// Z axis triad stroke color.
    private static final Color AXIS_Z_COLOR = Color.srgb(0.30f, 0.56f, 0.96f);
    /// Highlight tint blended over the hovered face.
    private static final Color HOVER_BORDER_COLOR = Color.srgb(1.0f, 0.90f, 0.32f);
    /// Default face outline color.
    private static final Color EDGE_COLOR = Color.srgb(1f, 1f, 1f, 0.55f);
    /// Crisp face label ink color.
    private static final Color LABEL_COLOR = Color.srgb(0.97f, 0.98f, 1.0f);

    /// Bound camera controls driven by clicks, drags, and keyboard shortcuts.
    private final CameraControls3D controls;
    /// Optional callback invoked whenever user interaction modifies the camera.
    private final @Nullable Runnable onCameraChanged;
    /// Preferred square size in logical pixels.
    private float sizeDp = DEFAULT_SIZE_DP;

    /// Currently hovered cube face, or {@code null}.
    private @Nullable CameraPreset hoveredPreset;
    /// Active captured pointer identifier, or {@code -1}.
    private int dragPointer = -1;
    /// True once pointer movement crosses {@value #CLICK_THRESHOLD_DP}.
    private boolean dragMoved;
    /// Pointer coordinates at drag start.
    private float downX, downY;
    /// Pointer coordinates from the previous move event.
    private float lastX, lastY;
    /// Cached shaped face labels indexed by face order.
    private final @Nullable TextLayoutResult[] labelCache = new TextLayoutResult[FACES.length];
    /// Font chain identity used for {@link #labelCache}.
    private @Nullable FontFallbackChain cachedFontChain;

    /// Creates an interactive view cube bound to {@code controls}.
    public ViewCube3DWidget(CameraControls3D controls) {
        this(controls, null);
    }

    /// Creates an interactive view cube bound to {@code controls} with an optional change listener.
    public ViewCube3DWidget(CameraControls3D controls, @Nullable Runnable onCameraChanged) {
        this.controls = Objects.requireNonNull(controls, "controls");
        this.onCameraChanged = onCameraChanged;
        focusable(true);
        semanticRole(SemanticRole.GROUP);
        semanticDescription("3D View Cube");
        onPointer(EventPhase.AT_TARGET, this::handlePointer);
        onKey(EventPhase.AT_TARGET, this::handleKey);
    }

    /// Returns the bound {@link CameraControls3D}.
    public CameraControls3D controls() {
        return controls;
    }

    /// Preferred square widget dimension in logical pixels.
    public float sizeDp() {
        return sizeDp;
    }

    /// Sets the preferred square widget dimension in logical pixels.
    public ViewCube3DWidget sizeDp(float value) {
        checkMutation();
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("sizeDp must be positive and finite: " + value);
        }
        this.sizeDp = value;
        if (isMounted()) {
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Returns the currently hovered face preset, or {@code null}.
    public @Nullable CameraPreset hoveredPreset() {
        return hoveredPreset;
    }

    /// Supplies pointer cursor feedback.
    @Override
    protected StyleSheet defaultStyle() {
        return DEFAULT_STYLE;
    }

    /// Requests a compact square extent constrained by parent layout limits.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        Size sz = limits.constrain(new Size(sizeDp, sizeDp));
        return LayoutMetrics.of(sz.width(), sz.height());
    }

    /// Reports consistent intrinsic dimensions matching {@link #sizeDp()}.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return sizeDp;
    }

    /// Releases any active pointer capture when unmounted.
    @Override
    protected void onUnmount() {
        if (dragPointer >= 0) {
            runtime().inputDispatcher().releasePointerCapture(dragPointer);
            dragPointer = -1;
            dragMoved = false;
        }
        hoveredPreset = null;
        super.onUnmount();
    }

    /// Paints the sorted cube faces, face labels, and color-coded X/Y/Z axis triad.
    @Override
    public void paintOverlay(Canvas canvas, Rect area) {
        float w = area.width();
        float h = area.height();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float size = Math.min(w, h);
        float cx = area.x() + w * 0.5f;
        float cy = area.y() + h * 0.5f;
        float radius = size * 0.28f;

        Camera3D cam = controls.camera();
        Mat4.CameraBasis basis = Mat4.cameraBasis(cam.position(), cam.target(), cam.up());

        // Paint a subtle translucent backdrop disk for contrast against arbitrary 3D scenes.
        canvas.fillCircle(cx, cy, size * 0.44f, Brush.solid(Color.srgb(0.08f, 0.10f, 0.14f, 0.52f)));

        ProjectedFace[] faces = projectFaces(basis, cx, cy, radius);
        Stroke edgeStroke = Stroke.width(1.1f).cap(LineCap.ROUND).join(LineJoin.ROUND);

        for (int i = 0; i < faces.length; i++) {
            ProjectedFace face = faces[i];
            if (face.facing <= -0.02f) {
                continue;
            }
            boolean hovered = face.preset == hoveredPreset;
            float shade = 0.62f + 0.38f * Math.clamp(face.facing, 0f, 1f);
            Color fill = scaleRGB(face.tint, hovered ? Math.min(1.22f, shade + 0.22f) : shade);
            Path.Builder qb = Path.builder();
            qb.moveTo(face.sx[0], face.sy[0]);
            qb.lineTo(face.sx[1], face.sy[1]);
            qb.lineTo(face.sx[2], face.sy[2]);
            qb.lineTo(face.sx[3], face.sy[3]);
            qb.closePath();
            Path quad = qb.build();
            canvas.fillPath(quad, FillRule.NON_ZERO, Brush.solid(fill));
            canvas.strokePath(quad, edgeStroke, Brush.solid(hovered ? HOVER_BORDER_COLOR : EDGE_COLOR));

            if (face.facing > 0.25f) {
                paintFaceLabel(canvas, face);
            }
        }

        // Paint the corner axis triad representing world +X, +Y, and +Z directions.
        float triadCx = area.x() + size * 0.18f;
        float triadCy = area.y() + h - size * 0.18f;
        float triadLen = size * 0.14f;
        paintAxisLine(canvas, basis, triadCx, triadCy, triadLen, Vec3.UNIT_X, AXIS_X_COLOR);
        paintAxisLine(canvas, basis, triadCx, triadCy, triadLen, Vec3.UNIT_Y, AXIS_Y_COLOR);
        paintAxisLine(canvas, basis, triadCx, triadCy, triadLen, Vec3.UNIT_Z, AXIS_Z_COLOR);
    }

    /// Hit-tests the front-most visible cube face at local coordinates {@code (localX, localY)}.
    public @Nullable CameraPreset hitTestFace(float localX, float localY, float size) {
        if (size <= 0f) {
            return null;
        }
        float cx = size * 0.5f;
        float cy = size * 0.5f;
        float radius = size * 0.28f;
        Camera3D cam = controls.camera();
        Mat4.CameraBasis basis = Mat4.cameraBasis(cam.position(), cam.target(), cam.up());
        ProjectedFace[] faces = projectFaces(basis, cx, cy, radius);
        // Traverse front-to-back so occluded faces never capture clicks.
        for (int i = faces.length - 1; i >= 0; i--) {
            ProjectedFace face = faces[i];
            if (face.facing <= 0f) {
                continue;
            }
            if (pointInQuad(localX, localY, face.sx, face.sy)) {
                return face.preset;
            }
        }
        return null;
    }

    /// Projects all six cube faces into view-sorted screen polygons.
    private static ProjectedFace[] projectFaces(Mat4.CameraBasis basis, float cx, float cy, float radius) {
        ProjectedFace[] out = new ProjectedFace[FACES.length];
        for (int f = 0; f < FACES.length; f++) {
            FaceDef def = FACES[f];
            float[] sx = new float[4];
            float[] sy = new float[4];
            float sumZ = 0f;
            float sumX = 0f;
            float sumY = 0f;
            for (int c = 0; c < 4; c++) {
                Vec3 corner = def.corners[c];
                float vx = corner.dot(basis.right());
                float vy = corner.dot(basis.up());
                float vz = corner.dot(basis.back());
                sx[c] = cx + vx * radius;
                sy[c] = cy - vy * radius;
                sumX += sx[c];
                sumY += sy[c];
                sumZ += vz;
            }
            float facing = def.normal.dot(basis.back());
            out[f] = new ProjectedFace(def.preset, sx, sy, sumZ * 0.25f, facing,
                    def.tint, def.label, sumX * 0.25f, sumY * 0.25f);
        }
        Arrays.sort(out, Comparator.comparingDouble(ProjectedFace::depth));
        return out;
    }

    /// Draws one axis vector line and endpoint dot in the triad overlay.
    private static void paintAxisLine(
            Canvas canvas,
            Mat4.CameraBasis basis,
            float originX,
            float originY,
            float len,
            Vec3 axis,
            Color color
    ) {
        float ex = originX + axis.dot(basis.right()) * len;
        float ey = originY - axis.dot(basis.up()) * len;
        Path.Builder lb = Path.builder();
        lb.moveTo(originX, originY);
        lb.lineTo(ex, ey);
        Path line = lb.build();
        canvas.strokePath(line, Stroke.width(1.6f).cap(LineCap.ROUND), Brush.solid(color));
        canvas.fillCircle(ex, ey, 2.2f, Brush.solid(color));
    }

    /// Paints the face abbreviation centered on {@code face} when a font chain is available.
    private void paintFaceLabel(Canvas canvas, ProjectedFace face) {
        @Nullable TextLayoutResult layout = shapeFaceLabel(face.preset, face.label);
        if (layout == null) {
            return;
        }
        float lw = layout.extent().width();
        float lh = layout.extent().height();
        float x = face.cx - lw * 0.5f;
        float y = face.cy - lh * 0.5f;
        var brush = Brush.solid(LABEL_COLOR);
        for (var span : layout.positionedGlyphRuns()) {
            canvas.drawGlyphRun(span.glyphRun(), x, y, brush);
        }
    }

    /// Resolves and caches a shaped label layout using the active environment font chain.
    private @Nullable TextLayoutResult shapeFaceLabel(CameraPreset preset, String text) {
        if (!isMounted()) {
            return null;
        }
        var env = environment();
        @Nullable FontFallbackChain chain = null;
        if (env.containsLocal(Environment.FONTS)) {
            chain = env.get(Environment.FONTS);
        } else {
            @Nullable FontManager fm = env.get(Environment.FONT_MANAGER);
            if (fm != null) {
                chain = fm.resolveChain(List.of("system-ui"), 600f, FontSlant.NORMAL,
                        FontSynthesis.ALL, env.get(Environment.LOCALE));
            }
        }
        if (chain == null) {
            return null;
        }
        if (chain != cachedFontChain) {
            Arrays.fill(labelCache, null);
            cachedFontChain = chain;
        }
        int idx = preset.ordinal();
        if (idx >= labelCache.length) {
            return null;
        }
        @Nullable TextLayoutResult cached = labelCache[idx];
        if (cached != null) {
            return cached;
        }
        TextStyle style = TextStyle.builder(chain, 9.5f).build();
        TextLayoutConstraints limits = new TextLayoutConstraints(40f, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.CENTER, 1L, 1);
        TextLayoutResult result = runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        labelCache[idx] = result;
        return result;
    }

    /// Handles face hover highlights, click-to-view transitions, and drag-to-orbit navigation.
    private void handlePointer(RoutedEventContext<PointerEvent> cx) {
        var ev = cx.event();
        var dispatcher = runtime().inputDispatcher();
        @Nullable var hits = runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        Rect b = entry == null || entry.worldBounds().isEmpty()
                ? new Rect(0f, 0f, sizeDp, sizeDp)
                : entry.worldBounds();
        float size = Math.min(b.width(), b.height());
        float lx = ev.x() - b.x();
        float ly = ev.y() - b.y();

        switch (ev.action()) {
            case DOWN -> {
                if (ev.button() > 1) return;
                dragPointer = ev.pointerId();
                dragMoved = false;
                downX = ev.x();
                downY = ev.y();
                lastX = ev.x();
                lastY = ev.y();
                dispatcher.setPointerCapture(dragPointer, this, null,
                        ev.kind() == PointerKind.TOUCH ? PointerCaptureMode.INTERRUPTIBLE : PointerCaptureMode.EXCLUSIVE);
                cx.preventDefault();
                cx.stopPropagation();
            }
            case MOVE -> {
                if (ev.pointerId() == dragPointer) {
                    float dx = ev.x() - lastX;
                    float dy = ev.y() - lastY;
                    lastX = ev.x();
                    lastY = ev.y();
                    if (!dragMoved && Math.hypot(ev.x() - downX, ev.y() - downY) >= CLICK_THRESHOLD_DP) {
                        dragMoved = true;
                    }
                    if (dragMoved) {
                        controls.orbit(dx, dy, 0.01f);
                        notifyChanged();
                    }
                    cx.preventDefault();
                    cx.stopPropagation();
                } else {
                    updateHover(hitTestFace(lx, ly, size));
                }
            }
            case UP -> {
                if (ev.pointerId() != dragPointer) return;
                dispatcher.releasePointerCapture(dragPointer);
                boolean wasDrag = dragMoved;
                dragPointer = -1;
                dragMoved = false;
                if (!wasDrag) {
                    @Nullable CameraPreset hit = hitTestFace(lx, ly, size);
                    if (hit != null) {
                        boolean instant = !isMounted() || !animationsEnabled();
                        controls.animateToView(hit, instant);
                        notifyChanged();
                    }
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case CANCEL -> {
                if (ev.pointerId() != dragPointer) return;
                dispatcher.releasePointerCapture(dragPointer);
                dragPointer = -1;
                dragMoved = false;
            }
            case LEAVE -> updateHover(null);
            default -> {}
        }
    }

    /// Snaps to canonical views on digit keys {@code 1}–{@code 7} and arrow keys when focused.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        KeyEvent ev = cx.event();
        if (ev.action() != KeyAction.DOWN && ev.action() != KeyAction.REPEAT) {
            return;
        }
        @Nullable CameraPreset preset = switch (ev.physicalKey()) {
            case DIGIT_1 -> CameraPreset.FRONT;
            case DIGIT_2 -> CameraPreset.BACK;
            case DIGIT_3, RIGHT -> CameraPreset.RIGHT;
            case DIGIT_4, LEFT -> CameraPreset.LEFT;
            case DIGIT_5, UP -> CameraPreset.TOP;
            case DIGIT_6, DOWN -> CameraPreset.BOTTOM;
            case DIGIT_7 -> CameraPreset.ISOMETRIC;
            default -> null;
        };
        if (preset == null) {
            return;
        }
        boolean instant = !isMounted() || !animationsEnabled();
        controls.animateToView(preset, instant);
        notifyChanged();
        cx.preventDefault();
        cx.stopPropagation();
    }

    /// Updates hovered face state and marks paint dirty only on change.
    private void updateHover(@Nullable CameraPreset next) {
        if (hoveredPreset != next) {
            hoveredPreset = next;
            if (isMounted()) {
                markDirty(DirtyDomain.PAINT);
            }
        }
    }

    /// Repaints the cube and notifies {@link #onCameraChanged}.
    private void notifyChanged() {
        if (onCameraChanged != null) {
            onCameraChanged.run();
        }
        if (isMounted()) {
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Scales sRGB face color brightness while preserving full opacity.
    private static Color scaleRGB(Color color, float factor) {
        Color srgb = color.toSRGB();
        return Color.srgb(
                Math.clamp(srgb.c0() * factor, 0f, 1f),
                Math.clamp(srgb.c1() * factor, 0f, 1f),
                Math.clamp(srgb.c2() * factor, 0f, 1f),
                srgb.alpha());
    }

    /// Tests whether {@code (px, py)} lies inside the projected convex quad {@code (sx, sy)}.
    private static boolean pointInQuad(float px, float py, float[] sx, float[] sy) {
        boolean hasPos = false;
        boolean hasNeg = false;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            float cross = (sx[j] - sx[i]) * (py - sy[i]) - (sy[j] - sy[i]) * (px - sx[i]);
            if (cross > 0f) hasPos = true;
            if (cross < 0f) hasNeg = true;
            if (hasPos && hasNeg) {
                return false;
            }
        }
        return true;
    }
}
