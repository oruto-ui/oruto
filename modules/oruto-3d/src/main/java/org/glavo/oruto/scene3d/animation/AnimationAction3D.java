package org.glavo.oruto.scene3d.animation;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Stateful playback handle controlling an {@link AnimationClip3D} inside an {@link AnimationMixer3D}.
@NotNullByDefault
public final class AnimationAction3D {
    /// Owning animation mixer receiving state-change notifications.
    private final AnimationMixer3D owner;
    /// Bound immutable animation clip.
    private final AnimationClip3D clip;
    /// Current local playback time in seconds.
    float timeSeconds;
    /// Current blend weight in {@code [0, 1]}.
    float weight = 1f;
    /// Playback speed multiplier (negative values play backward).
    float timeScale = 1f;
    /// Boundary wrap mode.
    AnimationLoopMode loopMode = AnimationLoopMode.REPEAT;
    /// Whether time advancement is paused while retaining the current pose.
    boolean paused = true;
    /// Whether the action is completely stopped and excluded from pose evaluation.
    boolean stopped = true;
    /// Whether a {@link AnimationLoopMode#ONCE_CLAMP} action has reached its boundary.
    boolean finished;
    /// Current oscillation direction when {@link #loopMode} is {@link AnimationLoopMode#PING_PONG}.
    boolean pingPongReverse;
    /// Whether a smooth weight ramp is active.
    boolean fading;
    /// Starting weight of the active fade.
    float fadeStartWeight;
    /// Target weight of the active fade.
    float fadeTargetWeight;
    /// Total duration of the active fade in seconds.
    float fadeDuration;
    /// Elapsed time of the active fade in seconds.
    float fadeElapsed;
    /// Whether to stop this action once the active fade reaches its target weight.
    boolean stopOnFadeComplete;

