package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Size-independent alignment data for one TrueType writing system.
@NotNullByDefault
sealed interface LightMetrics permits CjkMetrics, LatinMetrics {}
