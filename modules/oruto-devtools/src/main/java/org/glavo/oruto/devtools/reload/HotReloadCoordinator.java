package org.glavo.oruto.devtools.reload;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Rebuilds one application subtree without replacing its window or inspector.
@SuppressWarnings("exports")
@NotNullByDefault
public final class HotReloadCoordinator implements AutoCloseable {
    /// Typed application registrations.
    private final ReloadableStateRegistry registry = new ReloadableStateRegistry();
    /// Directory subscriptions owned by this session.
    private final List<AssetWatcher> watchers = new ArrayList<>();
    /// Mount details are detached together on close.
    private volatile @Nullable Mount mount;
    /// Host dispatch, captured on the UI thread.
    private volatile @Nullable Executor executor;
    /// Successful replacements.
    private int reloads;
    /// Coalesces redefinitions targeting the same commit.
    private boolean pending;

    /// A slot must contain just the inspected app.
    public HotReloadCoordinator(UiRuntime runtime, ContainerWidget slot, Supplier<Widget> rootFactory) {
        mount = new Mount(runtime, slot, rootFactory);
    }

    /// Binds the host executor during mount.
    public void bindExecutor(Executor ui) {
        if (mount != null) executor = Objects.requireNonNull(ui);
    }

    /// Per-session application state.
    public ReloadableStateRegistry registry() { return registry; }

    /// Counts only completed replacements.
    public int reloadCount() { return reloads; }

    /// Enqueues a replacement. A static factory returning the current root is a no-op.
    public void remount() {
        @Nullable var m = mount;
        if (m == null || pending || !m.slot.isMounted()) return;
        m.runtime.checkThread();
        if (m.slot.children().isEmpty()) return;
        var previous = m.slot.children().getFirst();
        var values = registry.capture();
        var view = new ViewState();
        view.capture(previous, "0", m.runtime.focusManager().currentFocus());
        var next = m.factory.get();
        if (next == previous) return;
        pending = true;
        try {
            m.slot.children(next);
            m.runtime.scheduleAfterCommit(() -> {
                pending = false;
                if (mount != m || !next.isMounted()) return;
                registry.restore(values);
                view.restore(next, "0", m.runtime);
                reloads++;
            });
        } catch (RuntimeException | Error failure) {
            pending = false;
            throw failure;
        }
    }

    /// Called by external build tooling on any thread after class replacement.
    public void onClassesRedefined(Set<String> classNames) {
        @Nullable var ui = executor;
        if (ui != null && !classNames.isEmpty()) ui.execute(this::remount);
    }

    /// Watches a directory until the subscription or the coordinator closes.
    public AutoCloseable watchAssets(Path directory, Runnable callback) throws IOException {
        @Nullable var ui = executor;
        if (ui == null) throw new IllegalStateException("No mounted application");
        var watcher = new AssetWatcher(directory, ui, callback);
        watchers.add(watcher);
        return () -> {
            watchers.remove(watcher);
            watcher.close();
        };
    }

    /// Stops readers and releases the window, factory and registered state.
    @Override public void close() {
        mount = null;
        executor = null;
        registry.clear();
        @Nullable RuntimeException firstFailure = null;
        try {
            for (var watcher : watchers) {
                try {
                    watcher.close();
                } catch (RuntimeException ex) {
                    if (firstFailure == null) firstFailure = ex;
                    else firstFailure.addSuppressed(ex);
                }
            }
        } finally {
            watchers.clear();
        }
        if (firstFailure != null) throw firstFailure;
    }

    /// The lifetime of a host and its app factory.
    @NotNullByDefault
    private record Mount(UiRuntime runtime, ContainerWidget slot, Supplier<Widget> factory) {}

    /// Logical offsets retain their full precision.
    @NotNullByDefault
    private record Offset(double x, double y) {}

    /// No widget identities survive a reload.
    @NotNullByDefault
    private static final class ViewState {
        /// Tagged and positional scroll anchors.
        private final Map<String, Offset> offsets = new HashMap<>();
        /// Previously focused application target.
        private @Nullable String focused;
        /// Composite controls can rebuild their part identities.
        private @Nullable String partName;

        /// Prefer a stable tag even when the hierarchy changes.
        private static String key(Widget widget, String path) {
            return widget.testTag() == null ? path : "#" + widget.testTag();
        }

        /// Captures only state in the inspected subtree.
        void capture(Widget widget, String path, @Nullable FocusTarget focus) {
            var key = key(widget, path);
            if (focus != null && widget == focus.widget()) {
                focused = key;
                if (focus.partId() != null) partName = focus.partId().name();
            }
            if (widget instanceof ScrollableViewport scroll) {
                @Nullable var hx = scroll.horizontalScrollPosition();
                @Nullable var vy = scroll.verticalScrollPosition();
                offsets.put(key, new Offset(hx == null ? 0 : hx.offset(), vy == null ? 0 : vy.offset()));
            }
            int index = 0;
            for (var child : widget.children()) capture(child, path + "/" + index++, focus);
        }

        /// Focus requires published hit-test geometry.
        void restore(Widget widget, String path, UiRuntime runtime) {
            var key = key(widget, path);
            if (widget instanceof ScrollableViewport scroll) {
                @Nullable Offset offset = offsets.get(key);
                if (offset != null) scroll.jumpTo(offset.x, offset.y);
            }
            if (key.equals(focused)) {
                @Nullable PartId part = null;
                if (partName != null && widget instanceof Control<?, ?> control) {
                    for (var candidate : control.subParts()) {
                        if (candidate.focusable() && candidate.id().name().equals(partName)) {
                            part = candidate.id();
                            break;
                        }
                    }
                }
                runtime.focusManager().requestFocus(new FocusTarget(widget, part), true);
            }
            int index = 0;
            for (var child : widget.children()) restore(child, path + "/" + index++, runtime);
        }
    }
}
