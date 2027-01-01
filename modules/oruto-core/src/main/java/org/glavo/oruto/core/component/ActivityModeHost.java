package org.glavo.oruto.core.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Internal visibility hook implemented by retained activity boundaries so core containers
/// can toggle hibernation without registering global static callbacks.
@NotNullByDefault
public interface ActivityModeHost {
    /// Transitions this activity boundary between visible and hibernated modes.
    void setActivityVisible(boolean visible);
}
