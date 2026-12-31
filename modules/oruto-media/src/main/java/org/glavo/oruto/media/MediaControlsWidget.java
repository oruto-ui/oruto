package org.glavo.oruto.media;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.Objects;

/// A replaceable playback toolbar. The caller retains ownership of the player.
@NotNullByDefault
public final class MediaControlsWidget extends Control<MediaControlsWidget, MediaControlsBehavior> {
    /// Start or suspend playback.
    public static final PartId PLAY_PAUSE = PartId.of("play-pause");
    /// Preview and commit an absolute time.
    public static final PartId SEEK_BAR = PartId.of("seek-bar");
    /// Toggle audio.
    public static final PartId MUTE = PartId.of("mute");
    /// Adjust gain.
    public static final PartId VOLUME_BAR = PartId.of("volume-bar");
    /// Cycle playback speed.
    public static final PartId RATE = PartId.of("rate");
    /// Previous frame.
    public static final PartId STEP_BACK = PartId.of("step-back");
    /// Next frame.
    public static final PartId STEP_FORWARD = PartId.of("step-forward");
    /// Toggle presentation mode.
    public static final PartId FULLSCREEN = PartId.of("fullscreen");
    /// Radius of a timeline or volume handle in logical units.
    static final StyleKey<Float> THUMB_RADIUS = new StyleKey<>(5f, DirtyDomain.PAINT, ValueInterpolator.FLOAT);
    /// Short input transitions use the style engine and require no playback ticker.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder()
            .part(SEEK_BAR, MediaControlsWidget::thumb)
            .part(VOLUME_BAR, MediaControlsWidget::thumb).build();

    /// Expands only the active range handle.
    private static void thumb(StyleBuilder part) {
        part.theme(base -> base.set(THUMB_RADIUS, 5f))
                .pseudo(PseudoState.HOVERED, hot -> hot.set(THUMB_RADIUS, 7f))
                .pseudo(PseudoState.PRESSED, hot -> hot.set(THUMB_RADIUS, 7f))
                .transition(THUMB_RADIUS, new TweenTransition(100, Easing.LINEAR));
    }

    /// Borrowed session.
    private final MediaPlayer player;
    /// Positive multipliers in cycling order.
    private float @Unmodifiable [] rates = {0.5f, 0.75f, 1, 1.25f, 1.5f, 2};
    /// Keyboard and accessibility seek increment.
    Duration step = Duration.ofSeconds(5);
    /// Host-owned fullscreen command.
    @Nullable Runnable fullscreen;
    /// Whether supported frame commands are visible.
    boolean showSteps = true;
    /// Pending time, never sent to the decoder until release.
    @Nullable Duration preview;
    /// Armed part, if any.
    @Nullable PartId armed;
    /// Pointer owning the current press.
    int pointer;

    /// Creates the default skin and behavior.
    private MediaControlsWidget(MediaPlayer player) {
        super(new MediaControlsBehavior(), new MediaControlsSkin());
        this.player = Objects.requireNonNull(player);
        focusable(false);
        style(DEFAULT_STYLE);
    }

    /// Creates a toolbar for an existing player.
    public static MediaControlsWidget of(MediaPlayer player) { return new MediaControlsWidget(player); }

    /// Current playback session.
    public MediaPlayer player() { return player; }

    /// Replaces the nonempty list of positive, finite speeds.
    public MediaControlsWidget playbackRates(float @Unmodifiable ... rates) {
        checkMutation();
        if (rates.length == 0) throw new IllegalArgumentException("No playback rates");
        for (float rate : rates) MediaPlayerConfig.checkRate(rate);
        this.rates = rates.clone();
        return this;
    }

    /// Sets a positive keyboard seek interval.
    public MediaControlsWidget seekStep(Duration step) {
        checkMutation();
        if (!step.isPositive()) throw new IllegalArgumentException("Nonpositive seek interval");
        this.step = step;
        return this;
    }

    /// A null command removes the fullscreen button.
    public MediaControlsWidget onFullscreenToggle(@Nullable Runnable handler) {
        checkMutation();
        fullscreen = handler;
        if (isMounted()) markHitGeometryDirty();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls visibility of frame commands on supporting backends.
    public MediaControlsWidget showFrameStep(boolean enabled) {
        checkMutation();
        showSteps = enabled;
        if (isMounted()) markHitGeometryDirty();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Whether a seek gesture is in progress.
    public boolean isScrubbing() { return preview != null; }

    /// Live preview or current decoder position.
    public Duration displayedPosition() { return preview != null ? preview : player.position().get(); }

    /// Advances to the first configured speed after an unlisted multiplier.
    void cycleRate() {
        for (int i = 0; i < rates.length; i++) {
            if (rates[i] == player.playbackRate().peek()) {
                player.playbackRate(rates[(i + 1) % rates.length]);
                return;
            }
        }
        player.playbackRate(rates[0]);
    }

    /// Shapes a single horizontal toolbar label when the environment provides fonts.
    @Nullable TextLayoutResult label(String text) {
        return shape(text, 0, WritingMode.HORIZONTAL_TB, 12);
    }

    /// Only capability changes can alter the set of parts.
    @Override protected void onMount() {
        super.onMount();
        watchLayout(() -> {
            player.capabilitiesSignal().get();
            markHitGeometryDirty();
        });
        watchPaint(() -> {
            player.state().get();
            player.position().get();
            player.duration().get();
            player.buffered().get();
            player.volume().get();
            player.muted().get();
            player.playbackRate().get();
            player.backendIdSignal().get();
            player.error().get();
        });
    }

    /// Drops any uncommitted preview.
    @Override protected void onUnmount() {
        armed = null;
        preview = null;
        super.onUnmount();
    }

    /// Groups the commands for assistive technology.
    @Override public SemanticRole semanticRole() { return SemanticRole.TOOLBAR; }

    /// Allows an explicit accessible name to override the default.
    @Override public String semanticName() { return Objects.requireNonNullElse(super.semanticName(), "Media controls"); }
}
