package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.widgets.PortalKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks active {@link PortalTargetWidget} slots and registered {@link PortalWidget} projections inside one scope.
@NotNullByDefault
final class PortalRegistry {
    /// Environment slot installed by {@link PortalScopeWidget}; defaults to the host's root registry.
    static final EnvironmentKey<@Nullable PortalRegistry> KEY = EnvironmentKey.of(() -> null);

    /// Owning host coordinating reconciliation and transactional target handoff.
    private final WidgetHost host;
    /// Active targets keyed by identity-compared {@link PortalKey}.
    private final Map<PortalKey, PortalTargetWidget> targets = new IdentityHashMap<>();
    /// Registered portals keyed by their target {@link PortalKey}.
    private final Map<PortalKey, List<PortalWidget>> portals = new IdentityHashMap<>();

    /// Creates a registry bound to {@code host}.
    PortalRegistry(WidgetHost host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /// Resolves the nearest enclosing {@link PortalScopeWidget} registry, falling back to the host root registry.
    static PortalRegistry resolve(Widget node) {
        @Nullable PortalRegistry scoped = node.environment().get(KEY);
        return scoped != null ? scoped : node.host().rootPortalRegistry();
    }

    /// Registers {@code target} for {@code key}, handing off transactionally from retiring targets.
    void registerTarget(PortalKey key, PortalTargetWidget target) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(target, "target");
        @Nullable PortalTargetWidget existing = targets.get(key);
        if (existing != null && existing != target) {
            if (!host.isRetiring(existing)) {
                throw new IllegalStateException("Duplicate active PortalTarget for key: " + key.debugName());
            }
            host.onReplaceRollback(() -> {
                if (targets.get(key) == target) {
                    targets.put(key, existing);
                    notifyPortals(key);
                }
            });
        }
        targets.put(key, target);
        notifyPortals(key);
        host.structure(target);
    }

    /// Unregisters {@code target} only when it is still the active mapping for {@code key}.
    void unregisterTarget(PortalKey key, PortalTargetWidget target) {
        if (targets.get(key) == target) {
            targets.remove(key);
            notifyPortals(key);
        }
    }

    /// Registers {@code portal} as a consumer of {@code key}.
    void registerPortal(PortalKey key, PortalWidget portal) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(portal, "portal");
        var list = portals.computeIfAbsent(key, _ -> new ArrayList<>(2));
        if (!list.contains(portal)) {
            list.add(portal);
        }
    }

    /// Removes {@code portal} from {@code key}.
    void unregisterPortal(PortalKey key, PortalWidget portal) {
        @Nullable List<PortalWidget> list = portals.get(key);
        if (list == null) return;
        list.remove(portal);
        if (list.isEmpty()) {
            portals.remove(key);
        }
    }

    /// Returns the currently active target for {@code key}, or {@code null} when missing.
    @Nullable PortalTargetWidget targetFor(PortalKey key) {
        return targets.get(key);
    }

    /// Schedules reconciliation on every portal registered for {@code key}.
    private void notifyPortals(PortalKey key) {
        @Nullable List<PortalWidget> list = portals.get(key);
        if (list == null) return;
        for (int i = 0; i < list.size(); i++) {
            var portal = list.get(i);
            if (portal.isMounted()) {
                host.structure(portal);
            }
        }
    }
}
