package org.glavo.oruto.media;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link MediaControlsWidget}.
@NotNullByDefault
public final class MediaControls extends AbstractWidgetSpec<MediaControls> {
    /// Borrowed playback session.
    private final MediaPlayer player;
    /// Optional playback rate choices.
    private final float @Unmodifiable @Nullable [] playbackRates;
    /// Optional seek step duration.
    private final @Nullable Duration seekStep;
    /// Optional frame-step button visibility flag.
    private final @Nullable Boolean showFrameStep;

    /// Full immutable constructor.
    private MediaControls(
            WidgetModifiers modifiers,
            MediaPlayer player,
            float @Unmodifiable @Nullable [] playbackRates,
            @Nullable Duration seekStep,
            @Nullable Boolean showFrameStep
    ) {
        super(modifiers);
        this.player = Objects.requireNonNull(player, "player");
        this.playbackRates = playbackRates;
        this.seekStep = seekStep;
        this.showFrameStep = showFrameStep;
    }

    /// Creates declarative media transport controls bound to {@code player}.
    public static MediaControls of(MediaPlayer player) {
        return new MediaControls(WidgetModifiers.EMPTY, player, null, null, null);
    }

    @Override
    protected MediaControls withModifiers(WidgetModifiers next) {
        return new MediaControls(next, player, playbackRates, seekStep, showFrameStep);
    }

    /// Returns a copy configuring selectable playback rates.
    public MediaControls playbackRates(float @Unmodifiable ... rates) {
        return new MediaControls(modifiers, player, rates.clone(), seekStep, showFrameStep);
    }

    /// Returns a copy setting the keyboard/button seek step.
    public MediaControls seekStep(Duration step) {
        return new MediaControls(modifiers, player, playbackRates,
                Objects.requireNonNull(step, "step"), showFrameStep);
    }

    /// Returns a copy toggling frame-step buttons.
    public MediaControls showFrameStep(boolean enabled) {
        return new MediaControls(modifiers, player, playbackRates, seekStep, enabled);
    }

    @Override
    protected Widget createWidget() {
        var controls = MediaControlsWidget.of(player);
        if (playbackRates != null) controls.playbackRates(playbackRates);
        if (seekStep != null) controls.seekStep(seekStep);
        if (showFrameStep != null) controls.showFrameStep(showFrameStep);
        return controls;
    }
}
