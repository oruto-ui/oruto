package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;

/// Converts between AppKit and top-left desktop coordinates.
@NotNullByDefault
public record MacosDisplayMapper(float primaryHeight) {
    /// The transform is its own inverse.
    public Rect flip(Rect r) {
        return new Rect(r.x(), primaryHeight-r.maxY(), r.width(), r.height());
    }

    /// Backing pixel rectangle for an AppKit frame.
    public IntRect physical(Rect frame, float scale) {
        var r = flip(frame);
        return new IntRect(Math.round(r.x()*scale),Math.round(r.y()*scale),
                Math.round(r.width()*scale),Math.round(r.height()*scale));
    }
}
