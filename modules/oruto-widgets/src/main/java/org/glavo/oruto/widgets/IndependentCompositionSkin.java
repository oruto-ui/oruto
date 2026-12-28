package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Opt-in marker for control skins that drive their animation via {@code compositionSubLayers}
/// without requesting UI-thread {@link org.glavo.oruto.core.FrameTicker} ticks.
@SuppressWarnings("exports")
@NotNullByDefault
public interface IndependentCompositionSkin {}
