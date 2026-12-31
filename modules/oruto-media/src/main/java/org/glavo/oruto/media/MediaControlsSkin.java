package org.glavo.oruto.media;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.glavo.oruto.media.MediaControlsWidget.*;
import static org.glavo.oruto.media.MediaControlsBehavior.seconds;

/// Compact transport strip with a flexible timeline and font-independent icons.
@NotNullByDefault
public final class MediaControlsSkin implements ControlSkin<MediaControlsWidget> {
    /// Default horizontal toolbar.
    public MediaControlsSkin() {}

    /// Prefers enough width for a full time code.
    @Override public LayoutMetrics measure(MediaControlsWidget c, LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(640, 48));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// The timeline can shrink before the command targets.
    @Override public float intrinsic(MediaControlsWidget c, IntrinsicKind kind, float crossExtent) {
        return switch (kind) {
            case MIN_INLINE -> 280;
            case MAX_INLINE -> 640;
            default -> 48;
        };
    }

    /// Gives the time code a fixed slot only on wide layouts.
    private static float timeWidth(Rect box) { return box.width() >= 510 ? 136 : 0; }

    /// Shares one set of bounds between the painter and the input and accessibility trees.
    @Override public @Unmodifiable List<SubPart> subParts(MediaControlsWidget c, Rect box) {
        if (box.isEmpty()) return List.of();
        var p = c.player();
        var caps = p.capabilities();
        boolean steps = caps.frameStepping() && c.showSteps;
        boolean speed = caps.variablePlaybackRate();
        float fixed = 16 + 72 + (steps ? 72 : 0) + (speed ? 56 : 0) + (c.fullscreen != null ? 36 : 0) + 86;
        float scale = Math.min(1, box.width() / (fixed + 78));
        float unit = scale * 36;
        float y = box.y(), h = box.height(), x = box.x() + 8 * scale;
        var parts = new ArrayList<SubPart>(8);
        parts.add(button(PLAY_PAUSE, new Rect(x, y, unit, h), p.state().peek().isActive() ? "Pause" : "Play"));
        x += unit;
        if (steps) {
            parts.add(button(STEP_BACK, new Rect(x, y, unit, h), "Previous frame"));
            x += unit;
            parts.add(button(STEP_FORWARD, new Rect(x, y, unit, h), "Next frame"));
            x += unit;
        }
        float seek = box.width() - fixed * scale - timeWidth(box);
        parts.add(new SubPart(SEEK_BAR, new Rect(x, y, seek, h), caps.seeking(), false, SemanticRole.SLIDER,
                "Seek", 0d, seconds(p.duration().peek()), seconds(c.displayedPosition())));
        x += seek + timeWidth(box);
        parts.add(button(MUTE, new Rect(x, y, unit, h), p.muted().peek() ? "Unmute" : "Mute"));
        x += unit;
        parts.add(new SubPart(VOLUME_BAR, new Rect(x, y, 86 * scale, h), true, false, SemanticRole.SLIDER,
                "Volume", 0d, 100d, p.volume().peek() * 100d));
        x += 86 * scale;
        if (speed) {
            parts.add(button(RATE, new Rect(x, y, 56 * scale, h), "Playback speed " + p.playbackRate().peek() + "x"));
            x += 56 * scale;
        }
        if (c.fullscreen != null) parts.add(button(FULLSCREEN, new Rect(x, y, unit, h), "Toggle fullscreen"));
        return List.copyOf(parts);
    }

    /// Focusable command without a numeric value.
    private static SubPart button(PartId id, Rect bounds, String name) {
        return new SubPart(id, bounds, true, false, SemanticRole.BUTTON, name, null, null, null);
    }

