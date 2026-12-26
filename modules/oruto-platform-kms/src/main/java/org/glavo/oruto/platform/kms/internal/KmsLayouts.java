package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.MemoryLayout;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

/// LP64 DRM and poll layouts. Pointer slots use fixed-width storage for off-host tests.
@NotNullByDefault
public final class KmsLayouts {
    /// Buffer creation parameters and returned geometry.
    public static final MemoryLayout CREATE = structLayout(JAVA_INT.withName("height"), JAVA_INT.withName("width"),
            JAVA_INT.withName("bpp"), JAVA_INT.withName("flags"), JAVA_INT.withName("handle"),
            JAVA_INT.withName("pitch"), JAVA_LONG.withName("size"));
    /// GEM handle to mapping offset.
    public static final MemoryLayout MAP = structLayout(JAVA_INT.withName("handle"), JAVA_INT, JAVA_LONG.withName("offset"));
    /// GEM handle to retire.
    public static final MemoryLayout DESTROY = structLayout(JAVA_INT.withName("handle"));
    /// CRTC and connector arrays in drmModeRes.
    public static final MemoryLayout RESOURCES = structLayout(sequenceLayout(2, JAVA_LONG),
            JAVA_INT.withName("countCrtcs"), paddingLayout(4), JAVA_LONG.withName("crtcs"),
            JAVA_INT.withName("countConnectors"), paddingLayout(4), JAVA_LONG.withName("connectors"),
            sequenceLayout(4, JAVA_LONG));
    /// Output routing, geometry and available timings.
    public static final MemoryLayout CONNECTOR = structLayout(JAVA_INT.withName("id"), JAVA_INT.withName("encoder"),
            JAVA_INT.withName("type"), JAVA_INT.withName("index"), JAVA_INT.withName("connection"),
            JAVA_INT.withName("mmWidth"), JAVA_INT.withName("mmHeight"), JAVA_INT,
            JAVA_INT.withName("countModes"), paddingLayout(4), JAVA_LONG.withName("modes"),
            sequenceLayout(3, JAVA_LONG), JAVA_INT.withName("countEncoders"), paddingLayout(4),
            JAVA_LONG.withName("encoders"));
    /// Packed scanout timings.
    public static final MemoryLayout MODE = structLayout(JAVA_INT, JAVA_SHORT.withName("width"),
            sequenceLayout(4, JAVA_SHORT), JAVA_SHORT.withName("height"), sequenceLayout(4, JAVA_SHORT),
            JAVA_INT.withName("refresh"), JAVA_INT, JAVA_INT.withName("type"), sequenceLayout(32, JAVA_BYTE));
    /// Current controller and compatible controller index mask.
    public static final MemoryLayout ENCODER = structLayout(JAVA_INT, JAVA_INT, JAVA_INT.withName("crtc"),
            JAVA_INT.withName("possible"), JAVA_INT);
    /// Controller state saved for console restoration.
    public static final MemoryLayout CRTC = structLayout(JAVA_INT.withName("id"), JAVA_INT.withName("buffer"),
            JAVA_INT.withName("x"), JAVA_INT.withName("y"), JAVA_INT, JAVA_INT, JAVA_INT.withName("valid"),
            MODE.withName("mode"), JAVA_INT);
    /// Version two uses the first two callback slots.
    public static final MemoryLayout EVENTS = structLayout(JAVA_INT.withName("version"), paddingLayout(4),
            JAVA_LONG, JAVA_LONG.withName("flip"), JAVA_LONG, JAVA_LONG);
    /// POSIX poll descriptor.
    public static final MemoryLayout POLL = structLayout(JAVA_INT.withName("fd"), JAVA_SHORT.withName("events"),
            JAVA_SHORT.withName("revents"));

    /// Static layouts only.
    private KmsLayouts() {}
}
