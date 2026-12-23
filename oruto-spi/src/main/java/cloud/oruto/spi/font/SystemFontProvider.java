package cloud.oruto.spi.font;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A snapshot of discoverable fonts independent of a particular renderer.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SystemFontProvider {
    /// All faces in deterministic order.
    @Unmodifiable List<SystemFontDescriptor> availableFonts();

    /// Nearest weight, preferring a matching slant.
    @Nullable SystemFontDescriptor match(String familyName, int weight, boolean italic);

    /// Preferred fallback families for a user locale.
    @Unmodifiable List<SystemFontDescriptor> defaultFallbackChain(Locale locale);
}
