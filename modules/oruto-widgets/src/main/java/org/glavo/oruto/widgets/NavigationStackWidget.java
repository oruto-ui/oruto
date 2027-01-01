package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative, type-safe navigation container driven by a {@link NavigationPath}.
/// Integrates with LIFO system Back handling, optional back-stack state retention via
/// {@link Widget#activeChildren()}, RTL-aware transition polarity, and optional browser history sync.
@NotNullByDefault
public final class NavigationStackWidget<R> extends ContainerWidget {
    /// Backing reactive route stack.
    private final NavigationPath<R> path;
    /// Factory constructing the root destination widget.
    private final Supplier<Widget> rootBuilder;
    /// Typed route registrations mapped by exact/assignable class (insertion-ordered).
    private final Map<Class<?>, Function<Object, Widget>> typedDestinations = new LinkedHashMap<>();
    /// Fallback destination builder when no typed registration matches.
    private @Nullable Function<R, Widget> fallbackBuilder;
    /// Whether this stack automatically pops on system Back navigation.
    private boolean handleSystemBack = true;
    /// Retention tier governing whether off-screen stack pages stay mounted, save snapshots, or dispose.
    private BranchRetentionPolicy retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
    /// Saveable state holder keyed by unique per-stack-entry identifiers (never raw route equality).
    private final SaveableStateHolder<Long> saveableHolder = SaveableStateHolder.create();
    /// Identifier reserved for the root stack entry.
    private static final long ROOT_ENTRY_ID = 0L;
    /// Monotonic sequence generating unique identifiers for pushed stack entries.
    private long nextEntryId = 1L;
    /// Active stack-entry identifier in {@link BranchRetentionPolicy#SAVEABLE} mode (`-1L` before first build).
    private long activeEntryId = -1L;
    /// Stack entry identities mirrored in {@link BranchRetentionPolicy#SAVEABLE} mode.
    private final List<StackSlot<R>> savedStack = new ArrayList<>();
    /// Whether directional transitions are enabled when not suppressed by {@link Environment#REDUCED_MOTION}.
    private boolean transitionEnabled = true;
    /// Optional codec synchronizing stack state with {@link Environment#NAVIGATION_HISTORY}.
    private @Nullable RouteCodec<R> historyCodec;
    /// Whether an empty initial path seeds itself from {@link NavigationHistoryCapability#currentLocation()}.
    private boolean syncInitialLocation = true;
    /// Retained root destination widget instance when mounted.
    private @Nullable Widget rootPage;
    /// Hibernating wrapper around {@link #rootPage} when {@link #preserveBackStackState} is enabled.
    private @Nullable ActivityWidget rootActivity;
    /// Retained destination widgets keyed by stack entry index (preserving identity while on stack).
    private final List<PageEntry<R>> retainedStack = new ArrayList<>();
    /// Currently visible unwrapped top destination widget.
    private @Nullable Widget activePage;
    /// Direct child slot currently active (either an {@link ActivityWidget} or {@link #activePage}).
    private @Nullable Widget activeSlot;
    /// Removal handle for the active LIFO Back handler.
    private @Nullable Runnable unregisterBack;
    /// Active history capability attached on mount.
    private @Nullable NavigationHistoryCapability attachedHistory;
    /// Prevents echoing incoming browser {@code popstate} updates back to {@code pushLocation}.
    private boolean applyingExternalHistory;
    /// Last slide sign (`+1` trailing push, `-1` trailing pop, `0` replace/none) for transition diagnostics.
    private int lastSlideSign;

    /// Associates a route value with its retained destination widget and optional hibernating wrapper.
    @NotNullByDefault
    private record PageEntry<R>(R route, Widget widget, @Nullable ActivityWidget activity) {}

    /// Associates a route value with its unique stack entry identifier for {@link BranchRetentionPolicy#SAVEABLE}.
    @NotNullByDefault
    private record StackSlot<R>(long entryId, R route) {}

    /// Creates a stack bound to {@code path} and {@code rootBuilder}.
    private NavigationStackWidget(NavigationPath<R> path, Supplier<Widget> rootBuilder,
                            @Nullable Function<R, Widget> destinationBuilder) {
        this.path = Objects.requireNonNull(path, "path");
        this.rootBuilder = Objects.requireNonNull(rootBuilder, "rootBuilder");
        this.fallbackBuilder = destinationBuilder;
    }

