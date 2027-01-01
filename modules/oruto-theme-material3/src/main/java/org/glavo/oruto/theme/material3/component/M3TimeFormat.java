package org.glavo.oruto.theme.material3.component;

import org.glavo.oruto.widgets.TimeFormat;
import org.jetbrains.annotations.NotNullByDefault;

/// Deprecated clock display format alias for {@link M3TimePickerWidget}; use {@link TimeFormat} instead.
@Deprecated(forRemoval = true)
@NotNullByDefault
public enum M3TimeFormat {
    /// 12-hour dial with `AM`/`PM` period selector.
    HOUR_12,
    /// 24-hour dual-ring dial (`1..12` outer, `13..23` and `00` inner).
    HOUR_24;

    /// Converts this legacy Material format constant onto the shared {@link TimeFormat}.
    public TimeFormat toTimeFormat() {
        return switch (this) {
            case HOUR_12 -> TimeFormat.HOUR_12;
            case HOUR_24 -> TimeFormat.HOUR_24;
        };
    }

    /// Converts a shared {@link TimeFormat} onto the closest {@link M3TimeFormat}.
    public static M3TimeFormat fromTimeFormat(TimeFormat format) {
        return format == TimeFormat.HOUR_24 ? HOUR_24 : HOUR_12;
    }
}
