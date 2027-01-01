package org.glavo.oruto.core.interaction;

import java.util.Objects;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paired pointer hover lifecycle interactions scoped to a widget or sub-part.
@NotNullByDefault
public sealed interface HoverInteraction extends Interaction
        permits HoverInteraction.Enter, HoverInteraction.Exit {
    /// Signals that a pointer entered the widget or {@code partId}.
    @NotNullByDefault
    record Enter(@Nullable PartId partId) implements HoverInteraction {
        /// Creates a hover-enter event targeting the whole widget.
        public Enter() {
            this(null);
        }
    }

    /// Signals that the matching {@code enter} hover ended.
    @NotNullByDefault
    record Exit(Enter enter) implements HoverInteraction {
        /// Validates the matching enter event.
        public Exit {
            Objects.requireNonNull(enter, "enter");
        }

        /// Delegates sub-part identity to the originating {@link Enter}.
        @Override
        public @Nullable PartId partId() {
            return enter.partId();
        }
    }
}
