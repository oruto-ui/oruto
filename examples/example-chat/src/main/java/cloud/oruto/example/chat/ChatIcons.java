package cloud.oruto.example.chat;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.ColorStop;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.GradientInterpolation;
import cloud.oruto.scene.GradientSpread;
import cloud.oruto.scene.LineCap;
import cloud.oruto.scene.LineJoin;
import cloud.oruto.scene.LinearGradient;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.Stroke;
import java.util.List;
import cloud.oruto.text.TextAlign;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.TextLayoutConstraints;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.text.TextParagraph;
import cloud.oruto.text.TextStyle;
import cloud.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Crisp geometric vector icons and circular gradient avatar widget used throughout Oruto Chat.
@NotNullByDefault
final class ChatIcons {
    /// Utility container only.
    private ChatIcons() {}

    /// Minimal 16x16 icon set rendered strictly through Oruto vector paths.
    enum Icon {
        /// Chat bubble glyph for all messages.
        MESSAGES,
        /// Overlapping users glyph for groups filter.
        GROUPS,
        /// Single user glyph for direct messages filter.
        CONTACTS,
        /// Crop-frame scissors glyph for screenshot capture.
        SCREENSHOT,
        /// Smiley face glyph for emoji/sticker picker.
        EMOJI,
        /// Mountain/sun frame glyph for image picker.
        IMAGE,
        /// Paper-plane send glyph.
        SEND,
        /// Pushpin glyph for pinning conversations or windows.
        PIN,
        /// Speaker/bell glyph for mute state.
        BELL,
        /// Muted bell glyph.
        BELL_OFF,
        /// Right-drawer toggle glyph.
        PANEL,
        /// Megaphone/speaker announcement glyph.
        ANNOUNCEMENT,
        /// Sun theme icon.
        SUN,
        /// Moon theme icon.
        MOON,
        /// Search magnifier icon.
        SEARCH,
        /// Rectangle annotation tool icon.
        RECT,
        /// Ellipse annotation tool icon.
        ELLIPSE,
        /// Arrow annotation tool icon.
        ARROW,
        /// Freehand brush annotation tool icon.
        BRUSH,
        /// Mosaic pixelate annotation tool icon.
        MOSAIC,
        /// Undo action icon.
        UNDO,
        /// Download/save icon.
        SAVE,
        /// Copy/duplicate icon.
        COPY,
        /// Confirm checkmark icon.
        CHECK,
        /// Dismiss X icon.
        CLOSE,
        /// Reply arrow icon.
        REPLY,
        /// Language globe icon.
        GLOBE,
        /// Small downward disclosure chevron icon.
        CHEVRON_DOWN,
        /// Brand emblem icon.
        BRAND
    }

