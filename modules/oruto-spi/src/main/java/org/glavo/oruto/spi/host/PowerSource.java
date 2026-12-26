package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
/// Power supply currently driving the system.
@SuppressWarnings("exports")
@NotNullByDefault
public enum PowerSource {
    /// No reliable source information.
    UNKNOWN,
    /// External supply.
    AC_LINE,
    /// Running on stored energy.
    BATTERY,
    /// No battery installed.
    NO_BATTERY
}
