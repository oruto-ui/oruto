package org.glavo.oruto.spi.session;

import org.jetbrains.annotations.NotNullByDefault;

/// Non-droppable notifications independent of scene delivery.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ReliableRecordKind {
    /// Acknowledgement of a text edit.
    IME_ACK,
    /// Assistive technology announcement.
    SEMANTIC_ANNOUNCEMENT,
    /// Release of a resource lease.
    RESOURCE_RELEASE,
    /// Session lifecycle or control message.
    SESSION_CONTROL
}
