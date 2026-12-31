package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Semantic tactile feedback cues with tuned default dual-motor rumble envelopes.
@NotNullByDefault
public enum HapticCue {
    /// Subtle tick when focus advances across items.
    NAVIGATION_STEP(0.04f, 0.10f, 12),
    /// Crisp bump when directional navigation hits a boundary with no further target.
    BOUNDARY_HIT(0.12f, 0.22f, 24),
    /// Short confirmation pulse when an activation is consumed.
    CONFIRM(0.08f, 0.18f, 18),
    /// Mild pulse when dismissing or stepping back.
    CANCEL(0.06f, 0.14f, 16),
    /// Fine detent pulse while adjusting a value in edit mode.
    EDIT_TICK(0.04f, 0.12f, 10),
    /// Stronger alert pulse for invalid or blocked actions.
    WARNING(0.25f, 0.45f, 45);

    /// Default low-frequency motor intensity in {@code [0, 1]}.
    private final float lowFrequency;
    /// Default high-frequency motor intensity in {@code [0, 1]}.
    private final float highFrequency;
    /// Default pulse duration in milliseconds.
    private final int durationMillis;

    /// Initializes the cue envelope.
    HapticCue(float lowFrequency, float highFrequency, int durationMillis) {
        this.lowFrequency = lowFrequency;
        this.highFrequency = highFrequency;
        this.durationMillis = durationMillis;
    }

    /// Returns the default low-frequency motor intensity in {@code [0, 1]}.
    public float lowFrequency() {
        return lowFrequency;
    }

    /// Returns the default high-frequency motor intensity in {@code [0, 1]}.
    public float highFrequency() {
        return highFrequency;
    }

    /// Returns the default pulse duration in milliseconds.
    public int durationMillis() {
        return durationMillis;
    }
}
