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

/// Immutable declarative description for {@link VideoWidget}.
@NotNullByDefault
public final class Video extends AbstractWidgetSpec<Video> {
    /// Borrowed playback session.
    private final MediaPlayer player;
    /// Optional fit mode override.
    private final @Nullable ImageFit fit;
    /// Optional reconstruction filter override.
    private final @Nullable ImageSampling sampling;
    /// Whether an explicit background override was configured.
    private final boolean hasBackground;
    /// Optional letterbox fill (null means transparent when {@link #hasBackground} is true).
    private final @Nullable Brush background;
    /// Optional poster image handle.
    private final @Nullable ImageHandle poster;
    /// Optional pause-on-unmount flag.
    private final @Nullable Boolean pauseOnUnmount;
    /// Optional offscreen auto-pause flag.
    private final @Nullable Boolean pauseWhenOffscreen;
    /// Optional display wake-lock flag.
    private final @Nullable Boolean keepScreenAwakeWhilePlaying;

    /// Full immutable constructor.
    private Video(
            WidgetModifiers modifiers,
            MediaPlayer player,
            @Nullable ImageFit fit,
            @Nullable ImageSampling sampling,
            boolean hasBackground,
            @Nullable Brush background,
            @Nullable ImageHandle poster,
            @Nullable Boolean pauseOnUnmount,
            @Nullable Boolean pauseWhenOffscreen,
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
        this.pauseWhenOffscreen = pauseWhenOffscreen;
        this.keepScreenAwakeWhilePlaying = keepScreenAwakeWhilePlaying;
    }

    /// Creates a declarative video surface presenting {@code player}.
    public static Video of(MediaPlayer player) {
        return new Video(WidgetModifiers.EMPTY, player, null, null, false, null, null, null, null, null);
    }

    @Override
    protected Video withModifiers(WidgetModifiers next) {
        return new Video(next, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting video and poster scaling policy.
    public Video fit(ImageFit fit) {
        return new Video(modifiers, player, Objects.requireNonNull(fit, "fit"), sampling,
                hasBackground, background, poster, pauseOnUnmount, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting reconstruction filtering.
    public Video sampling(ImageSampling sampling) {
        return new Video(modifiers, player, fit, Objects.requireNonNull(sampling, "sampling"),
                hasBackground, background, poster, pauseOnUnmount, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting letterbox fill (or null for transparency).
    public Video background(@Nullable Brush fill) {
        return new Video(modifiers, player, fit, sampling, true, fill, poster,
                pauseOnUnmount, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy setting the poster image shown before the first frame.
    public Video poster(@Nullable ImageHandle poster) {
        return new Video(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy controlling whether the last unmount pauses playback.
    public Video pauseOnUnmount(boolean enabled) {
        return new Video(modifiers, player, fit, sampling, hasBackground, background, poster,
                enabled, pauseWhenOffscreen, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy toggling automatic pause/resume when scrolled offscreen.
    public Video pauseWhenOffscreen(boolean enabled) {
        return new Video(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, enabled, keepScreenAwakeWhilePlaying);
    }

    /// Returns a copy toggling display wake-lock acquisition during playback.
    public Video keepScreenAwakeWhilePlaying(boolean enabled) {
        return new Video(modifiers, player, fit, sampling, hasBackground, background, poster,
                pauseOnUnmount, pauseWhenOffscreen, enabled);
    }

    @Override
    protected Widget createWidget() {
        var video = VideoWidget.of(player);
        if (fit != null) video.fit(fit);
        if (sampling != null) video.sampling(sampling);
        if (hasBackground) video.background(background);
        if (poster != null) video.poster(poster);
        if (pauseOnUnmount != null) video.pauseOnUnmount(pauseOnUnmount);
        if (pauseWhenOffscreen != null) video.pauseWhenOffscreen(pauseWhenOffscreen);
        if (keepScreenAwakeWhilePlaying != null) video.keepScreenAwakeWhilePlaying(keepScreenAwakeWhilePlaying);
        return video;
    }
}
