package org.glavo.oruto.core.dnd;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.SubtreeSnapshotOptions;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.WidgetSnapshot;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.font.FontManager;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.spi.host.ColorScheme;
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

/// Captures snapshot previews and paints floating drag pills and transfer-effect badges.
@NotNullByDefault
final class DragPreviewOverlay {
    /// Frozen snapshot payload captured once at drag start.
    @NotNullByDefault
    record Snapshot(@Nullable SceneNode node, float width, @Nullable Point offset) {
        /// Empty snapshot when capture is skipped or fails.
        static final Snapshot EMPTY = new Snapshot(null, 0f, null);
    }

    /// Owning runtime.
    private final UIRuntime runtime;
    /// Cached label layout for {@link DragPreview.Kind#LABEL} previews.
    private @Nullable String cachedLabelText;
    /// Cached font chain used for {@link #cachedLabelLayout}.
    private @Nullable FontFallbackChain cachedLabelFonts;
    /// Cached shaped text layout for the active pill preview.
    private @Nullable TextLayoutResult cachedLabelLayout;

    /// Creates a preview renderer bound to {@code runtime}.
    DragPreviewOverlay(UIRuntime runtime) {
        this.runtime = runtime;
    }

    /// Attempts to freeze a live widget subtree for {@link DragPreview.Kind#SNAPSHOT}, falling back cleanly.
    Snapshot captureSnapshot(@Nullable DragPreview preview) {
        if (preview == null || preview.kind() != DragPreview.Kind.SNAPSHOT) {
            return Snapshot.EMPTY;
        }
        @Nullable Widget target = preview.previewWidget();
        if (target == null || !target.isMounted()) {
            return Snapshot.EMPTY;
        }
        try {
            WidgetSnapshot snapshot = runtime.captureSubtreeScene(target, SubtreeSnapshotOptions.visualOverflow());
            if (!snapshot.isEmpty()) {
                float dx = snapshot.sourceBounds().x() - snapshot.captureBounds().x();
                float dy = snapshot.sourceBounds().y() - snapshot.captureBounds().y();
                return new Snapshot(snapshot.scene().root(), snapshot.captureBounds().width(),
                        new Point(preview.hotspot().x() + dx, preview.hotspot().y() + dy));
            }
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Fall back cleanly to the compact pill label badge.
        }
        return Snapshot.EMPTY;
    }

    /// Discards cached label shaping state.
    void clearLabel() {
        cachedLabelText = null;
        cachedLabelFonts = null;
        cachedLabelLayout = null;
    }

    /// Renders the floating preview and effect badge above every widget, overlay, and modal barrier.
    void paint(Canvas canvas, @Nullable DragPreview preview, Snapshot snapshot,
               float x, float y, DragEffect effect) {
        if (preview == null) return;
        float ox = x - preview.hotspot().x();
        float oy = y - preview.hotspot().y();
        boolean dark = isDarkTheme();
        switch (preview.kind()) {
            case SNAPSHOT -> {
                if (snapshot.node() != null && snapshot.offset() != null) {
                    float sx = x - snapshot.offset().x();
                    float sy = y - snapshot.offset().y();
                    canvas.withTransform(Affine.translate(sx, sy), t ->
                            paintEffectBadge(t, snapshot.width(), 0f, effect));
                    return;
                }
                paintLabelPreview(canvas, preview, effect, ox, oy, dark);
            }
            case CUSTOM -> {
                var size = preview.size();
                var painter = Objects.requireNonNull(preview.painter());
                canvas.withOpacity(0.92f, c -> c.withTransform(Affine.translate(ox, oy), t -> {
                    painter.accept(t, new Rect(0, 0, size.width(), size.height()));
                    paintEffectBadge(t, size.width(), 0f, effect);
                }));
            }
            case LABEL, WIDGET -> paintLabelPreview(canvas, preview, effect, ox, oy, dark);
        }
    }

