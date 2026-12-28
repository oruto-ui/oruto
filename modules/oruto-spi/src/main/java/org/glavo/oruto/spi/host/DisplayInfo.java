package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import java.util.Objects;

/// One monitor in top-left virtual desktop coordinates.
@NotNullByDefault
@SuppressWarnings("exports")
public record DisplayInfo(long displayId, String name, boolean primary, Rect logicalBounds, Rect logicalWorkArea,
                          IntRect physicalBounds, float scaleFactor, DisplayCapabilities capabilities) {
    /// Requires positive dimensions, positive scale, and non-null capabilities.
    public DisplayInfo {
        Objects.requireNonNull(name);
        Objects.requireNonNull(capabilities);
        if (logicalBounds.isEmpty() || logicalWorkArea.isEmpty() || physicalBounds.width() == 0
                || physicalBounds.height() == 0 || !Float.isFinite(scaleFactor) || scaleFactor <= 0)
            throw new IllegalArgumentException("Invalid display geometry");
    }

    /// Backward-compatible constructor defaulting to [DisplayCapabilities#DEFAULT].
    public DisplayInfo(long displayId, String name, boolean primary, Rect logicalBounds, Rect logicalWorkArea,
                       IntRect physicalBounds, float scaleFactor) {
        this(displayId, name, primary, logicalBounds, logicalWorkArea, physicalBounds, scaleFactor,
                DisplayCapabilities.DEFAULT);
    }

    /// Converts logical edges relative to this monitor's origin.
    public IntRect physical(Rect area) {
        int x = Math.round((area.x()-logicalBounds.x())*scaleFactor);
        int y = Math.round((area.y()-logicalBounds.y())*scaleFactor);
        return new IntRect(Math.addExact(physicalBounds.x(), x), Math.addExact(physicalBounds.y(), y),
                Math.round((area.maxX()-logicalBounds.x())*scaleFactor)-x,
                Math.round((area.maxY()-logicalBounds.y())*scaleFactor)-y);
    }

    /// Converts physical extents to logical units.
    public Rect logical(IntRect area) {
        return new Rect(logicalBounds.x()+(area.x()-physicalBounds.x())/scaleFactor,
                logicalBounds.y()+(area.y()-physicalBounds.y())/scaleFactor,
                area.width()/scaleFactor, area.height()/scaleFactor);
    }
}
