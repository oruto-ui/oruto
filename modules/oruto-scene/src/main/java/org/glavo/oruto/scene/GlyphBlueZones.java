package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Receives physical baseline and em-scaled font alignment zones.
@NotNullByDefault
@FunctionalInterface
public interface GlyphBlueZones {
    void beginHinting(float baseline, float xHeight, float capHeight);
}
