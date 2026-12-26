package org.glavo.oruto.core.style;

import org.jetbrains.annotations.NotNullByDefault;

/// Presentation behavior when a resolved target changes.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface TransitionSpec permits TweenTransition, SpringTransition {}