    /// Creates a navigation stack using a single destination resolver (e.g., Java 25 pattern-matching switch).
    public static <R> NavigationStackWidget<R> of(NavigationPath<R> path,
                                            Supplier<Widget> rootBuilder,
                                            Function<R, Widget> destinationBuilder) {
        return new NavigationStackWidget<>(path, rootBuilder, Objects.requireNonNull(destinationBuilder, "destinationBuilder"));
    }

    /// Creates a navigation stack configured via typed {@link #destination(Class, Function)} registrations.
    public static <R> NavigationStackWidget<R> of(NavigationPath<R> path, Supplier<Widget> rootBuilder) {
        return new NavigationStackWidget<>(path, rootBuilder, null);
    }

    /// Registers a typed destination builder without reflection.
    @SuppressWarnings("unchecked")
    public <T extends R> NavigationStackWidget<R> destination(Class<T> routeType, Function<T, Widget> builder) {
        checkMutation();
        Objects.requireNonNull(routeType, "routeType");
        Objects.requireNonNull(builder, "builder");
        typedDestinations.put(routeType, route -> builder.apply((T) route));
        return this;
    }

    /// Sets the fallback destination builder used when no typed registration matches.
    public NavigationStackWidget<R> fallbackDestination(Function<R, Widget> builder) {
        checkMutation();
        fallbackBuilder = Objects.requireNonNull(builder, "builder");
        return this;
    }

    /// Enables or disables automatic LIFO system Back handling (enabled by default).
    public NavigationStackWidget<R> handleSystemBack(boolean enabled) {
        checkMutation();
        handleSystemBack = enabled;
        return this;
    }

    /// Controls whether off-screen pages in the back stack retain state via {@link Widget#activeChildren()}.
    /// Maps {@code true} to {@link BranchRetentionPolicy#KEEP_ALIVE} and {@code false} to {@link BranchRetentionPolicy#DISPOSE}.
    public NavigationStackWidget<R> preserveBackStackState(boolean enabled) {
        return retentionPolicy(enabled ? BranchRetentionPolicy.KEEP_ALIVE : BranchRetentionPolicy.DISPOSE);
    }

