package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.platform.kms.internal.KmsModeSelector.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.kms.internal.KmsCall.*;
import static org.glavo.oruto.platform.kms.internal.KmsLayouts.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One controller route with an independent copy of the original console state.
@NotNullByDefault
final class KmsDisplay {
    /// Owning DRM file descriptor.
    final int fd;
    /// Active connector, controller, mode and scale.
    final Selection selection;
    /// Selected timing copied before libdrm frees its array.
    private final MemorySegment mode;
    /// Selected output ID.
    private final MemorySegment output;
    /// Original controller including its timing.
    private final MemorySegment saved;
    /// Original connector IDs, including clones.
    private final MemorySegment routes;
    /// Whether the application has changed scanout.
    private boolean changed;

    /// Captures all state before the first modeset.
    private KmsDisplay(Arena arena, int fd, Selection selection, MemorySegment mode,
                       List<Connector> connectors, MemorySegment crtc) {
        this.fd = fd;
        this.selection = selection;
        this.mode = mode;
        output = arena.allocateFrom(JAVA_INT, selection.connector().id());
        saved = arena.allocate(CRTC).copyFrom(crtc.reinterpret(CRTC.byteSize()));
        var ids = connectors.stream().filter(c -> c.current() == selection.crtc()).mapToInt(Connector::id).toArray();
        routes = arena.allocateFrom(JAVA_INT, ids);
    }

    /// Scans a card, returning no selection for render-only devices.
    static @Nullable KmsDisplay find(Arena arena, int fd, @Nullable String name) {
        var raw = drmModeGetResources.pointer(fd);
        if (raw.address() == 0) return null;
        try {
            var res = raw.reinterpret(RESOURCES.byteSize());
            var controllers = ids(res, 16, 24);
            var connectors = new ArrayList<Connector>();
            var timings = new HashMap<Integer, MemorySegment>();
            for (int id : ids(res, 32, 40)) {
                var ptr = drmModeGetConnector.pointer(fd, id);
                if (ptr.address() == 0) continue;
                try {
                    var c = ptr.reinterpret(CONNECTOR.byteSize());
                    var modes = new ArrayList<Mode>();
                    int count = c.get(JAVA_INT, 32);
                    if (count > 0) {
                        var source = c.get(ADDRESS, 40).reinterpret(count * MODE.byteSize());
                        var copy = arena.allocate(MODE, count).copyFrom(source);
                        timings.put(id, copy);
                        for (int i = 0; i < count; i++) {
                            var m = copy.asSlice(i * MODE.byteSize(), MODE);
                            modes.add(new Mode(i, Short.toUnsignedInt(m.get(JAVA_SHORT, 4)),
                                    Short.toUnsignedInt(m.get(JAVA_SHORT, 14)), m.get(JAVA_INT, 24),
                                    (m.get(JAVA_INT, 32) & 8) != 0));
                        }
                    }
                    int current = encoder(fd, c.get(JAVA_INT, 4), 8);
                    int possible = 0;
                    for (int encoder : ids(c, 72, 80)) possible |= encoder(fd, encoder, 12);
                    connectors.add(new Connector(id, connectorName(c.get(JAVA_INT, 8), c.get(JAVA_INT, 12)),
                            c.get(JAVA_INT, 16) == 1, c.get(JAVA_INT, 20), c.get(JAVA_INT, 24), current, possible, modes));
                } finally {
                    drmModeFreeConnector.run(ptr);
                }
            }
            @Nullable var chosen = KmsModeSelector.select(connectors, controllers, name, System.getenv("ORUTO_KMS_SCALE"));
            if (chosen == null) return null;
            var crtc = drmModeGetCrtc.pointer(fd, chosen.crtc());
            if (crtc.address() == 0) return null;
            try {
                var mode = timings.get(chosen.connector().id()).asSlice(chosen.mode().index() * MODE.byteSize(), MODE);
                return new KmsDisplay(arena, fd, chosen, mode, connectors, crtc);
            } finally {
                drmModeFreeCrtc.run(crtc);
            }
        } finally {
            drmModeFreeResources.run(raw);
        }
    }

    /// Copies a counted array of DRM object IDs.
    private static List<Integer> ids(MemorySegment source, int countOffset, int pointerOffset) {
        int count = source.get(JAVA_INT, countOffset);
        if (count <= 0) return List.of();
        var data = source.get(ADDRESS, pointerOffset).reinterpret(count * 4L);
        var ids = new ArrayList<Integer>(count);
        for (int i = 0; i < count; i++) ids.add(data.getAtIndex(JAVA_INT, i));
        return ids;
    }

    /// Reads an encoder field, or zero for detached encoders.
    private static int encoder(int fd, int id, int offset) {
        if (id == 0) return 0;
        var raw = drmModeGetEncoder.pointer(fd, id);
        if (raw.address() == 0) return 0;
        try {
            return raw.reinterpret(ENCODER.byteSize()).get(JAVA_INT, offset);
        } finally {
            drmModeFreeEncoder.run(raw);
        }
    }

    /// Matches kernel DRM connector names.
    private static String connectorName(int type, int index) {
        var names = List.of("Unknown", "VGA", "DVI-I", "DVI-D", "DVI-A", "Composite", "SVIDEO", "LVDS",
                "Component", "DIN", "DP", "HDMI-A", "HDMI-B", "TV", "eDP", "Virtual", "DSI", "DPI", "Writeback",
                "SPI", "USB");
        return (type >= 0 && type < names.size() ? names.get(type) : "Unknown") + "-" + index;
    }

    /// Activates scanout on initial presentation or seat resume.
    void show(int framebuffer) {
        if (drmModeSetCrtc.result(fd, selection.crtc(), framebuffer, 0, 0, output, 1, mode) != 0)
            throw new IllegalStateException("Cannot set DRM mode on " + selection.connector().name());
        changed = true;
    }

    /// Reinstates all cloned outputs or disables a previously unused controller.
    void restore() {
        if (!changed) return;
        boolean active = saved.get(JAVA_INT, 24) != 0;
        if (drmModeSetCrtc.result(fd, selection.crtc(), active ? saved.get(JAVA_INT, 4) : 0,
                saved.get(JAVA_INT, 8), saved.get(JAVA_INT, 12), active ? routes : NULL,
                active ? (int) (routes.byteSize() / 4) : 0, active ? saved.asSlice(28, MODE) : NULL) != 0)
            throw new IllegalStateException("Failed to restore DRM controller " + selection.crtc());
        changed = false;
    }
}
