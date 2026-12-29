package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.WindowHeightSizeClass;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Finite local extents in logical pixels and the inherited environment at classification time.
@NotNullByDefault
public record AdaptiveContext(float width, float height, Environment environment) {
    /// Requires finite nonnegative extents and an environment.
    public AdaptiveContext {
        Objects.requireNonNull(environment);
        AdaptiveLayout.extent(width);
        AdaptiveLayout.extent(height);
    }

    /// Local horizontal size class.
    public WindowSizeClass widthSizeClass() { return WindowSizeClass.forWidth(width); }
    /// Local vertical size class.
    public WindowHeightSizeClass heightSizeClass() { return WindowHeightSizeClass.forHeight(height); }
    /// Includes square containers.
    public boolean isLandscape() { return width >= height; }
    /// Whether the container is taller than it is wide.
    public boolean isPortrait() { return height > width; }
    /// Most recent input modality.
    public InputModality inputModality() { return environment.get(Environment.INPUT_MODALITY); }
    /// Inherited writing axes.
    public WritingMode writingMode() { return environment.get(Environment.WRITING_MODE); }
    /// Inherited text direction.
    public TextDirection textDirection() { return environment.get(Environment.TEXT_DIRECTION); }
    /// Active display medium.
    public DisplayMedium displayMedium() { return environment.get(Environment.DISPLAY_MEDIUM); }
    /// Whether the width is below the threshold.
    public boolean isWidthBelow(float dp) { return width < dp; }
    /// Whether the width reaches the threshold.
    public boolean isWidthAtLeast(float dp) { return width >= dp; }
    /// Whether the height is below the threshold.
    public boolean isHeightBelow(float dp) { return height < dp; }
    /// Whether the height reaches the threshold.
    public boolean isHeightAtLeast(float dp) { return height >= dp; }
}
