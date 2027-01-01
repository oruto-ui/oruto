package org.glavo.oruto.core.interaction;

import java.util.Objects;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paired drag lifecycle interactions carrying starting coordinates and optional sub-part identity.
@NotNullByDefault
public sealed interface DragInteraction extends Interaction
        permits DragInteraction.Start, DragInteraction.Stop, DragInteraction.Cancel {
    /// Signals the beginning of a drag gesture on the widget or {@code partId}.
    @NotNullByDefault
    record Start(float localX, float localY, @Nullable PartId partId) implements DragInteraction {
        /// Creates a drag-start event targeting the whole widget.
        public Start(float localX, float localY) {
            this(localX, localY, null);
        }
    }

    /// Signals normal completion of the matching {@code start} drag.
    @NotNullByDefault
    record Stop(Start start) implements DragInteraction {
        /// Validates the matching drag-start event.
        public Stop {
            Objects.requireNonNull(start, "start");
        }

        /// Delegates sub-part identity to the originating {@link Start}.
        @Override
        public @Nullable PartId partId() {
            return start.partId();
        }
    }

    /// Signals cancellation of the matching {@code start} drag.
    @NotNullByDefault
    record Cancel(Start start) implements DragInteraction {
        /// Validates the matching drag-start event.
        public Cancel {
            Objects.requireNonNull(start, "start");
        }

        /// Delegates sub-part identity to the originating {@link Start}.
        @Override
        public @Nullable PartId partId() {
            return start.partId();
        }
    }
}
