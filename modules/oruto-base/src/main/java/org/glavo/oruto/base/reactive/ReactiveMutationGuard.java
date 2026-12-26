package org.glavo.oruto.base.reactive;

import org.jetbrains.annotations.NotNullByDefault;

/// Checks signal writes before any change, including equality checks.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface ReactiveMutationGuard {
    /// Receives the writable handle and whether it was created since this guard was installed.
    void beforeWrite(Object signal, boolean local);
}
