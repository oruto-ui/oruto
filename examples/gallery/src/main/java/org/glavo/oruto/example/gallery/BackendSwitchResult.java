package org.glavo.oruto.example.gallery;

import org.jetbrains.annotations.*;
/// Actual selection after an attempted switch, including recovery.
@SuppressWarnings("exports")
@NotNullByDefault
public record BackendSwitchResult(boolean switched, BackendOption active, @Nullable String message) {}