    /// Paints an icon centered inside `bounds` with crisp round-capped strokes.
    static void paint(Canvas canvas, Icon icon, Rect bounds, Color color, float strokeWidth) {
        float size = Math.min(bounds.width(), bounds.height());
        float s = size / 16f;
        float ox = bounds.centerX() - size * 0.5f;
        float oy = bounds.centerY() - size * 0.5f;
        var stroke = Stroke.width(Math.max(1f, strokeWidth)).cap(LineCap.ROUND).join(LineJoin.ROUND);
        var brush = Brush.solid(color);
        var p = Path.builder();
        boolean fill = false;

        switch (icon) {
            case BRAND -> {
                canvas.fillRoundedRect(RoundedRect.of(ox, oy, size, size, size * 0.28f),
                        linear(ox, oy, ox + size, oy + size,
                                Color.argb8(0xff2a7fff), Color.argb8(0xff6b5cff)));
                p.moveTo(ox + 3.8f * s, oy + 4.4f * s);
                p.lineTo(ox + 12.2f * s, oy + 4.4f * s);
                p.lineTo(ox + 12.2f * s, oy + 9.6f * s);
                p.lineTo(ox + 7.2f * s, oy + 9.6f * s);
                p.lineTo(ox + 4.8f * s, oy + 12f * s);
                p.lineTo(ox + 4.8f * s, oy + 9.6f * s);
                p.lineTo(ox + 3.8f * s, oy + 9.6f * s);
                p.closePath();
                canvas.fillPath(p.build(), FillRule.NON_ZERO, Brush.solid(Color.WHITE));
                return;
            }
            case MESSAGES -> {
                p.moveTo(ox + 2.5f * s, oy + 3.5f * s);
                p.lineTo(ox + 13.5f * s, oy + 3.5f * s);
                p.lineTo(ox + 13.5f * s, oy + 10.5f * s);
                p.lineTo(ox + 7f * s, oy + 10.5f * s);
                p.lineTo(ox + 4f * s, oy + 13.2f * s);
                p.lineTo(ox + 4f * s, oy + 10.5f * s);
                p.lineTo(ox + 2.5f * s, oy + 10.5f * s);
                p.closePath();
            }
            case GROUPS -> {
                canvas.strokeCircle(ox + 6f * s, oy + 5.5f * s, 2.2f * s, strokeWidth, brush);
                canvas.strokeCircle(ox + 11f * s, oy + 6.2f * s, 1.8f * s, strokeWidth, brush);
                p.moveTo(ox + 2f * s, oy + 13f * s);
                p.quadTo(ox + 6f * s, oy + 8.6f * s, ox + 10f * s, oy + 13f * s);
                p.moveTo(ox + 9.6f * s, oy + 9.8f * s);
                p.quadTo(ox + 12.2f * s, oy + 9.6f * s, ox + 14f * s, oy + 13f * s);
            }
            case CONTACTS -> {
                canvas.strokeCircle(ox + 8f * s, oy + 5.4f * s, 2.6f * s, strokeWidth, brush);
                p.moveTo(ox + 3f * s, oy + 13f * s);
                p.quadTo(ox + 8f * s, oy + 8.2f * s, ox + 13f * s, oy + 13f * s);
            }
            case SCREENSHOT -> {
                p.moveTo(ox + 4f * s, oy + 2f * s);
                p.lineTo(ox + 4f * s, oy + 12f * s);
                p.lineTo(ox + 14f * s, oy + 12f * s);
                p.moveTo(ox + 2f * s, oy + 4f * s);
                p.lineTo(ox + 12f * s, oy + 4f * s);
                p.lineTo(ox + 12f * s, oy + 14f * s);
            }
            case EMOJI -> {
                canvas.strokeCircle(ox + 8f * s, oy + 8f * s, 5.8f * s, strokeWidth, brush);
                canvas.fillCircle(ox + 6f * s, oy + 6.7f * s, 0.9f * s, brush);
                canvas.fillCircle(ox + 10f * s, oy + 6.7f * s, 0.9f * s, brush);
                p.moveTo(ox + 5.3f * s, oy + 9.6f * s);
                p.quadTo(ox + 8f * s, oy + 12.2f * s, ox + 10.7f * s, oy + 9.6f * s);
            }
            case IMAGE -> {
                canvas.strokeRoundedRect(RoundedRect.of(ox + 2f * s, oy + 3f * s, 12f * s, 10f * s, 2f * s), strokeWidth, brush);
                canvas.fillCircle(ox + 5.6f * s, oy + 6.4f * s, 1.1f * s, brush);
                p.moveTo(ox + 2.8f * s, oy + 11.8f * s);
                p.lineTo(ox + 6.4f * s, oy + 8.2f * s);
                p.lineTo(ox + 9.2f * s, oy + 10.8f * s);
                p.lineTo(ox + 11.4f * s, oy + 8.8f * s);
                p.lineTo(ox + 13.4f * s, oy + 11.8f * s);
            }
            case SEND -> {
                p.moveTo(ox + 2f * s, oy + 8f * s);
                p.lineTo(ox + 13.6f * s, oy + 2.6f * s);
                p.lineTo(ox + 9.8f * s, oy + 13.6f * s);
                p.lineTo(ox + 7.4f * s, oy + 9.2f * s);
                p.closePath();
                fill = true;
            }
            case PIN -> {
                p.moveTo(ox + 5.2f * s, oy + 2.6f * s);
                p.lineTo(ox + 10.8f * s, oy + 2.6f * s);
                p.lineTo(ox + 10f * s, oy + 7.2f * s);
                p.lineTo(ox + 12f * s, oy + 9f * s);
                p.lineTo(ox + 4f * s, oy + 9f * s);
                p.lineTo(ox + 6f * s, oy + 7.2f * s);
                p.closePath();
                p.moveTo(ox + 8f * s, oy + 9f * s);
                p.lineTo(ox + 8f * s, oy + 13.8f * s);
            }
            case BELL -> {
                p.moveTo(ox + 4f * s, oy + 10.5f * s);
                p.lineTo(ox + 12f * s, oy + 10.5f * s);
                p.lineTo(ox + 11f * s, oy + 6.4f * s);
                p.quadTo(ox + 8f * s, oy + 1.8f * s, ox + 5f * s, oy + 6.4f * s);
                p.closePath();
                p.moveTo(ox + 6.7f * s, oy + 12.2f * s);
                p.quadTo(ox + 8f * s, oy + 13.6f * s, ox + 9.3f * s, oy + 12.2f * s);
            }
            case BELL_OFF -> {
                p.moveTo(ox + 4f * s, oy + 10.5f * s);
                p.lineTo(ox + 12f * s, oy + 10.5f * s);
                p.lineTo(ox + 11f * s, oy + 6.4f * s);
                p.quadTo(ox + 8f * s, oy + 1.8f * s, ox + 5f * s, oy + 6.4f * s);
                p.closePath();
                p.moveTo(ox + 2.6f * s, oy + 2.8f * s);
                p.lineTo(ox + 13.4f * s, oy + 13.2f * s);
            }
            case PANEL -> {
                canvas.strokeRoundedRect(RoundedRect.of(ox + 2f * s, oy + 2.8f * s, 12f * s, 10.4f * s, 1.8f * s), strokeWidth, brush);
                p.moveTo(ox + 10f * s, oy + 3f * s);
                p.lineTo(ox + 10f * s, oy + 13f * s);
            }
            case ANNOUNCEMENT -> {
                p.moveTo(ox + 3f * s, oy + 6.6f * s);
                p.lineTo(ox + 6.2f * s, oy + 6.6f * s);
                p.lineTo(ox + 12.4f * s, oy + 3.2f * s);
                p.lineTo(ox + 12.4f * s, oy + 11.4f * s);
                p.lineTo(ox + 6.2f * s, oy + 8.8f * s);
                p.lineTo(ox + 3f * s, oy + 8.8f * s);
                p.closePath();
                p.moveTo(ox + 5f * s, oy + 8.8f * s);
                p.lineTo(ox + 5.8f * s, oy + 13f * s);
            }
            case SUN -> {
                canvas.strokeCircle(ox + 8f * s, oy + 8f * s, 2.8f * s, strokeWidth, brush);
                for (int i = 0; i < 8; i++) {
                    double ang = i * Math.PI * 0.25;
                    p.moveTo(ox + (8f + (float) Math.cos(ang) * 4.5f) * s, oy + (8f + (float) Math.sin(ang) * 4.5f) * s);
                    p.lineTo(ox + (8f + (float) Math.cos(ang) * 6.2f) * s, oy + (8f + (float) Math.sin(ang) * 6.2f) * s);
                }
            }
            case MOON -> {
                p.moveTo(ox + 10.2f * s, oy + 2.6f * s);
                p.quadTo(ox + 2.8f * s, oy + 4.4f * s, ox + 4.6f * s, oy + 11.2f * s);
                p.quadTo(ox + 9.2f * s, oy + 14.8f * s, ox + 13.4f * s, oy + 10.2f * s);
                p.quadTo(ox + 7.2f * s, oy + 10.4f * s, ox + 10.2f * s, oy + 2.6f * s);
            }
            case SEARCH -> {
                canvas.strokeCircle(ox + 7f * s, oy + 7f * s, 4.1f * s, strokeWidth, brush);
                p.moveTo(ox + 10f * s, oy + 10f * s);
                p.lineTo(ox + 13.4f * s, oy + 13.4f * s);
            }
            case RECT -> {
                canvas.strokeRoundedRect(RoundedRect.of(ox + 2.5f * s, oy + 3.2f * s, 11f * s, 9.6f * s, 1.2f * s), strokeWidth, brush);
                return;
            }
            case ELLIPSE -> {
                canvas.strokeCircle(ox + 8f * s, oy + 8f * s, 5.2f * s, strokeWidth, brush);
                return;
            }
            case ARROW -> {
                p.moveTo(ox + 3f * s, oy + 13f * s);
                p.lineTo(ox + 13f * s, oy + 3f * s);
                p.moveTo(ox + 8.2f * s, oy + 3f * s);
                p.lineTo(ox + 13f * s, oy + 3f * s);
                p.lineTo(ox + 13f * s, oy + 7.8f * s);
            }
            case BRUSH -> {
                p.moveTo(ox + 2.8f * s, oy + 12.6f * s);
                p.quadTo(ox + 6.2f * s, oy + 4.5f * s, ox + 8.8f * s, oy + 8.6f * s);
                p.quadTo(ox + 11.2f * s, oy + 12f * s, ox + 13.4f * s, oy + 4.2f * s);
            }
            case MOSAIC -> {
                for (int gy = 0; gy < 3; gy++) {
                    for (int gx = 0; gx < 3; gx++) {
                        float x = ox + (2.6f + gx * 3.8f) * s;
                        float y = oy + (2.6f + gy * 3.8f) * s;
                        float a = ((gx + gy) & 1) == 0 ? 1f : 0.42f;
                        canvas.fillRect(new Rect(x, y, 3.1f * s, 3.1f * s),
                                Brush.solid(Color.srgb(color.c0(), color.c1(), color.c2(), color.alpha() * a)));
                    }
                }
                return;
            }
            case UNDO -> {
                p.moveTo(ox + 5.6f * s, oy + 4.2f * s);
                p.lineTo(ox + 2.6f * s, oy + 7.2f * s);
                p.lineTo(ox + 5.6f * s, oy + 10.2f * s);
                p.moveTo(ox + 3f * s, oy + 7.2f * s);
                p.lineTo(ox + 10.2f * s, oy + 7.2f * s);
                p.quadTo(ox + 13.4f * s, oy + 7.2f * s, ox + 13.4f * s, oy + 10.6f * s);
                p.quadTo(ox + 13.4f * s, oy + 13f * s, ox + 10.6f * s, oy + 13f * s);
            }
            case SAVE -> {
                p.moveTo(ox + 8f * s, oy + 2.5f * s);
                p.lineTo(ox + 8f * s, oy + 10f * s);
                p.moveTo(ox + 5f * s, oy + 7.2f * s);
                p.lineTo(ox + 8f * s, oy + 10.2f * s);
                p.lineTo(ox + 11f * s, oy + 7.2f * s);
                p.moveTo(ox + 2.8f * s, oy + 12.8f * s);
                p.lineTo(ox + 13.2f * s, oy + 12.8f * s);
            }
            case COPY -> {
                canvas.strokeRoundedRect(RoundedRect.of(ox + 5.6f * s, oy + 5f * s, 7.6f * s, 8.4f * s, 1.4f * s), strokeWidth, brush);
                p.moveTo(ox + 10f * s, oy + 5f * s);
                p.lineTo(ox + 10f * s, oy + 3f * s);
                p.lineTo(ox + 3f * s, oy + 3f * s);
                p.lineTo(ox + 3f * s, oy + 11f * s);
                p.lineTo(ox + 5.6f * s, oy + 11f * s);
            }
            case CHECK -> {
                p.moveTo(ox + 2.8f * s, oy + 8.4f * s);
                p.lineTo(ox + 6.4f * s, oy + 12f * s);
                p.lineTo(ox + 13.4f * s, oy + 4.4f * s);
            }
            case CLOSE -> {
                p.moveTo(ox + 3.6f * s, oy + 3.6f * s);
                p.lineTo(ox + 12.4f * s, oy + 12.4f * s);
                p.moveTo(ox + 12.4f * s, oy + 3.6f * s);
                p.lineTo(ox + 3.6f * s, oy + 12.4f * s);
            }
            case REPLY -> {
                p.moveTo(ox + 6.4f * s, oy + 4f * s);
                p.lineTo(ox + 2.6f * s, oy + 7.6f * s);
                p.lineTo(ox + 6.4f * s, oy + 11.2f * s);
                p.moveTo(ox + 3f * s, oy + 7.6f * s);
                p.lineTo(ox + 10.6f * s, oy + 7.6f * s);
                p.quadTo(ox + 13.4f * s, oy + 7.6f * s, ox + 13.4f * s, oy + 12.4f * s);
            }
            case GLOBE -> {
                canvas.strokeCircle(ox + 8f * s, oy + 8f * s, 5.8f * s, strokeWidth, brush);
                p.moveTo(ox + 2.2f * s, oy + 8f * s);
                p.lineTo(ox + 13.8f * s, oy + 8f * s);
                p.moveTo(ox + 8f * s, oy + 2.2f * s);
                p.quadTo(ox + 4.4f * s, oy + 8f * s, ox + 8f * s, oy + 13.8f * s);
                p.moveTo(ox + 8f * s, oy + 2.2f * s);
                p.quadTo(ox + 11.6f * s, oy + 8f * s, ox + 8f * s, oy + 13.8f * s);
            }
            case CHEVRON_DOWN -> {
                p.moveTo(ox + 4.2f * s, oy + 6.4f * s);
                p.lineTo(ox + 8f * s, oy + 10.2f * s);
                p.lineTo(ox + 11.8f * s, oy + 6.4f * s);
            }
        }

        var path = p.build();
        if (fill) canvas.fillPath(path, FillRule.NON_ZERO, brush);
        else canvas.strokePath(path, stroke, brush);
    }

