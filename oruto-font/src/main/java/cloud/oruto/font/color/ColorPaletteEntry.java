package cloud.oruto.font.color;

import cloud.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// A decoded CPAL entry.
@SuppressWarnings("exports")
@NotNullByDefault
public record ColorPaletteEntry(Color color) { }
