package org.glavo.oruto.particles;

import org.jetbrains.annotations.NotNullByDefault;

/// Accessibility and display-medium policy governing particle animation playback.
@NotNullByDefault
public enum ParticleMotionPolicy {
    /// Suppresses particle animation under {@code Environment.REDUCED_MOTION} or {@code DisplayMedium.E_PAPER}.
    RESPECT_REDUCED_MOTION,
    /// Runs particle animation regardless of reduced-motion or display-medium preferences.
    ALWAYS_RUN
}
