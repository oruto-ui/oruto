package cloud.oruto.spi.host;

import cloud.oruto.base.geometry.Point;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Initial screen placement preference for a newly created top-level window.
/// Platforms that disallow client-chosen top-level coordinates (such as Wayland) treat placement as best-effort.
@SuppressWarnings("exports")
@NotNullByDefault
public sealed interface WindowInitialPlacement permits WindowInitialPlacement.Standard, WindowInitialPlacement.Explicit {
    /// Standard named placement strategies.
    enum Kind {
        /// Delegate placement to the host window manager (e.g., OS cascade).
        SYSTEM_DEFAULT,
        /// Center within the primary display's work area.
        CENTER_PRIMARY,
        /// Center within the display containing the pointer, falling back to the primary display.
        CENTER_CURSOR_DISPLAY
    }

    /// Named placement value.
    record Standard(Kind kind) implements WindowInitialPlacement {
        /// Requires a non-null placement kind.
        public Standard { Objects.requireNonNull(kind); }
    }

    /// Explicit logical top-left screen coordinates.
    record Explicit(Point logicalOrigin) implements WindowInitialPlacement {
        /// Requires a finite logical origin.
        public Explicit {
            Objects.requireNonNull(logicalOrigin);
            if (!Float.isFinite(logicalOrigin.x()) || !Float.isFinite(logicalOrigin.y())) {
                throw new IllegalArgumentException("Window origin must be finite");
            }
        }
    }

    /// Delegate initial position to the operating system or window manager.
    WindowInitialPlacement SYSTEM_DEFAULT = new Standard(Kind.SYSTEM_DEFAULT);
    /// Center within the primary display's work area.
    WindowInitialPlacement CENTER_PRIMARY = new Standard(Kind.CENTER_PRIMARY);
    /// Center within the active cursor display's work area, falling back to primary.
    WindowInitialPlacement CENTER_CURSOR_DISPLAY = new Standard(Kind.CENTER_CURSOR_DISPLAY);

    /// Requests a specific logical top-left screen origin.
    static WindowInitialPlacement at(Point logicalOrigin) {
        return new Explicit(logicalOrigin);
    }

    /// Requests a specific logical top-left screen origin.
    static WindowInitialPlacement at(float logicalX, float logicalY) {
        return new Explicit(new Point(logicalX, logicalY));
    }
}
