package org.glavo.oruto.devtools.ui;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.DevToolsTelemetry;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.text.*;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Non-interactive inspection marks in the application's viewport.
@NotNullByDefault
public final class DevToolsOverlayPainter implements OverlayPainter {
    /// Per-thread reusable text shaper for inspector overlays and rows.
    private static final ThreadLocal<TextLayoutEngine> TEXT_ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);
    /// Source of the current inspection targets and telemetry.
    private final DevToolsSession session;

    /// Uses the session's app fonts without installing another resource provider.
    public DevToolsOverlayPainter(DevToolsSession session) {
        this.session = session;
    }

    /// Paints only inside the caller-supplied application area.
    @Override public void paintOverlay(Canvas canvas, Rect area) {
        if (area.isEmpty()) return;
        @Nullable Rect simulated = session.simulatedViewportRect();
        if (simulated != null && !simulated.isEmpty()) {
            paintSimulatedBezel(canvas, area, simulated);
        }
        if (session.isSoftKeyboardSimulated()) {
            Rect frame = (simulated != null && !simulated.isEmpty()) ? simulated : area;
            float kh = Math.min(session.softKeyboardHeight(), frame.height());
            if (kh > 0f && frame.width() > 0f) {
                float top = frame.maxY() - kh;
                var kbRect = new Rect(frame.x(), top, frame.width(), kh);
                canvas.fillRect(kbRect, Brush.solid(Color.srgb8(30, 41, 59, 175)));
                canvas.fillRect(new Rect(kbRect.x(), kbRect.y(), kbRect.width(), 1f),
                        Brush.solid(Color.srgb8(96, 165, 250, 220)));
                pill(canvas, kbRect, kbRect.x() + 10f, kbRect.y() + 10f,
                        "Simulated Soft Keyboard (" + Math.round(session.softKeyboardHeight()) + "dp)");
            }
        }
        if (session.isDirtyFlashEnabled()) {
            long now = session.nowNanos();
            for (var flash : session.telemetry().flashes()) {
                float fade = Math.clamp(1 - (now - flash.startNanos()) / (float) DevToolsTelemetry.FADE_NANOS, 0, 1);
                var r = area.intersect(flash.bounds());
                if (!r.isEmpty() && fade > 0) flash(canvas, r, fade, 32 / session.scaleFactor());
            }
        }
        boolean showOverdraw = session.isOverdrawEnabled();
        boolean showLayers = session.isLayerBoundsEnabled();
        @Nullable OverdrawAnalyzer.Result analysis = null;
        if (showOverdraw || showLayers) {
            @Nullable var scene = session.lastScene();
            if (scene != null) {
                analysis = OverdrawAnalyzer.analyze(scene, area, OverdrawAnalyzer.DEFAULT_CELL_SIZE, showOverdraw, showLayers);
                if (showOverdraw) paintOverdraw(canvas, area, analysis);
                if (showLayers) paintLayerBoundaries(canvas, area, analysis);
            }
        }
        @Nullable Widget target = session.isPickerActive() ? session.hovered() : null;
        if (target == null) target = session.selected();
        if (target != null && target.isMounted()) highlight(canvas, area, target);
        if (session.isHudVisible()) {
            var frames = session.telemetry().frames();
            if (!frames.isEmpty()) {
                var last = frames.getFirst();
                String stage = last.stageSummary();
                String present = last.presentMicros() < 0 ? "--"
                        : String.format(Locale.ROOT, "%.2f ms%s", last.presentMicros() / 1000d,
                        stage.isEmpty() ? "" : " (" + stage + ")");
                String regions = last.transferRegions() > 0 ? "  " + last.transferRegions() + " regions" : "";
                String overdrawInfo = analysis != null && showOverdraw
                        ? String.format(Locale.ROOT, "  Overdraw %.1fx (max %dx)",
                        analysis.averageOverdraw(), analysis.maxOverdraw())
                        : "";
                @Nullable String backend = session.telemetry().backendSummary();
                String backendInfo = (backend == null || backend.isBlank()) ? "" : backend + "  ";
                @Nullable RenderGraphStats rgStats = session.telemetry().renderGraphStats();
                String rgInfo = (rgStats == null || rgStats.totalPasses() <= 0) ? ""
                        : String.format(Locale.ROOT, "  RG %d/%dp %d->%dt",
                        rgStats.executedPasses(), rgStats.totalPasses(),
                        rgStats.transientTexturesRequested(), rgStats.physicalTexturesAllocated());
                String label = String.format(Locale.ROOT, "%s%d FPS  Commit %.2f ms  Present %s  %.0f%%  %d rects  %d tiles%s%s  Sync %s  %d nodes  %d tickers%s",
                        backendInfo,
                        session.telemetry().fps(), last.commitMicros() / 1000d, present,
                        last.damageRatio() * 100, last.damageRects(), last.tiles(), regions, overdrawInfo, last.syncLabel(),
                        last.nodes(), last.tickers(), rgInfo);
                pill(canvas, area, 10, area.maxY() - 34, label);
            }
        }
    }

    /// Draws the letterbox matte, crisp bezel border, and metadata caption around a simulated viewport.
    private void paintSimulatedBezel(Canvas canvas, Rect area, Rect frame) {
        var matte = Brush.solid(Color.srgb8(16, 18, 22, 165));
        float topH = Math.max(0f, frame.y() - area.y());
        if (topH > 0f) canvas.fillRect(new Rect(area.x(), area.y(), area.width(), topH), matte);
        float bottomY = frame.maxY();
        float bottomH = Math.max(0f, area.maxY() - bottomY);
        if (bottomH > 0f) canvas.fillRect(new Rect(area.x(), bottomY, area.width(), bottomH), matte);
        float leftW = Math.max(0f, frame.x() - area.x());
        if (leftW > 0f && frame.height() > 0f) canvas.fillRect(new Rect(area.x(), frame.y(), leftW, frame.height()), matte);
        float rightX = frame.maxX();
        float rightW = Math.max(0f, area.maxX() - rightX);
        if (rightW > 0f && frame.height() > 0f) canvas.fillRect(new Rect(rightX, frame.y(), rightW, frame.height()), matte);
        canvas.strokeRoundedRect(
                RoundedRect.of(frame.x(), frame.y(), frame.width(), frame.height(), 0f),
                1f, Brush.solid(Color.srgb8(148, 163, 184, 210)));

        var target = session.effectiveSimulatedViewport();
        var sb = new StringBuilder();
        if (target != null) {
            sb.append(Math.round(target.width())).append('×').append(Math.round(target.height()));
        } else {
            sb.append(Math.round(frame.width())).append('×').append(Math.round(frame.height()));
        }
        sb.append(" · ").append(session.rotationOverride().degrees()).append('°');
        var medium = session.displayMediumOverride();
        if (medium != null) sb.append(" · ").append(medium);
        var layoutHint = session.pixelLayoutHint();
        if (layoutHint != null) sb.append(" · ").append(layoutHint);
        var preset = session.activePreset();
        if (preset != null && preset.controllerKind() != null) {
            sb.append(" · ").append(preset.controllerKind());
        }
        if (session.isSimulatedViewportClipped()) {
            sb.append(" (fit ").append(Math.round(frame.width())).append('×').append(Math.round(frame.height())).append(')');
        }
        float pillY = frame.y() >= 28f ? frame.y() - 28f : frame.y() + 4f;
        pill(canvas, area, frame.x(), pillY, sb.toString());
    }

    /// Renders coarse false-color overdraw cells (`2x` blue, `3x` green, `4x` amber, `5x+` red).
    private static void paintOverdraw(Canvas canvas, Rect area, OverdrawAnalyzer.Result result) {
        int size = result.cellSize();
        var blue = Brush.solid(Color.srgb8(40, 120, 255, 64));
        var green = Brush.solid(Color.srgb8(34, 197, 94, 72));
        var amber = Brush.solid(Color.srgb8(245, 158, 11, 88));
        var red = Brush.solid(Color.srgb8(239, 68, 68, 104));
        for (int r = 0; r < result.rows(); r++) {
            float y = area.y() + r * size;
            float h = Math.min(size, area.maxY() - y);
            for (int c = 0; c < result.cols(); c++) {
                int count = result.countAt(c, r);
                if (count < 2) continue;
                float x = area.x() + c * size;
                float w = Math.min(size, area.maxX() - x);
                var brush = count == 2 ? blue : count == 3 ? green : count == 4 ? amber : red;
                canvas.fillRect(new Rect(x, y, w, h), brush);
            }
        }
    }

    /// Outlines layers (teal for `STATIC_SUBTREE`, violet otherwise), scroll viewports (cyan), and clips (amber).
    private static void paintLayerBoundaries(Canvas canvas, Rect area, OverdrawAnalyzer.Result result) {
        var teal = Brush.solid(Color.srgb8(20, 184, 166, 220));
        var violet = Brush.solid(Color.srgb8(139, 92, 246, 200));
        var cyan = Brush.solid(Color.srgb8(6, 182, 212, 180));
        var amber = Brush.solid(Color.srgb8(245, 158, 11, 160));
        for (var entry : result.boundaries()) {
            var r = entry.bounds().intersect(area);
            if (r.isEmpty()) continue;
            var brush = switch (entry.kind()) {
                case STATIC_SUBTREE_LAYER -> teal;
                case LAYER -> violet;
                case SCROLL -> cyan;
                case CLIP -> amber;
            };
            float stroke = entry.kind() == OverdrawAnalyzer.BoundaryKind.STATIC_SUBTREE_LAYER ? 2f : 1f;
            canvas.strokeRoundedRect(RoundedRect.of(r, org.glavo.oruto.base.geometry.CornerRadii.ZERO), stroke, brush);
        }
    }

    /// The grid origin stays pinned to physical pixel zero.
    private static void flash(Canvas canvas, Rect r, float fade, float step) {
        canvas.fillRect(r, Brush.solid(Color.srgb8(255, 169, 30, Math.round(74 * fade))));
        var ink = Brush.solid(Color.srgb8(0, 169, 220, Math.round(112 * fade)));
        for (float x = (float) Math.ceil(r.x() / step) * step; x < r.maxX(); x += step)
            canvas.fillRect(new Rect(x, r.y(), Math.min(1, r.maxX() - x), r.height()), ink);
        for (float y = (float) Math.ceil(r.y() / step) * step; y < r.maxY(); y += step)
            canvas.fillRect(new Rect(r.x(), y, r.width(), Math.min(1, r.maxY() - y)), ink);
    }

    /// Resolves geometry across nested viewport coordinate spaces.
    private static Rect worldBounds(Widget widget, Rect r) {
        double x = r.x(), y = r.y();
        for (@Nullable Widget p = widget.parent(); p != null; p = p.parent()) {
            if (!p.isViewportClipBoundary() || p.layoutGeometry() == null) continue;
            var box = p.layoutGeometry().snappedLogicalBounds();
            x += box.x();
            y += box.y();
            if (p instanceof ScrollableViewport scroll) {
                x -= scroll.scrollTranslationX();
                y -= scroll.scrollTranslationY();
            }
        }
        return new Rect((float) x, (float) y, r.width(), r.height());
    }

    /// Resolves clipped bounds across nested viewport coordinate spaces.
    private static Rect clipBounds(Widget widget, Rect area) {
        Rect clip = area;
        for (@Nullable Widget p = widget.parent(); p != null; p = p.parent()) {
            if (p.layoutGeometry() == null) continue;
            if (!p.isViewportClipBoundary() && !(p instanceof org.glavo.oruto.core.widgets.BoxWidget box && box.clipContent())) continue;
            var pb = worldBounds(p, p.layoutGeometry().snappedLogicalBounds());
            clip = clip.intersect(pb);
        }
        return clip;
    }

    /// Marks physical insets, touch expansion and line baselines clipped to ancestor viewports.
    private void highlight(Canvas canvas, Rect area, Widget widget) {
        @Nullable var geometry = widget.layoutGeometry();
        if (geometry == null) return;
        var box = worldBounds(widget, geometry.snappedLogicalBounds());
        var visible = clipBounds(widget, area);
        if (!box.intersects(visible) || box.isEmpty() || visible.isEmpty()) return;
        boolean vertical = widget.environment().get(Environment.WRITING_MODE).isVertical();
        canvas.withClip(visible, clip -> {
            float dx = Math.min(box.width() / 2, widget.presented(vertical ? StyleKey.PADDING_BLOCK : StyleKey.PADDING_INLINE));
            float dy = Math.min(box.height() / 2, widget.presented(vertical ? StyleKey.PADDING_INLINE : StyleKey.PADDING_BLOCK));
            var green = Brush.solid(Color.srgb8(35, 211, 142, 85));
            if (dy > 0) {
                clip.fillRect(new Rect(box.x(), box.y(), box.width(), dy), green);
                clip.fillRect(new Rect(box.x(), box.maxY() - dy, box.width(), dy), green);
            }
            if (dx > 0 && box.height() > dy * 2) {
                clip.fillRect(new Rect(box.x(), box.y() + dy, dx, box.height() - dy * 2), green);
                clip.fillRect(new Rect(box.maxX() - dx, box.y() + dy, dx, box.height() - dy * 2), green);
            }
            if (widget.touchSlopEnabled() && (box.width() < 44 || box.height() < 44)) {
                Rect slop = box.outset(Math.max(0, 22 - box.width() / 2), Math.max(0, 22 - box.height() / 2));
                clip.strokeRoundedRect(RoundedRect.of(slop.x(), slop.y(), slop.width(), slop.height(), 4),
                        1, Brush.solid(Color.srgb8(250, 20, 185, 185)));
            }
            clip.strokeRoundedRect(RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 0),
                    2, Brush.solid(Color.srgb8(25, 128, 255, 255)));
            @Nullable var lines = widget instanceof TextWidget text ? text.lastLayoutResult() : null;
            if (lines != null && !lines.lines().isEmpty()) {
                baseline(clip, box, vertical, lines.firstBaseline());
                if (lines.lastBaseline() != lines.firstBaseline()) baseline(clip, box, vertical, lines.lastBaseline());
            } else {
                baseline(clip, box, vertical, vertical ? geometry.metrics().centralBaseline() : geometry.metrics().alphabeticBaseline());
            }
        });
        var anchor = box.intersect(visible);
        pill(canvas, area, anchor.x(), anchor.y() < 27 ? anchor.maxY() + 3 : anchor.y() - 27,
                String.format(Locale.ROOT, "%s#%d   %.1f, %.1f   %.1f x %.1f%s", widget.getClass().getSimpleName(),
                        widget.nodeId(), box.x(), box.y(), box.width(), box.height(),
                        geometry.relayoutBoundary() ? "  [Layout]" : ""));
    }

    /// Draws one baseline on the text's block axis.
    private static void baseline(Canvas canvas, Rect box, boolean vertical, float offset) {
        if (Float.isFinite(offset)) canvas.fillRect(vertical
                ? new Rect(box.x() + offset, box.y(), 1, box.height())
                : new Rect(box.x(), box.y() + offset, box.width(), 1), Brush.solid(Color.srgb8(255, 110, 25, 255)));
    }

    /// Keeps the caption within the inspector's clip.
    private void pill(Canvas canvas, Rect area, float x, float y, String label) {
        @Nullable var layout = shape(session.appRoot().environment(), label);
        if (layout == null) return;
        float width = Math.min(area.width(), layout.extent().width() + 18);
        x = Math.max(area.x(), Math.min(x, area.maxX() - width));
        y = Math.max(area.y(), Math.min(y, area.maxY() - 24));
        canvas.fillRoundedRect(RoundedRect.of(x, y, width, 24, 9), Brush.solid(Color.srgb8(17, 26, 44, 236)));
        var textClip = new Rect(x + 9, y, Math.max(0, width - 18), 24);
        canvas.withClip(textClip, clip -> clip.drawGlyphRuns(layout.glyphRuns(), textClip.x(), textClip.y() + 4, Brush.solid(Color.WHITE)));
    }

    /// Headless apps without a font chain still receive geometric inspection marks.
    static @Nullable TextLayoutResult shape(Environment env, String label) {
        if (!env.containsLocal(TextWidget.FONTS)) return null;
        var style = TextStyle.builder(env.get(TextWidget.FONTS), 12).build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.LTR, TextAlign.START, 0, 64);
        return TEXT_ENGINE.get().layout(TextParagraph.of(label, style), limits);
    }
}
