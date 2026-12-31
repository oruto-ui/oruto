package org.glavo.oruto.widgets.collection;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Helper resolving collection item activation click count from {@link Environment#PLATFORM_BEHAVIOR}
/// with optional per-widget overrides.
@NotNullByDefault
public final class ItemActivationHelper {
    /// Static helper namespace only.
    private ItemActivationHelper() {}

    /// Resolves the active {@link ItemActivationPolicy} for {@code widget}.
    public static ItemActivationPolicy resolve(Widget widget, @Nullable ItemActivationPolicy override) {
        Objects.requireNonNull(widget, "widget");
        return override != null ? override : widget.environment().get(Environment.PLATFORM_BEHAVIOR).itemActivationPolicy();
    }

    /// Returns whether {@code clickCount} satisfies the resolved activation policy.
    public static boolean shouldActivate(Widget widget, @Nullable ItemActivationPolicy override, int clickCount) {
        return switch (resolve(widget, override)) {
            case SINGLE_CLICK -> clickCount >= 1;
            case DOUBLE_CLICK -> clickCount >= 2;
        };
    }
}
