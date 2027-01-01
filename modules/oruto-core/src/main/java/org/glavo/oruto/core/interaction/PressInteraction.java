package org.glavo.oruto.core.interaction;

import java.util.Objects;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paired press lifecycle interactions carrying local press coordinates and activation modality.
@NotNullByDefault
public sealed interface PressInteraction extends Interaction
        permits PressInteraction.Press, PressInteraction.Release, PressInteraction.Cancel {
    /// Signals the start of a press on a widget or sub-part.
    @NotNullByDefault
    record Press(float localX, float localY, @Nullable PartId partId, boolean keyboard) implements PressInteraction {
        /// Creates a pointer press targeting the whole widget.
        public Press(float localX, float localY) {
            this(localX, localY, null, false);
        }

        /// Creates a pointer press optionally scoped to {@code partId}.
        public Press(float localX, float localY, @Nullable PartId partId) {
            this(localX, localY, partId, false);
        }
    }

    /// Signals successful completion of the matching {@code press}.
    @NotNullByDefault
    record Release(Press press) implements PressInteraction {
        /// Validates the matching press event.
        public Release {
            Objects.requireNonNull(press, "press");
        }

        /// Delegates sub-part identity to the originating {@link Press}.
        @Override
        public @Nullable PartId partId() {
            return press.partId();
        }
    }

    /// Signals cancellation of the matching {@code press} without activation.
    @NotNullByDefault
    record Cancel(Press press) implements PressInteraction {
        /// Validates the matching press event.
        public Cancel {
            Objects.requireNonNull(press, "press");
        }

        /// Delegates sub-part identity to the originating {@link Press}.
        @Override
        public @Nullable PartId partId() {
            return press.partId();
        }
    }
}
