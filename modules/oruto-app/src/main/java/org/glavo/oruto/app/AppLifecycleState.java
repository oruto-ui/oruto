package org.glavo.oruto.app;

import org.jetbrains.annotations.NotNullByDefault;

/// Coarse-grained lifecycle state of an Oruto application or standalone host.
@NotNullByDefault
public enum AppLifecycleState {
    /// Application is running in the foreground with at least one active/visible surface or viewer.
    ACTIVE,
    /// Application is visible but temporarily inactive (e.g., unfocused or interrupted).
    INACTIVE,
    /// Application is in the background (or a standalone web mirror has zero visible viewers).
    BACKGROUND,
    /// Application shutdown or finish has started and resources are tearing down.
    STOPPING
}
