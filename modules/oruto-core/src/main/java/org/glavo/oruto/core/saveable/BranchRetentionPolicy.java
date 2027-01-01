package org.glavo.oruto.core.saveable;

import org.jetbrains.annotations.NotNullByDefault;

/// Three-tier retention strategy for inactive branches in {@code Switch}, {@code Tabs}, and {@code NavigationStack}.
@NotNullByDefault
public enum BranchRetentionPolicy {
    /// Unmount inactive branches and discard their state.
    DISPOSE,
    /// Unmount inactive branches after saving their {@link SaveableStateRegistry} snapshot, restoring on return.
    SAVEABLE,
    /// Keep visited branches mounted and hibernated in {@code ActivityWidget}; evicted or uncached branches
    /// degrade to {@link #SAVEABLE} when {@code saveEvictedState} is enabled.
    KEEP_ALIVE
}
