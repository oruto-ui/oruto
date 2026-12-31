package org.glavo.oruto.core.input;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Snapshot of an in-progress multi-step key sequence and all eligible continuation commands.
@NotNullByDefault
public record ActiveKeySequence(
        @Unmodifiable List<KeyChord> enteredPrefix,
        @Unmodifiable List<Continuation> continuations,
        long startedAtNanos,
        long expiresAtNanos
) {
    /// Copies lists defensively so published snapshots remain immutable.
    public ActiveKeySequence {
        enteredPrefix = List.copyOf(Objects.requireNonNull(enteredPrefix, "enteredPrefix"));
        continuations = List.copyOf(Objects.requireNonNull(continuations, "continuations"));
        if (enteredPrefix.isEmpty()) {
            throw new IllegalArgumentException("ActiveKeySequence requires at least one entered chord");
        }
    }

    /// One eligible command that can complete the active prefix.
    @NotNullByDefault
    public record Continuation(
            Widget owner,
            @Nullable String label,
            KeyboardAccelerator accelerator,
            @Unmodifiable List<KeyChord> remainingSteps
    ) {
        /// Validates and freezes remaining sequence steps.
        public Continuation {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(accelerator, "accelerator");
            remainingSteps = List.copyOf(Objects.requireNonNull(remainingSteps, "remainingSteps"));
            if (remainingSteps.isEmpty()) {
                throw new IllegalArgumentException("Continuation requires at least one remaining chord");
            }
        }
    }
}
