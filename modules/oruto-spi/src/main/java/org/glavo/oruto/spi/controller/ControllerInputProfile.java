package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable tuning parameters for controller deadzones, modality wake thresholds, hold-repeat timing,
/// trigger hysteresis, and right-stick viewport scrolling.
@NotNullByDefault
public record ControllerInputProfile(
        float leftStickDeadzone,
        float rightStickDeadzone,
        float modalityWakeDeadzone,
        float triggerPressThreshold,
        float triggerReleaseThreshold,
        long repeatInitialDelayNanos,
        long repeatIntervalNanos,
        float rightStickMaxScrollSpeedDpPerSec,
        float rightStickScrollExponent
) {
    /// Default balanced profile tuned against minor analog drift while remaining responsive.
    public static final ControllerInputProfile DEFAULT = new ControllerInputProfile(
            0.20f,
            0.20f,
            0.35f,
            0.50f,
            0.30f,
            350_000_000L,
            90_000_000L,
            900f,
            2.0f
    );

    /// Validates all radii, hysteresis thresholds, repeat durations, and scroll curve parameters.
    public ControllerInputProfile {
        if (!(Float.isFinite(leftStickDeadzone) && leftStickDeadzone >= 0f && leftStickDeadzone < RadialDeadzone.DEFAULT_OUTER)) {
            throw new IllegalArgumentException("Invalid leftStickDeadzone: " + leftStickDeadzone);
        }
        if (!(Float.isFinite(rightStickDeadzone) && rightStickDeadzone >= 0f && rightStickDeadzone < RadialDeadzone.DEFAULT_OUTER)) {
            throw new IllegalArgumentException("Invalid rightStickDeadzone: " + rightStickDeadzone);
        }
        if (!(Float.isFinite(modalityWakeDeadzone) && modalityWakeDeadzone > 0f && modalityWakeDeadzone <= 1f)) {
            throw new IllegalArgumentException("Invalid modalityWakeDeadzone: " + modalityWakeDeadzone);
        }
        if (!(Float.isFinite(triggerReleaseThreshold) && Float.isFinite(triggerPressThreshold)
                && triggerReleaseThreshold >= 0f && triggerReleaseThreshold < triggerPressThreshold
                && triggerPressThreshold <= 1f)) {
            throw new IllegalArgumentException("Invalid trigger thresholds: release="
                    + triggerReleaseThreshold + ", press=" + triggerPressThreshold);
        }
        if (repeatInitialDelayNanos < 0L || repeatIntervalNanos <= 0L) {
            throw new IllegalArgumentException("Invalid repeat timing: delay="
                    + repeatInitialDelayNanos + ", interval=" + repeatIntervalNanos);
        }
        if (!(Float.isFinite(rightStickMaxScrollSpeedDpPerSec) && rightStickMaxScrollSpeedDpPerSec > 0f)) {
            throw new IllegalArgumentException("Invalid rightStickMaxScrollSpeedDpPerSec: "
                    + rightStickMaxScrollSpeedDpPerSec);
        }
        if (!(Float.isFinite(rightStickScrollExponent) && rightStickScrollExponent >= 1f)) {
            throw new IllegalArgumentException("Invalid rightStickScrollExponent: " + rightStickScrollExponent);
        }
    }
}
