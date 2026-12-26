package org.glavo.oruto.core.semantics;

import org.jetbrains.annotations.NotNullByDefault;

/// Host-authenticated source of a command or action.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CallerRole {
    /// Local assistive technology.
    LOCAL_AT,
    /// Deterministic test driver.
    TEST_HARNESS,
    /// Observer with no action permission.
    READ_ONLY_VIEWER,
    /// Authorized remote driver.
    REMOTE_CONTROLLER,
    /// Agent requiring explicit host authorization.
    AI_AGENT
}