    /// Selects the retention tier for off-screen pages on the back stack.
    public NavigationStackWidget<R> retentionPolicy(BranchRetentionPolicy policy) {
        checkMutation();
        retentionPolicy = Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Returns the number of stack entries currently holding saved state snapshots.
    public int savedStateCount() {
        return saveableHolder.savedCount();
    }

    /// Enables or disables directional transition metadata (automatically suppressed under reduced motion).
    public NavigationStackWidget<R> transitionEnabled(boolean enabled) {
        checkMutation();
        transitionEnabled = enabled;
        return this;
    }

    /// Attaches a {@link RouteCodec} for bidirectional browser URL history synchronization.
    public NavigationStackWidget<R> historyCodec(@Nullable RouteCodec<R> codec) {
        checkMutation();
        historyCodec = codec;
        return this;
    }

    /// Controls whether mount seeds an empty path from {@link NavigationHistoryCapability#currentLocation()}.
    public NavigationStackWidget<R> syncInitialLocation(boolean enabled) {
        checkMutation();
        syncInitialLocation = enabled;
        return this;
    }

    /// Returns the last computed slide sign (`+1` push, `-1` pop, reversed for RTL, `0` when suppressed).
    public int lastSlideSign() {
        return lastSlideSign;
    }

    /// Returns the currently visible top destination widget, or {@code null} before mount.
    public @Nullable Widget activePage() {
        return activePage;
    }

    /// Resolves a destination widget for {@code route}.
    private Widget buildDestination(R route) {
        for (var entry : typedDestinations.entrySet()) {
            if (entry.getKey().isInstance(route)) {
                return Objects.requireNonNull(entry.getValue().apply(route), "destination widget");
            }
        }
        if (fallbackBuilder != null) {
            return Objects.requireNonNull(fallbackBuilder.apply(route), "destination widget");
        }
        throw new IllegalStateException("No destination registered for route: " + route);
    }

    /// Computes transition polarity respecting {@link TextDirection#RTL} and {@link Environment#REDUCED_MOTION}.
    private void updateSlideSign(NavigationPath.NavigationDirection direction) {
        if (!transitionEnabled || !animationsEnabled()) {
            lastSlideSign = 0;
            return;
        }
        int base = switch (direction) {
            case PUSH -> 1;
            case POP -> -1;
            case REPLACE -> 0;
        };
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        lastSlideSign = rtl ? -base : base;
    }

    /// Reconciles retained pages against the current {@link NavigationPath} snapshot.
    private void reconcileStack(@Unmodifiable List<R> entries) {
        switch (retentionPolicy) {
            case KEEP_ALIVE -> reconcileKeepAlive(entries);
            case SAVEABLE -> reconcileSaveable(entries);
            case DISPOSE -> reconcileDispose(entries);
        }
        updateSlideSign(path.lastDirection());
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    /// Keeps visited stack pages mounted and hibernated inside {@link ActivityWidget} wrappers.
    private void reconcileKeepAlive(@Unmodifiable List<R> entries) {
        savedStack.clear();
        activeEntryId = -1L;
        if (rootPage == null) {
            rootPage = Objects.requireNonNull(rootBuilder.get(), "root widget");
            rootActivity = ActivityWidget.of(ActivityMode.HIDDEN, rootPage);
        } else if (rootActivity == null) {
            rootActivity = ActivityWidget.of(ActivityMode.HIDDEN, rootPage);
        }
        int common = 0;
        int min = Math.min(retainedStack.size(), entries.size());
        while (common < min && retainedStack.get(common).route.equals(entries.get(common))) {
            common++;
        }
        // Dispose popped/replaced suffixes.
        while (retainedStack.size() > common) {
            retainedStack.removeLast();
        }
        for (int i = common; i < entries.size(); i++) {
            R route = entries.get(i);
            Widget destination = buildDestination(route);
            retainedStack.add(new PageEntry<>(route, destination,
                    ActivityWidget.of(ActivityMode.HIDDEN, destination)));
        }
        var all = new ArrayList<Widget>(1 + retainedStack.size());
        boolean rootActive = retainedStack.isEmpty();
        rootActivity.mode(rootActive ? ActivityMode.VISIBLE : ActivityMode.HIDDEN);
        all.add(rootActivity);
        for (int i = 0; i < retainedStack.size(); i++) {
            var page = retainedStack.get(i);
            var wrapper = Objects.requireNonNull(page.activity);
            wrapper.mode(i == retainedStack.size() - 1 ? ActivityMode.VISIBLE : ActivityMode.HIDDEN);
            all.add(wrapper);
        }
        if (rootActive) {
            activePage = rootPage;
            activeSlot = rootActivity;
        } else {
            var top = retainedStack.getLast();
            activePage = top.widget;
            activeSlot = top.activity;
        }
        children(all.toArray(Widget[]::new));
    }

    /// Mounts only the active top page while saving below-top snapshots and discarding popped entries.
    private void reconcileSaveable(@Unmodifiable List<R> entries) {
        retainedStack.clear();
        rootActivity = null;
        int oldDepth = savedStack.size();
        int common = 0;
        int min = Math.min(oldDepth, entries.size());
        while (common < min && savedStack.get(common).route.equals(entries.get(common))) {
            common++;
        }
        if (activePage != null && entries.size() == oldDepth && common == oldDepth) {
            return;
        }
        // Save the outgoing top only when it survived below the newly pushed top page.
        boolean topSurvived = activeEntryId >= 0L && common == oldDepth && entries.size() > oldDepth;
        if (topSurvived) {
            saveableHolder.saveAndClose(activeEntryId);
        }
        // Discard popped or replaced suffix states immediately so removed routes never leak snapshots.
        while (savedStack.size() > common) {
            saveableHolder.removeState(savedStack.removeLast().entryId);
        }
        for (int i = common; i < entries.size(); i++) {
            savedStack.add(new StackSlot<>(nextEntryId++, entries.get(i)));
        }
        long nextId = savedStack.isEmpty() ? ROOT_ENTRY_ID : savedStack.getLast().entryId;
        var registry = saveableHolder.openRegistry(nextId);
        Widget destination;
        try {
            destination = savedStack.isEmpty()
                    ? Objects.requireNonNull(rootBuilder.get(), "root widget")
                    : buildDestination(savedStack.getLast().route);
        } catch (RuntimeException | Error ex) {
            saveableHolder.closeWithoutSave(nextId);
            throw ex;
        }
        var scoped = new EnvironmentProvider(
                Environment.empty().with(Environment.SAVEABLE_STATE_REGISTRY, registry), destination);
        rootPage = savedStack.isEmpty() ? destination : null;
        activePage = destination;
        activeSlot = scoped;
        activeEntryId = nextId;
        children(scoped);
        saveableHolder.commitOpen(nextId);
    }

    /// Mounts only the active top page and discards all inactive state.
    private void reconcileDispose(@Unmodifiable List<R> entries) {
        retainedStack.clear();
        savedStack.clear();
        activeEntryId = -1L;
        rootActivity = null;
        if (entries.isEmpty()) {
            rootPage = Objects.requireNonNull(rootBuilder.get(), "root widget");
            activePage = rootPage;
            activeSlot = rootPage;
            children(rootPage);
        } else {
            R top = entries.getLast();
            Widget page = buildDestination(top);
            retainedStack.add(new PageEntry<>(top, page, null));
            activePage = page;
            activeSlot = page;
            children(page);
        }
    }

    /// Only the active top page participates in layout, painting, hit-testing, focus, and semantics.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return activeSlot == null ? List.of() : List.of(activeSlot);
    }

    /// Measures and places only the active top page.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (activeSlot == null) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var m = cx.layout(activeSlot, limits, cx.parentUsesBaseline());
        cx.place(activeSlot, 0f, 0f);
        return m;
    }

