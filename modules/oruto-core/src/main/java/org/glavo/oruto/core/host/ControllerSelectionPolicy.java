package org.glavo.oruto.core.host;

import org.glavo.oruto.spi.controller.ControllerProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.BiFunction;

/// Controller driver choice shared by windows and their popups.
@SuppressWarnings("exports")
@NotNullByDefault
public final class ControllerSelectionPolicy {
    /// Standard provider precedence.
    private static final ControllerSelectionPolicy AUTOMATIC = new ControllerSelectionPolicy(null);
    /// Native driver without service discovery.
    private static final ControllerSelectionPolicy HOST_ONLY = new ControllerSelectionPolicy(null);
    /// No controller subscriptions.
    private static final ControllerSelectionPolicy DISABLED = new ControllerSelectionPolicy(null);
    /// Optional application override.
    private final @Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
            @Nullable ControllerProvider> selector;

    /// Creates a built-in or application policy.
    private ControllerSelectionPolicy(@Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
            @Nullable ControllerProvider> selector) {
        this.selector = selector;
    }

    /// Respects the highest-priority provider's native-driver suppression setting.
    public static ControllerSelectionPolicy automatic() { return AUTOMATIC; }

    /// Uses only the platform host's driver.
    public static ControllerSelectionPolicy hostOnly() { return HOST_ONLY; }

    /// Skips controller discovery and subscriptions, including mirrors.
    public static ControllerSelectionPolicy disabled() { return DISABLED; }

    /// Selects an override from available drivers in priority order. Null selects the host driver.
    public static ControllerSelectionPolicy selecting(BiFunction<@Unmodifiable List<ControllerProvider>,
            HostEnvironmentInfo, @Nullable ControllerProvider> selector) {
        return new ControllerSelectionPolicy(Objects.requireNonNull(selector));
    }

    /// Returns the replacement driver, or null to retain native input.
    @Nullable ControllerProvider replacement(boolean hasNative) {
        if (this == HOST_ONLY || this == DISABLED) return null;
        var available = ServiceLoader.load(ControllerProvider.class).stream().map(ServiceLoader.Provider::get)
                .filter(ControllerProvider::isAvailable).sorted(Comparator.comparingInt(ControllerProvider::priority)
                        .reversed()).toList();
        if (selector != null) return selector.apply(available, HostEnvironmentInfo.current());
        if (available.isEmpty()) return null;
        var best = available.getFirst();
        return !hasNative || best.suppressesOsDrivers() ? best : null;
    }
}
