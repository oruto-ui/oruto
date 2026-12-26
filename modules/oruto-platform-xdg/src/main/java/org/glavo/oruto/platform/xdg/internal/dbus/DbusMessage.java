package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.util.List;

/// D-Bus envelope. Missing optional string fields are empty.
@NotNullByDefault
public record DbusMessage(int type, int flags, int serial, int replySerial, String sender, String destination,
                          String path, String iface, String member, String errorName,
                          @Unmodifiable List<DbusValue> body) {
    /// Keeps the message stable across asynchronous dispatch.
    public DbusMessage {
        body = List.copyOf(body);
        if (serial == 0 || type < 1 || type > 4) throw new IllegalArgumentException("Invalid message header");
    }
}