    /// Creates a two-stop sRGB linear gradient brush.
    private static LinearGradient linear(float x0, float y0, float x1, float y1, Color start, Color end) {
        return new LinearGradient(new Point(x0, y0), new Point(x1, y1),
                List.of(new ColorStop(0f, start), new ColorStop(1f, end)),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
    }

    /// Circular gradient avatar displaying centered initials and an optional presence indicator dot.
    @NotNullByDefault
    static final class AvatarWidget extends Widget implements OverlayPainter {
        /// Logical diameter of the circular avatar.
        private final float size;
        /// Short monogram text (1-2 characters).
        private final String initials;
        /// Top-left gradient color.
        private final Color start;
        /// Bottom-right gradient color.
        private final Color end;
        /// Optional presence status indicator dot.
        private final @Nullable ChatModels.PresenceStatus status;
        /// Ring color separating the presence dot from the surrounding surface.
        private final Color ringColor;

        /// Creates a circular avatar with optional presence badge.
        AvatarWidget(float size, String initials, Color start, Color end,
                     @Nullable ChatModels.PresenceStatus status, Color ringColor) {
            this.size = size;
            this.initials = initials;
            this.start = start;
            this.end = end;
            this.status = status;
            this.ringColor = ringColor;
            focusable(false);
        }

        /// Reserves a fixed square matching the requested avatar diameter.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Draws the gradient circle, centered initials, and optional presence dot.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            paintAvatar(canvas, area, environment(), initials, start, end, status, ringColor);
        }
    }

