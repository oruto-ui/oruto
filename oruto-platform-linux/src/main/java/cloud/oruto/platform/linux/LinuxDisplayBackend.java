package cloud.oruto.platform.linux;

import org.jetbrains.annotations.NotNullByDefault;

/// AUTO prefers an advertised Wayland session over X11.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LinuxDisplayBackend {
    AUTO, WAYLAND, X11
}
