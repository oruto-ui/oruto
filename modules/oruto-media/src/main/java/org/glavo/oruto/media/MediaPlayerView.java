package org.glavo.oruto.media;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.ImageSampling;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link MediaPlayerWidget}.
///
/// Named {@code MediaPlayerView} because {@link MediaPlayer} is the playback session controller class.
@NotNullByDefault
public final class MediaPlayerView extends AbstractWidgetSpec<MediaPlayerView> {
    /// Borrowed playback session.
    private final MediaPlayer player;
    /// Optional fit mode override.
    private final @Nullable ImageFit fit;
    /// Optional reconstruction filter override.
    private final @Nullable ImageSampling sampling;
    /// Whether an explicit background override was configured.
    private final boolean hasBackground;
    /// Optional letterbox fill.
    private final @Nullable Brush background;
    /// Optional poster image handle.
    private final @Nullable ImageHandle poster;
    /// Optional pause-on-unmount flag.
    private final @Nullable Boolean pauseOnUnmount;
    /// Optional transport controls visibility flag.
    private final @Nullable Boolean showControls;
    /// Optional fullscreen toggle action.
    private final @Nullable Runnable onFullscreenToggle;
    /// Optional display wake-lock flag.
    private final @Nullable Boolean keepScreenAwakeWhilePlaying;

    /// Full immutable constructor.
    private MediaPlayerView(
            WidgetModifiers modifiers,
            MediaPlayer player,
            @Nullable ImageFit fit,
            @Nullable ImageSampling sampling,
            boolean hasBackground,
            @Nullable Brush background,
            @Nullable ImageHandle poster,
            @Nullable Boolean pauseOnUnmount,
            @Nullable Boolean showControls,
            @Nullable Runnable onFullscreenToggle,
            @Nullable Boolean keepScreenAwakeWhilePlaying
    ) {
        super(modifiers);
        this.player = Objects.requireNonNull(player, "player");
        this.fit = fit;
        this.sampling = sampling;
        this.hasBackground = hasBackground;
        this.background = background;
        this.poster = poster;
        this.pauseOnUnmount = pauseOnUnmount;
        this.showControls = showControls;
        this.onFullscreenToggle = onFullscreenToggle;
        this.keepScreenAwakeWhilePlaying = keepScreenAwakeWhilePlaying;
    }

    /// Creates a combined video surface and controls view for {@code player}.
    public static MediaPlayerView of(MediaPlayer player) {
        return new MediaPlayerView(WidgetModifiers.EMPTY, player,
                null, null, false, null, null, null, null, null, null);
    }

    @Override
    protected MediaPlayerView withModifiers(WidgetModifiers next) {
        return new MediaPlayerView(next, player, fit, sampling, hasBackground, background,
                poster, pauseOnUnmount, showControls, onFullscreenToggle, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting video scaling policy.
    public MediaPlayerView fit(ImageFit fit) {
        return new MediaPlayerView(modifiers, player, Objects.requireNonNull(fit, "fit"), sampling,
                hasBackground, background, poster, pauseOnUnmount, showControls, onFullscreenToggle,
                keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting reconstruction filtering.
    public MediaPlayerView sampling(ImageSampling sampling) {
        return new MediaPlayerView(modifiers, player, fit, Objects.requireNonNull(sampling, "sampling"),
                hasBackground, background, poster, pauseOnUnmount, showControls, onFullscreenToggle,
                keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting letterbox fill.
    public MediaPlayerView background(@Nullable Brush fill) {
        return new MediaPlayerView(modifiers, player, fit, sampling, true, fill, poster,
                pauseOnUnmount, showControls, onFullscreenToggle, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting the poster image.
    public MediaPlayerView poster(@Nullable ImageHandle poster) {
        return new MediaPlayerView(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, showControls, onFullscreenToggle, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy controlling pause-on-unmount behavior.
    public MediaPlayerView pauseOnUnmount(boolean enabled) {
        return new MediaPlayerView(modifiers, player, fit, sampling, hasBackground, background, poster,
                enabled, showControls, onFullscreenToggle, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy toggling overlaid transport controls.
    public MediaPlayerView showControls(boolean show) {
        return new MediaPlayerView(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, show, onFullscreenToggle, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting the fullscreen toggle callback.
    public MediaPlayerView onFullscreenToggle(@Nullable Runnable action) {
        return new MediaPlayerView(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, showControls, action, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy toggling display wake-lock acquisition during playback.
    public MediaPlayerView keepScreenAwakeWhilePlaying(boolean enabled) {
        return new MediaPlayerView(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, showControls, onFullscreenToggle, enabled);
    }

    @Override
    protected Widget createWidget() {
        var view = MediaPlayerWidget.of(player);
        if (fit != null) view.fit(fit);
        if (sampling != null) view.sampling(sampling);
        if (hasBackground) view.background(background);
        if (poster != null) view.poster(poster);
        if (pauseOnUnmount != null) view.pauseOnUnmount(pauseOnUnmount);
        if (showControls != null) view.showControls(showControls);
        if (onFullscreenToggle != null) view.onFullscreenToggle(onFullscreenToggle);
        if (keepScreenAwakeWhilePlaying != null) view.keepScreenAwakeWhilePlaying(keepScreenAwakeWhilePlaying);
        return view;
    }
}