    /// Paints a circular gradient avatar with centered initials and optional presence badge.
    static void paintAvatar(Canvas canvas, Rect area, Environment env, String initials,
                            Color start, Color end, @Nullable ChatModels.PresenceStatus status, Color ringColor) {
        float d = Math.min(area.width(), area.height());
        float cx = area.centerX();
        float cy = area.centerY();
        float r = Math.max(1f, d * 0.5f - 1f);
        canvas.fillCircle(cx, cy, r, linear(cx - r, cy - r, cx + r, cy + r, start, end));

        var chain = env.get(TextWidget.FONTS);
        var style = TextStyle.builder(chain, Math.max(8f, d * 0.34f)).build().withWeight(600f);
        var layout = new TextLayoutEngine().layout(
                TextParagraph.of(initials, style),
                new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                        env.get(Environment.TEXT_DIRECTION),
                        TextAlign.START, 0, 1));
        float tx = cx - layout.extent().width() * 0.5f;
        float ty = cy - layout.extent().height() * 0.5f;
        canvas.drawGlyphRuns(layout.glyphRuns(), tx, ty, Brush.solid(Color.WHITE));

        if (status != null) {
            float dotR = Math.clamp(d * 0.125f, 2.5f, 4.2f);
            float ringPad = d <= 26f ? 1.2f : 1.6f;
            float maxOffset = Math.max(0f, d * 0.5f - (dotR + ringPad) - 0.5f);
            float offset = Math.min(r * 0.68f, maxOffset);
            boolean rtl = env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float dx = rtl ? cx - offset : cx + offset;
            float dy = cy + offset;
            var dotColor = switch (status) {
                case ONLINE -> Color.argb8(0xff28c76f);
                case BUSY -> Color.argb8(0xffea5455);
                case AWAY -> Color.argb8(0xffff9f43);
                case OFFLINE -> Color.argb8(0xff8e98a8);
            };
            canvas.fillCircle(dx, dy, dotR + ringPad, Brush.solid(ringColor));
            canvas.fillCircle(dx, dy, dotR, Brush.solid(dotColor));
        }
    }
}