    /// Binds Back handling, optional URL history sync, and reactive path reconciliation.
    @Override
    protected void onMount() {
        super.onMount();
        if (handleSystemBack) {
            @Nullable var session = environment().get(WindowHostSession.CURRENT);
            if (session != null) {
                unregisterBack = session.pushBackHandler(path::pop);
            }
        }
        @Nullable var codec = historyCodec;
        @Nullable var history = environment().get(Environment.NAVIGATION_HISTORY);
        if (codec != null && history != null) {
            attachedHistory = history;
            history.setLocationListener(location -> {
                if (!isMounted()) return;
                var decoded = codec.decode(location);
                applyingExternalHistory = true;
                try {
                    path.replaceAll(decoded);
                } finally {
                    applyingExternalHistory = false;
                }
            });
        }
        var mountGuard = mountGuard();
        runtime().scheduleAfterCommit(() -> {
            if (!mountGuard.isAlive()) return;
            if (codec != null && attachedHistory != null && syncInitialLocation && path.isEmpty()) {
                var decoded = codec.decode(attachedHistory.currentLocation());
                if (!decoded.isEmpty()) {
                    applyingExternalHistory = true;
                    try {
                        path.replaceAll(decoded);
                    } finally {
                        applyingExternalHistory = false;
                    }
                }
            }
            reconcileStack(path.entries());
        });
        final boolean[] firstRun = {true};
        mountScope().effect(() -> {
            var snapshot = path.entriesSignal().get();
            if (firstRun[0]) {
                firstRun[0] = false;
                return;
            }
            boolean external = applyingExternalHistory;
            var direction = path.lastDirection();
            var guard = mountGuard();
            Runnable apply = () -> {
                if (!guard.isAlive()) return;
                reconcileStack(snapshot);
                if (codec != null && attachedHistory != null && !external) {
                    String encoded = NavigationHistoryCapability.sanitizeRelativeLocation(codec.encode(snapshot));
                    if (direction == NavigationPath.NavigationDirection.PUSH) {
                        attachedHistory.pushLocation(encoded);
                    } else {
                        attachedHistory.replaceLocation(encoded);
                    }
                }
            };
            if (runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) apply.run();
            else runtime().scheduleAfterCommit(apply);
        });
    }

    /// Releases Back and history listeners on unmount.
    @Override
    protected void onUnmount() {
        if (unregisterBack != null) {
            unregisterBack.run();
            unregisterBack = null;
        }
        if (attachedHistory != null) {
            attachedHistory.setLocationListener(null);
            attachedHistory = null;
        }
        saveableHolder.clear();
        savedStack.clear();
        activeEntryId = -1L;
        super.onUnmount();
    }

    /// Reconciles active stack entries safely during mount.
    @Override
    protected void onReconcile() {
        super.onReconcile();
    }
}
