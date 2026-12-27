package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.animation.CompositionAnimator;
import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.core.component.PropertyKey;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Mount and projection hooks for widgets with independent application motion.
@NotNullByDefault
public record CompositionAttachment(CompositionAnimator animator, Runnable mount,
                                    Function<Rect, @Nullable CompositionBinding> project) {
    /// Shared lookup key. Only animated widgets retain a controller.
    public static final PropertyKey<CompositionAttachment> KEY = new PropertyKey<>();
}