    /// Draws an opaque strip in high contrast mode.
    @Override public void paint(MediaControlsWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        boolean contrast = c.environment().get(Environment.HIGH_CONTRAST);
        canvas.fillRoundedRect(RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 12),
                Brush.solid(contrast ? Color.BLACK : Color.srgb(.055f, .075f, .115f, .95f)));
        canvas.withClip(box, clipped -> {
            for (var part : subParts(c, box)) paintPart(c, clipped, part, contrast, timeWidth(box));
        });
    }

    /// Applies part style overrides to the corresponding command or range.
    private static void paintPart(MediaControlsWidget c, Canvas canvas, SubPart part, boolean contrast, float timestamp) {
        var r = part.localBounds();
        var id = part.id();
        int state = c.partPseudoStateMask(id);
        boolean hot = (state & (PseudoState.HOVERED.mask() | PseudoState.PRESSED.mask())) != 0;
        var shape = c.partShape(id, RoundedRect.of(r.x(), r.y(), r.width(), r.height(), 8));
        canvas.fillRoundedRect(shape, c.partBrush(id, Color.srgb(1, 1, 1, hot ? .13f : 0)));
        boolean focus = (state & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        c.paintPartBorder(id, canvas, shape, focus ? 2 : 0, Color.WHITE);
        var ink = Brush.solid(c.partInk(id, Color.WHITE));
        var p = c.player();
        if (id == SEEK_BAR || id == VOLUME_BAR) {
            double length = seconds(p.duration().peek());
            double played = id == VOLUME_BAR ? p.volume().peek() : length > 0 ? seconds(c.displayedPosition()) / length : 0;
            double buffered = id == SEEK_BAR && length > 0 ? seconds(p.buffered().peek()) / length : 0;
            var accent = Brush.solid(c.partInk(id, contrast ? Color.WHITE : Color.srgb(.35f, .81f, 1)));
            float y = r.centerY();
            float done = r.width() * Math.clamp((float) played, 0, 1);
            track(canvas, r.x(), y, r.width(), Brush.solid(Color.srgb(1, 1, 1, contrast ? .45f : .2f)));
            track(canvas, r.x(), y, r.width() * Math.clamp((float) buffered, 0, 1), Brush.solid(Color.srgb(1, 1, 1, .35f)));
            track(canvas, r.x(), y, done, accent);
            canvas.fillCircle(r.x() + done, y, c.partPresented(id, THUMB_RADIUS, hot ? 7f : 5f), accent);
            if (id == SEEK_BAR && timestamp > 0) {
                label(c, canvas, new Rect(r.maxX(), r.y(), timestamp, r.height()),
                        time(c.displayedPosition()) + " / " + time(p.duration().peek()), ink);
            }
        } else if (id == RATE) label(c, canvas, r, p.playbackRate().peek() + "x", ink);
        else icon(c, canvas, id, r.centerX(), r.centerY(), ink);
    }

    /// Draws one nonempty timeline layer.
    private static void track(Canvas canvas, float x, float y, float width, Brush ink) {
        if (width > 0) canvas.fillRoundedRect(RoundedRect.of(x, y - 2, width, 4, 2), ink);
    }

    /// Formats the visible time without fractional seconds.
    private static String time(Duration value) {
        long h = value.toHours();
        return (h == 0 ? "" : h + ":") + two(value.toMinutesPart()) + ":" + two(value.toSecondsPart());
    }

    /// Two digits for minutes and seconds.
    private static String two(int n) { return n < 10 ? "0" + n : Integer.toString(n); }

    /// Centers labels if the host supplied a fallback chain.
    private static void label(MediaControlsWidget c, Canvas canvas, Rect r, String text, Brush ink) {
        @Nullable var line = c.label(text);
        if (line != null) canvas.withClip(r, clip -> clip.drawGlyphRuns(line.glyphRuns(),
                r.centerX() - line.extent().width() / 2, r.centerY() - line.extent().height() / 2, ink));
    }

    /// Constructs transport glyphs from filled silhouettes and round-ended strokes.
    private static void icon(MediaControlsWidget c, Canvas canvas, PartId id, float x, float y, Brush ink) {
        var path = Path.builder();
        if (id == PLAY_PAUSE && c.player().state().peek().isActive()) {
            path.addRect(new Rect(x - 6, y - 7, 4, 14)).addRect(new Rect(x + 2, y - 7, 4, 14));
        } else if (id == FULLSCREEN) {
            for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) {
                path.moveTo(x + i * 3, y + j * 7);
                path.lineTo(x + i * 8, y + j * 7);
                path.lineTo(x + i * 8, y + j * 2);
            }
            canvas.strokePath(path.build(), Stroke.width(2).capRound(), ink);
            return;
        } else if (id == MUTE) {
            path.moveTo(x - 9, y - 3);
            path.lineTo(x - 5, y - 3);
            path.lineTo(x, y - 7);
            path.lineTo(x, y + 7);
            path.lineTo(x - 5, y + 3);
            path.lineTo(x - 9, y + 3);
            path.closePath();
            var wave = Path.builder();
            if (c.player().muted().peek()) {
                wave.moveTo(x - 8, y + 9);
                wave.lineTo(x + 8, y - 9);
            } else for (int i = 3; i <= 6; i += 3) {
                wave.moveTo(x + i, y - i);
                wave.quadTo(x + 2 * i, y, x + i, y + i);
            }
            canvas.strokePath(wave.build(), Stroke.width(1.7f).capRound(), ink);
        } else {
            int d = id == STEP_BACK ? -1 : 1;
            path.moveTo(x - d * 6, y - 7);
            path.lineTo(x + d * (id == PLAY_PAUSE ? 8 : 5), y);
            path.lineTo(x - d * 6, y + 7);
            path.closePath();
            if (id != PLAY_PAUSE) path.addRect(new Rect(x + d * 7 - 1, y - 7, 2, 14));
        }
        canvas.fillPath(path.build(), FillRule.NON_ZERO, ink);
    }
}
