package org.glavo.oruto.core.interaction;

import java.util.Objects;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paired focus lifecycle interactions capturing whether focus indicators should be visible.
@NotNullByDefault
public sealed interface FocusInteraction extends Interaction
        permits FocusInteraction.Focus, FocusInteraction.Unfocus {
    /// Signals that the widget or {@code partId} gained focus.
    @NotNullByDefault
    record Focus(@Nullable PartId partId, boolean focusVisible) implements FocusInteraction {
        /// Creates a focus event targeting the whole widget.
        public Focus(boolean focusVisible) {
            this(null, focusVisible);
        }
    }

    /// Signals that the matching {@code focus} interaction ended.
    @NotNullByDefault
    record Unfocus(Focus focus) implements FocusInteraction {
        /// Validates the matching focus event.
        public Unfocus {
            Objects.requireNonNull(focus, "focus");
        }

        /// Delegates sub-part identity to the originating {@link Focus}.
        @Override
        public @Nullable PartId partId() {
            return focus.partId();
        }
    }
}