    /// Draws the elevated pill badge preview for label, widget, or snapshot-fallback drags.
    private void paintLabelPreview(Canvas canvas, DragPreview preview, DragEffect effect,
                                   float ox, float oy, boolean dark) {
        String text = preview.labelText() == null ? "Item" : preview.labelText();
        @Nullable TextLayoutResult layout = shapePreviewLabel(text);
        float padX = 12f, padY = 6f;
        float textW = layout == null ? Math.max(48f, Math.min(200f, text.length() * 7.5f)) : layout.extent().width();
        float textH = layout == null ? 16f : Math.max(16f, layout.extent().height());
        float w = textW + padX * 2f;
        float h = textH + padY * 2f;
        var pill = RoundedRect.of(0, 0, w, h, 8f);
        Color bg = dark ? Color.argb8(0xEB222733) : Color.argb8(0xEBFFFFFF);
        Color border = dark ? Color.argb8(0x55FFFFFF) : Color.argb8(0x28101828);
        Color fg = dark ? Color.argb8(0xFFF3F6FC) : Color.argb8(0xFF182030);
        var shadow = new Shadow(0f, 6f, 16f, 0f, Color.argb8(dark ? 0x66000000 : 0x260F172A), false);
        canvas.withOpacity(0.92f, c -> c.withTransform(Affine.translate(ox, oy), t -> {
            t.drawShadow(pill, shadow);
            t.fillRoundedRect(pill, Brush.solid(bg));
            t.strokeRoundedRect(pill, 1f, Brush.solid(border));
            if (layout != null) {
                var brush = Brush.solid(fg);
                for (var span : layout.positionedGlyphRuns()) {
                    t.drawGlyphRun(span.glyphRun(), padX, padY, brush);
                }
            }
            paintEffectBadge(t, w, 0f, effect);
        }));
    }

    /// Draws a pure-vector transfer effect indicator at the top-right corner of the preview.
    private static void paintEffectBadge(Canvas canvas, float rightX, float topY, DragEffect effect) {
        if (effect == DragEffect.MOVE) return;
        float r = 7f;
        float cx = rightX - 2f;
        float cy = topY + 2f;
        Color fill = switch (effect) {
            case COPY -> Color.argb8(0xFF16A34A);
            case LINK -> Color.argb8(0xFF2563EB);
            case NONE -> Color.argb8(0xFFDC2626);
            case MOVE -> Color.TRANSPARENT;
        };
        canvas.fillCircle(cx, cy, r, Brush.solid(fill));
        canvas.strokeCircle(cx, cy, r, 1f, Brush.solid(Color.WHITE));
        var p = Path.builder();
        switch (effect) {
            case COPY -> {
                p.moveTo(cx - 3f, cy);
                p.lineTo(cx + 3f, cy);
                p.moveTo(cx, cy - 3f);
                p.lineTo(cx, cy + 3f);
            }
            case NONE -> {
                p.moveTo(cx - 2.8f, cy - 2.8f);
                p.lineTo(cx + 2.8f, cy + 2.8f);
            }
            case LINK -> {
                p.moveTo(cx - 2.5f, cy + 2.5f);
                p.lineTo(cx + 2.5f, cy - 2.5f);
                p.moveTo(cx - 0.5f, cy - 2.5f);
                p.lineTo(cx + 2.5f, cy - 2.5f);
                p.lineTo(cx + 2.5f, cy + 0.5f);
            }
            case MOVE -> {}
        }
        canvas.strokePath(p.build(), Stroke.width(1.4f), Brush.solid(Color.WHITE));
    }

    /// Detects dark appearance from the root environment without requiring widget theme dependencies.
    private boolean isDarkTheme() {
        @Nullable Widget root = runtime.root();
        return root != null && root.environment().get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK;
    }

    /// Shapes the label text using the root environment's font chain when available.
    private @Nullable TextLayoutResult shapePreviewLabel(String text) {
        @Nullable Widget root = runtime.root();
        if (root == null) return null;
        var env = root.environment();
        @Nullable FontFallbackChain chain = null;
        if (env.containsLocal(TextWidget.FONTS)) {
            chain = env.get(TextWidget.FONTS);
        } else {
            @Nullable FontManager fm = env.get(Environment.FONT_MANAGER);
            if (fm != null) {
                chain = fm.resolveChain(List.of("system-ui"), 500f, FontSlant.NORMAL,
                        FontSynthesis.ALL, env.get(Environment.LOCALE));
            }
        }
        if (chain == null) return null;
        if (text.equals(cachedLabelText) && chain == cachedLabelFonts && cachedLabelLayout != null) {
            return cachedLabelLayout;
        }
        var style = TextStyle.builder(chain, 12.5f).build();
        var limits = new TextLayoutConstraints(280f, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 1L, 1);
        var result = runtime.textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        cachedLabelText = text;
        cachedLabelFonts = chain;
        cachedLabelLayout = result;
        return result;
    }
}
