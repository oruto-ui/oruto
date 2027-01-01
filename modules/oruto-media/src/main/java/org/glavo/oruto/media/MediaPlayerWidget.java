package org.glavo.oruto.media;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A borrowed player with a tappable viewport, status overlay and optional docked transport controls.
@NotNullByDefault
public final class MediaPlayerWidget extends ContainerWidget {
    /// Frame presenter.
    private final VideoWidget video;
    /// Reusable toolbar.
    private final MediaControlsWidget controls;
    /// Non-interactive status layer.
    private final Status status;
    /// Whether the toolbar occupies space.
    private boolean visible = true;
    /// Current single or serial tap handler.
    private GestureRecognizer tap;

    /// Builds the presentation without starting playback.
    private MediaPlayerWidget(MediaPlayer player) {
        video = VideoWidget.of(player);
        controls = MediaControlsWidget.of(player);
        status = new Status(controls);
        video.hitTestPolicy(HitTestPolicy.OPAQUE);
        tap = TapGestureRecognizer.onTap(e -> player.togglePlayPause());
        video.addGestureRecognizer(tap);
        super.children(video, status, controls);
    }

    /// Creates a composite without taking ownership of the player.
    public static MediaPlayerWidget of(MediaPlayer player) { return new MediaPlayerWidget(player); }

    /// Presented player.
    public MediaPlayer player() { return video.player(); }

    /// Underlying viewport.
    public VideoWidget VideoWidget() { return video; }

    /// Toolbar available for skinning and configuration.
    public MediaControlsWidget controls() { return controls; }

    /// Changes how video fits the viewport.
    public MediaPlayerWidget fit(ImageFit fit) { checkMutation(); video.fit(fit); return this; }

    /// Sets frame reconstruction.
    public MediaPlayerWidget sampling(ImageSampling sampling) { checkMutation(); video.sampling(sampling); return this; }

    /// Sets the letterbox fill.
    public MediaPlayerWidget background(@Nullable Brush fill) { checkMutation(); video.background(fill); return this; }

    /// Sets the image displayed before the first frame.
    public MediaPlayerWidget poster(@Nullable ImageHandle poster) { checkMutation(); video.poster(poster); return this; }

    /// Allows pausing on the last unmount.
    public MediaPlayerWidget pauseOnUnmount(boolean pause) { checkMutation(); video.pauseOnUnmount(pause); return this; }

    /// Collapses the toolbar and its hit targets.
    public MediaPlayerWidget showControls(boolean show) {
        checkMutation();
        visible = show;
        if (isMounted()) markHitGeometryDirty();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Reserves double taps for fullscreen while keeping controls independent of viewport taps.
    public MediaPlayerWidget onFullscreenToggle(@Nullable Runnable action) {
        checkMutation();
        controls.onFullscreenToggle(action);
        video.removeGestureRecognizer(tap);
        tap = action == null ? TapGestureRecognizer.onTap(e -> player().togglePlayPause())
                : SerialTapGestureRecognizer.builder().exclusive(true).maxTaps(2).onSerialTap(e -> {
                    if (e.count() == 2) action.run();
                    else player().togglePlayPause();
                }).build();
        video.addGestureRecognizer(tap);
        return this;
    }

    /// Keeps the controls outside native video surfaces as well as software frames.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var natural = player().videoSize().peek();
        float bar = visible ? 48 : 0;
        var size = limits.constrain(new Size(natural.isEmpty() ? 640 : natural.width(),
                (natural.isEmpty() ? 360 : natural.height()) + bar));
        float h = Math.max(0, size.height() - bar);
        var area = BoxConstraints.tightFor(size.width(), h);
        cx.layout(video, area, false);
        cx.layout(status, area, false);
        cx.layout(controls, BoxConstraints.tightFor(size.width(), size.height() - h), false);
        cx.place(video, 0, 0);
        cx.place(status, 0, 0);
        cx.place(controls, 0, h);
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Updates the preferred size when stream metadata becomes available.
    @Override protected void onMount() {
    super.onMount(); watchLayout(player().videoSize()::get); }

    /// Status is painted above software frames without intercepting user input.
    @NotNullByDefault
    private static final class Status extends Widget implements OverlayPainter {
        /// Shares the toolbar's font fallback.
        private final MediaControlsWidget controls;

        /// Keeps all presses on the underlying viewport.
        Status(MediaControlsWidget controls) {
            this.controls = controls;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        /// Redraws only for state and diagnostic changes.
        @Override protected void onMount() {
    super.onMount();
            watchPaint(controls.player().state()::get);
            watchPaint(controls.player().error()::get);
        }

        /// Identifies an informational overlay.
        @Override public SemanticRole semanticRole() { return SemanticRole.STATUS; }

        /// Supplies the same status to screen readers.
        @Override public String semanticName() {
            @Nullable var error = controls.player().error().peek();
            return switch (controls.player().state().peek()) {
                case OPENING -> "Opening…";
                case BUFFERING -> "Buffering…";
                case ERROR -> error == null ? "Playback error" : error.code() + " · " + error.message();
                default -> "";
            };
        }

        /// Centers a compact, clipped diagnostic even in a small viewport.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            String text = semanticName();
            if (text.isEmpty() || area.isEmpty()) return;
            @Nullable var line = controls.label(text);
            float w = Math.min(area.width(), line == null ? 48 : line.extent().width() + 32);
            float x = area.centerX(), y = area.centerY();
            canvas.withClip(area, clip -> {
                clip.fillRoundedRect(RoundedRect.of(x - w / 2, y - 18, w, 36, 12),
                        Brush.solid(Color.srgb(.08f, .1f, .15f, .92f)));
                var ink = Brush.solid(Color.WHITE);
                if (line != null) clip.drawGlyphRuns(line.glyphRuns(), x - w / 2 + 16, y - line.extent().height() / 2, ink);
                else for (int i = -1; i <= 1; i++) clip.fillCircle(x + 9 * i, y, 2, ink);
            });
        }
    }

    /// Enables idle inhibition for playing video. Enabled by default.
    public MediaPlayerWidget keepScreenAwakeWhilePlaying(boolean enabled) {
        video.keepScreenAwakeWhilePlaying(enabled);
        return this;
    }
}
