package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Clock display format for {@link M3TimePickerWidget}.
@NotNullByDefault
public enum M3TimeFormat {
    /// 12-hour dial with `AM`/`PM` period selector.
    HOUR_12,
    /// 24-hour dual-ring dial (`1..12` outer, `13..23` and `00` inner).
    HOUR_24
}
