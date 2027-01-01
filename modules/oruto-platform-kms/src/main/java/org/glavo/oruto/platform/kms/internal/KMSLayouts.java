package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.MemoryLayout;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemoryLayout.*;
import static java.lang.foreign.ValueLayout.*;

/// LP64 DRM and poll layouts. Pointer slots use fixed-width storage for off-host tests.
@NotNullByDefault
public final class KMSLayouts {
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
            JAVA_INT.withName("countProps"), paddingLayout(4), JAVA_LONG.withName("props"),
            JAVA_LONG.withName("propValues"), JAVA_INT.withName("countEncoders"), paddingLayout(4),
            JAVA_LONG.withName("encoders"));
    /// DRM connector property metadata (`drmModePropertyRes`).
    public static final MemoryLayout PROPERTY = structLayout(JAVA_INT.withName("id"), JAVA_INT.withName("flags"),
            sequenceLayout(32, JAVA_BYTE).withName("name"),
            JAVA_INT.withName("countValues"), paddingLayout(4), JAVA_LONG.withName("values"),
            JAVA_INT.withName("countEnums"), paddingLayout(4), JAVA_LONG.withName("enums"),
            JAVA_INT.withName("countBlobs"), paddingLayout(4), JAVA_LONG.withName("blobs"));
    /// Single DRM enum entry (`drm_mode_property_enum`).
    public static final MemoryLayout PROPERTY_ENUM = structLayout(JAVA_LONG.withName("value"),
            sequenceLayout(32, JAVA_BYTE).withName("name"));
    /// DRM property blob metadata (`drmModePropertyBlobRes`).
    public static final MemoryLayout PROPERTY_BLOB = structLayout(JAVA_INT.withName("id"),
            JAVA_INT.withName("length"), JAVA_LONG.withName("data"));
    /// DRM plane enumeration list (`drmModePlaneRes`).
    public static final MemoryLayout PLANE_RESOURCES = structLayout(JAVA_INT.withName("countPlanes"),
            paddingLayout(4), JAVA_LONG.withName("planes"));
    /// DRM plane metadata (`drmModePlane`).
    public static final MemoryLayout PLANE = structLayout(JAVA_INT.withName("countFormats"),
            paddingLayout(4), JAVA_LONG.withName("formats"),
            JAVA_INT.withName("crtcId"), JAVA_INT.withName("fbId"),
            JAVA_INT.withName("crtcX"), JAVA_INT.withName("crtcY"),
            JAVA_INT.withName("x"), JAVA_INT.withName("y"),
            JAVA_INT.withName("possibleCrtcs"), JAVA_INT.withName("gammaSize"));
    /// DRM object property listing (`drmModeObjectProperties`).
    public static final MemoryLayout OBJECT_PROPERTIES = structLayout(JAVA_INT.withName("countProps"),
            paddingLayout(4), JAVA_LONG.withName("props"), JAVA_LONG.withName("propValues"));
    /// Header of a DRM `IN_FORMATS` blob (`drm_format_modifier_blob`).
    public static final MemoryLayout FORMAT_MODIFIER_BLOB = structLayout(
            JAVA_INT.withName("version"), JAVA_INT.withName("flags"),
            JAVA_INT.withName("countFormats"), JAVA_INT.withName("formatsOffset"),
            JAVA_INT.withName("countModifiers"), JAVA_INT.withName("modifiersOffset"));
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
    private KMSLayouts() {}
}
