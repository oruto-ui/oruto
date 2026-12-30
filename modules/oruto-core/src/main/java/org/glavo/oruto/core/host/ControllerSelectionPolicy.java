package org.glavo.oruto.core.host;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.BiFunction;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Controller driver choice shared by windows and their popups.
@NotNullByDefault
public final class ControllerSelectionPolicy {
    /// All known device categories used to decide whether native input remains active.
    private static final EnumSet<ControllerKind> ALL_KINDS = EnumSet.allOf(ControllerKind.class);
    /// Standard provider precedence with category-scoped coexistence.
    private static final ControllerSelectionPolicy AUTOMATIC = new ControllerSelectionPolicy(null, null, null, false);
    /// Native driver without service discovery.
    private static final ControllerSelectionPolicy HOST_ONLY = new ControllerSelectionPolicy(null, null, null, true);
    /// No controller subscriptions.
    private static final ControllerSelectionPolicy DISABLED = new ControllerSelectionPolicy(null, null, null, false);
    /// Optional single-driver application override.
    private final @Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
            @Nullable ControllerProvider> selector;
    /// Optional multi-driver application override.
    private final @Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
            @Unmodifiable List<ControllerProvider>> multiSelector;
    /// Optional explicit AOT-friendly provider list bypassing {@link ServiceLoader}.
    private final @Nullable @Unmodifiable List<ControllerProvider> explicitProviders;
    /// Whether explicit provider mode retains native host input alongside explicit providers.
    private final boolean includeHostNative;

    /// Creates a built-in or application policy.
    private ControllerSelectionPolicy(
            @Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
                    @Nullable ControllerProvider> selector,
            @Nullable BiFunction<@Unmodifiable List<ControllerProvider>, HostEnvironmentInfo,
                    @Unmodifiable List<ControllerProvider>> multiSelector,
            @Nullable @Unmodifiable List<ControllerProvider> explicitProviders,
            boolean includeHostNative) {
        this.selector = selector;
        this.multiSelector = multiSelector;
        this.explicitProviders = explicitProviders;
        this.includeHostNative = includeHostNative;
    }

    /// Resolves available providers by device category so non-conflicting drivers coexist cleanly.
    public static ControllerSelectionPolicy automatic() { return AUTOMATIC; }

    /// Uses only the platform host's driver.
    public static ControllerSelectionPolicy hostOnly() { return HOST_ONLY; }

    /// Skips controller discovery and subscriptions, including mirrors.
    public static ControllerSelectionPolicy disabled() { return DISABLED; }

    /// Selects a single override from available drivers in priority order. Null selects the host driver.
    public static ControllerSelectionPolicy selecting(BiFunction<@Unmodifiable List<ControllerProvider>,
            HostEnvironmentInfo, @Nullable ControllerProvider> selector) {
        return new ControllerSelectionPolicy(Objects.requireNonNull(selector), null, null, false);
    }

    /// Selects an ordered subset of available drivers to coexist alongside unsuppressed native categories.
    public static ControllerSelectionPolicy combining(BiFunction<@Unmodifiable List<ControllerProvider>,
            HostEnvironmentInfo, @Unmodifiable List<ControllerProvider>> selector) {
        return new ControllerSelectionPolicy(null, Objects.requireNonNull(selector), null, true);
    }

    /// Uses an explicit ordered provider list without {@link ServiceLoader} discovery.
    public static ControllerSelectionPolicy withProviders(boolean includeHostNative,
                                                          ControllerProvider... explicitProviders) {
        Objects.requireNonNull(explicitProviders);
        var copy = List.of(explicitProviders);
        return new ControllerSelectionPolicy(null, null, copy, includeHostNative);
    }

    /// Returns the single replacement driver for legacy callers, or null to retain native input.
    @Nullable ControllerProvider replacement(boolean hasNative) {
        if (this == HOST_ONLY || this == DISABLED) return null;
        var available = discoverAvailable();
        if (selector != null) return selector.apply(available, HostEnvironmentInfo.current());
        if (available.isEmpty()) return null;
        var best = available.getFirst();
        return !hasNative || best.suppressesOsDrivers() ? best : null;
    }

    /// Resolves the effective capability for this policy, wrapping multiple drivers in a composite when needed.
    @Nullable ControllerCapability resolveDrivers(@Nullable ControllerCapability nativeInput, HostEventLoop eventLoop) {
        if (this == DISABLED) return null;
        if (this == HOST_ONLY) return nativeInput;
        if (explicitProviders != null) {
            return composeSelected(explicitProviders, includeHostNative ? nativeInput : null, eventLoop, false);
        }
        var available = discoverAvailable();
        if (selector != null) {
            @Nullable var chosen = selector.apply(available, HostEnvironmentInfo.current());
            return chosen == null ? nativeInput : chosen.create(eventLoop);
        }
        if (multiSelector != null) {
            var chosen = List.copyOf(Objects.requireNonNull(multiSelector.apply(available, HostEnvironmentInfo.current())));
            return composeSelected(chosen, nativeInput, eventLoop, false);
        }
        return composeSelected(available, nativeInput, eventLoop, true);
    }

    /// Resolves category-scoped coexistence from a pre-sorted provider list (used by automatic mode and unit tests).
    static @Nullable ControllerCapability resolveFromProviders(@Unmodifiable List<ControllerProvider> available,
                                                               @Nullable ControllerCapability nativeInput,
                                                               HostEventLoop eventLoop) {
        var sorted = available.stream()
                .filter(ControllerProvider::isAvailable)
                .sorted(Comparator.comparingInt(ControllerProvider::priority).reversed()
                        .thenComparing(ControllerProvider::id))
                .toList();
        return composeSelected(sorted, nativeInput, eventLoop, true);
    }

    /// Combines accepted providers with native input using category-scoped suppression rules.
    private static @Nullable ControllerCapability composeSelected(@Unmodifiable List<ControllerProvider> providers,
                                                                  @Nullable ControllerCapability nativeInput,
                                                                  HostEventLoop eventLoop,
                                                                  boolean filterExclusiveConflicts) {
        var claimedNativeKinds = EnumSet.noneOf(ControllerKind.class);
        var children = new ArrayList<CompositeControllerCapability.Child>();
        for (var provider : providers) {
            if (!provider.isAvailable()) continue;
            var supported = provider.supportedKinds();
            if (filterExclusiveConflicts && !supported.isEmpty() && claimedNativeKinds.containsAll(supported)) {
                continue;
            }
            children.add(new CompositeControllerCapability.Child(provider.create(eventLoop), Set.of(), false));
            claimedNativeKinds.addAll(provider.suppressedNativeKinds());
        }
        if (nativeInput != null && !claimedNativeKinds.containsAll(ALL_KINDS)) {
            children.add(new CompositeControllerCapability.Child(
                    nativeInput, Set.copyOf(claimedNativeKinds), true));
        }
        if (children.isEmpty()) return null;
        if (children.size() == 1 && children.getFirst().suppressedKinds().isEmpty()) {
            return children.getFirst().capability();
        }
        return new CompositeControllerCapability(children);
    }

    /// Discovers available providers sorted by descending priority and deterministic ID tie-breaker.
    private static @Unmodifiable List<ControllerProvider> discoverAvailable() {
        return ServiceLoader.load(ControllerProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(ControllerProvider::isAvailable)
                .sorted(Comparator.comparingInt(ControllerProvider::priority).reversed()
                        .thenComparing(ControllerProvider::id))
                .toList();
    }
}