    /// Package-private constructor called by {@link AnimationMixer3D}.
    AnimationAction3D(AnimationMixer3D owner, AnimationClip3D clip) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.clip = Objects.requireNonNull(clip, "clip");
    }

    /// The bound animation clip.
    public AnimationClip3D clip() {
        return clip;
    }

    /// Current playback time in seconds.
    public float timeSeconds() {
        return timeSeconds;
    }

    /// Current blend weight in {@code [0, 1]}.
    public float weight() {
        return weight;
    }

    /// Playback speed multiplier.
    public float timeScale() {
        return timeScale;
    }

    /// Current loop mode.
    public AnimationLoopMode loopMode() {
        return loopMode;
    }

    /// Whether playback is currently paused.
    public boolean paused() {
        return paused;
    }

    /// Whether a {@link AnimationLoopMode#ONCE_CLAMP} clip has finished playing.
    public boolean finished() {
        return finished;
    }

    /// Whether this action is actively fading toward a higher weight.
    boolean isFadingIn() {
        return fading && fadeTargetWeight > fadeStartWeight;
    }

    /// Whether this action is actively advancing time and requires animation ticks.
    public boolean playing() {
        return !paused && !stopped && !finished && (weight > 0f || isFadingIn());
    }

    /// Sets blend weight clamped to {@code [0, 1]} and cancels any active cross-fade ramp.
    public AnimationAction3D weight(float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("weight must be finite: " + value);
        }
        this.weight = Math.clamp(value, 0f, 1f);
        clearFade();
        owner.notifyStateChanged();
        return this;
    }

    /// Sets the playback speed multiplier.
    public AnimationAction3D timeScale(float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("timeScale must be finite: " + value);
        }
        this.timeScale = value;
        owner.notifyStateChanged();
        return this;
    }

    /// Sets the playback loop mode.
    public AnimationAction3D loopMode(AnimationLoopMode mode) {
        this.loopMode = Objects.requireNonNull(mode, "mode");
        if (mode != AnimationLoopMode.ONCE_CLAMP) {
            this.finished = false;
        }
        owner.notifyStateChanged();
        return this;
    }

    /// Pauses or resumes time advancement while keeping the current pose.
    public AnimationAction3D paused(boolean value) {
        this.paused = value;
        if (!value) {
            this.stopped = false;
        }
        owner.notifyStateChanged();
        return this;
    }

    /// Seeks to {@code value} seconds (clamped to {@code [0, durationSeconds]} when duration is positive).
    public AnimationAction3D timeSeconds(float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("timeSeconds must be finite: " + value);
        }
        float duration = clip.durationSeconds();
        this.timeSeconds = duration > 0f ? Math.clamp(value, 0f, duration) : 0f;
        this.stopped = false;
        this.finished = false;
        owner.notifyStateChanged();
        return this;
    }

    /// Starts or resumes playback, restarting from {@code 0} if previously finished.
    public AnimationAction3D play() {
        this.stopped = false;
        this.paused = false;
        if (this.finished) {
            this.timeSeconds = 0f;
            this.finished = false;
            this.pingPongReverse = false;
        }
        owner.notifyStateChanged();
        return this;
    }

    /// Pauses time advancement while holding the current evaluated pose.
    public AnimationAction3D pause() {
        this.paused = true;
        owner.notifyStateChanged();
        return this;
    }

    /// Stops playback, resets time to {@code 0}, cancels any fade, and excludes this action from evaluation.
    public AnimationAction3D stop() {
        this.stopped = true;
        this.paused = true;
        this.finished = false;
        this.timeSeconds = 0f;
        this.pingPongReverse = false;
        clearFade();
        owner.notifyStateChanged();
        return this;
    }

    /// Resets playback time to {@code 0}, clears finished/fade state, and preserves paused/weight flags.
    public AnimationAction3D reset() {
        this.timeSeconds = 0f;
        this.finished = false;
        this.pingPongReverse = false;
        clearFade();
        owner.notifyStateChanged();
        return this;
    }

    /// Smoothly ramps this action's weight down to {@code 0} (stopping on completion) while ramping {@code next}
    /// up to {@code 1} over {@code durationSeconds}.
    public AnimationAction3D crossFadeTo(AnimationAction3D next, float durationSeconds) {
        Objects.requireNonNull(next, "next");
        if (next == this) {
            clearFade();
            this.weight = 1f;
            return play();
        }
        if (!Float.isFinite(durationSeconds) || durationSeconds <= 0f) {
            this.weight = 0f;
            this.stop();
            next.clearFade();
            next.weight = 1f;
            next.play();
            return next;
        }
        this.fading = true;
        this.fadeStartWeight = this.weight;
        this.fadeTargetWeight = 0f;
        this.fadeDuration = durationSeconds;
        this.fadeElapsed = 0f;
        this.stopOnFadeComplete = true;

        float nextStartWeight = next.stopped ? 0f : next.weight;
        next.weight = nextStartWeight;
        next.stopped = false;
        next.paused = false;
        if (next.finished) {
            next.timeSeconds = 0f;
            next.finished = false;
            next.pingPongReverse = false;
        }
        next.fading = true;
        next.fadeStartWeight = nextStartWeight;
        next.fadeTargetWeight = 1f;
        next.fadeDuration = durationSeconds;
        next.fadeElapsed = 0f;
        next.stopOnFadeComplete = false;
        owner.notifyStateChanged();
        return next;
    }

    /// Clears any active weight fade state.
    void clearFade() {
        this.fading = false;
        this.fadeStartWeight = 0f;
        this.fadeTargetWeight = 0f;
        this.fadeDuration = 0f;
        this.fadeElapsed = 0f;
        this.stopOnFadeComplete = false;
    }

    /// Package-private stop invoked when a fade-out reaches zero without re-entrant listener churn.
    void finishFadeOut() {
        this.weight = 0f;
        this.stopped = true;
        this.paused = true;
        this.finished = false;
        this.timeSeconds = 0f;
        this.pingPongReverse = false;
        clearFade();
    }
}
