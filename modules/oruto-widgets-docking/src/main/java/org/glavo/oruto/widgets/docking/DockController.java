package org.glavo.oruto.widgets.docking;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reactive coordinator owning a {@link DockLayout}, panel registry, retained widget slots, and floating windows.
@NotNullByDefault
public final class DockController {
    /// Current immutable docking layout snapshot.
    private final Signal<DockLayout> layoutSignal;
    /// Active panel ID receiving user focus.
    private final Signal<@Nullable String> activePanelId = Signal.of(null);
    /// Registered panel descriptors keyed by panel ID.
    private final Map<String, DockPanel> panels = new LinkedHashMap<>();
    /// Retained live widget slots preserving state across reparenting.
    private final Map<String, MovableContent> movableSlots = new HashMap<>();
    /// Live secondary native windows opened for {@link DockFloatingWindow}s.
    private final Map<String, ManagedWindow> floatingWindowHandles = new HashMap<>();
    /// Optional window manager used for detached floating windows.
    private @Nullable WindowManager windowManager;

    /// Creates a controller starting from {@code initialLayout}.
    public DockController(DockLayout initialLayout) {
        this.layoutSignal = Signal.of(Objects.requireNonNull(initialLayout, "initialLayout"));
    }

    /// Creates an empty dock controller.
    public DockController() {
        this(DockLayout.EMPTY);
    }

    /// Registers a dockable panel descriptor.
    public DockController registerPanel(DockPanel panel) {
        Objects.requireNonNull(panel, "panel");
        panels.put(panel.id(), panel);
        return this;
    }

    /// Returns the registered panel descriptor for {@code panelId}, or {@code null} if unknown.
    public @Nullable DockPanel panel(String panelId) {
        return panels.get(panelId);
    }

    /// Returns the reactive layout snapshot signal.
    public ReadableSignal<DockLayout> layoutSignal() {
        return layoutSignal;
    }

    /// Returns the current layout snapshot without subscribing.
    public DockLayout layout() {
        return layoutSignal.peek();
    }

    /// Returns the reactive active panel ID signal.
    public ReadableSignal<@Nullable String> activePanelIdSignal() {
        return activePanelId;
    }

    /// Attaches a {@link WindowManager} to materialize {@link DockFloatingWindow}s as native secondary windows.
    public void attachWindowManager(@Nullable WindowManager manager) {
        if (this.windowManager == manager) return;
        closeFloatingWindows();
        this.windowManager = manager;
        if (manager != null) syncFloatingWindows();
    }

    /// Returns the retained live {@link MovableContent} hosting {@code panelId}, creating it on first use.
    public @Nullable MovableContent movableSlot(String panelId) {
        var existing = movableSlots.get(panelId);
        if (existing != null) return existing;
        var descriptor = panels.get(panelId);
        if (descriptor == null) return null;
        Widget content = Objects.requireNonNull(descriptor.contentBuilder().get(), "panel content").materialize();
        var movable = new MovableContent(content);
        movableSlots.put(panelId, movable);
        return movable;
    }

    /// Moves {@code panelId} into {@code targetGroupId} along {@code zone}, closing emptied floating windows.
    public void dock(String panelId, String targetGroupId, DockZone zone) {
        layoutSignal.set(layout().dockPanel(panelId, targetGroupId, zone));
        activePanelId.set(panelId);
        syncFloatingWindows();
    }

    /// Detaches {@code panelId} into a floating window at {@code logicalBounds}.
    public void floatPanel(String panelId, Rect logicalBounds) {
        layoutSignal.set(layout().floatPanel(panelId, logicalBounds));
        activePanelId.set(panelId);
        syncFloatingWindows();
    }

    /// Redocks {@code panelId} from a floating window back into {@code targetGroupId} along {@code zone}.
    public void redockFloating(String panelId, String targetGroupId, DockZone zone) {
        dock(panelId, targetGroupId, zone);
    }

    /// Closes and removes {@code panelId} from the workspace and releases its retained slot.
    public void closePanel(String panelId) {
        layoutSignal.set(layout().removePanel(panelId));
        movableSlots.remove(panelId);
        if (panelId.equals(activePanelId.peek())) {
            var remaining = layout().allPanelIds();
            activePanelId.set(remaining.isEmpty() ? null : remaining.iterator().next());
        }
        syncFloatingWindows();
    }

    /// Marks {@code panelId} active inside its containing tab group.
    public void activatePanel(String panelId) {
        @Nullable String groupId = layout().findGroupContaining(panelId);
        if (groupId != null) {
            layoutSignal.set(layout().selectTab(groupId, panelId));
        }
        activePanelId.set(panelId);
    }

    /// Reorders tabs within {@code groupId}.
    public void reorderTab(String groupId, int fromIndex, int toIndex) {
        layoutSignal.set(layout().reorderTab(groupId, fromIndex, toIndex));
    }

    /// Updates persisted split weights for {@code splitId}.
    public void resizeSplit(String splitId, List<Float> newWeights) {
        layoutSignal.set(layout().resizeSplit(splitId, newWeights));
    }

    /// Serializes the current layout to JSON via {@link DockStateCodec}.
    public String saveState() {
        return DockStateCodec.encode(layout());
    }

    /// Restores layout state from JSON, pruning removed panels and clamping floating bounds to {@code displays}.
    public void restoreState(String json, @Unmodifiable List<Rect> displays) {
        layoutSignal.set(DockStateCodec.decode(json, panels.keySet(), displays));
        syncFloatingWindows();
    }

    /// Returns the number of currently open native floating window handles.
    public int openFloatingWindowCount() {
        return floatingWindowHandles.size();
    }

    /// Synchronizes live secondary {@link ManagedWindow} handles with {@link DockLayout#floatingWindows()}.
    void syncFloatingWindows() {
        var manager = windowManager;
        var current = layout().floatingWindows();
        var wantedIds = new HashMap<String, DockFloatingWindow>(current.size());
        for (var fw : current) wantedIds.put(fw.windowId(), fw);

        // Close windows no longer present in layout.
        var iterator = floatingWindowHandles.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!wantedIds.containsKey(entry.getKey())) {
                iterator.remove();
                try {
                    entry.getValue().close();
                } catch (RuntimeException ignored) {}
            }
        }
        if (manager == null) return;

        // Open secondary windows for newly added floating entries.
        for (var fw : current) {
            if (floatingWindowHandles.containsKey(fw.windowId())) continue;
            var bounds = fw.logicalBounds();
            String title = fw.root() instanceof DockNode.DockTabGroupNode g
                    && panels.containsKey(g.activePanelId())
                    ? panels.get(g.activePanelId()).title()
                    : "Floating Panel";
            var descriptor = new WindowDescriptor(title, new Size(bounds.width(), bounds.height()), true, true);
            var spec = WindowSpec.of(descriptor, () -> buildFloatingRoot(fw.root()))
                    .key("dock-float-" + fw.windowId())
                    .onCloseRequest(() -> {
                        floatingWindowHandles.remove(fw.windowId());
                        var updated = layout();
                        for (var node : updated.floatingWindows()) {
                            if (node.windowId().equals(fw.windowId())) {
                                var next = new DockLayout(updated.root(),
                                        updated.floatingWindows().stream()
                                                .filter(w -> !w.windowId().equals(fw.windowId()))
                                                .toList());
                                layoutSignal.set(next);
                                break;
                            }
                        }
                        return true;
                    });
            var managed = manager.open(spec);
            floatingWindowHandles.put(fw.windowId(), managed);
        }
    }

    /// Builds the root widget tree inside a floating window, safely reparenting live slots.
    private Widget buildFloatingRoot(DockNode node) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            @Nullable var slot = movableSlot(g.activePanelId());
            return slot != null ? new DockWorkspaceWidget.PanelSlot(slot) : BoxWidget.create();
        }
        return BoxWidget.create();
    }

    /// Closes all active floating window handles cleanly.
    public void closeFloatingWindows() {
        var handles = List.copyOf(floatingWindowHandles.values());
        floatingWindowHandles.clear();
        for (var handle : handles) {
            try {
                handle.close();
            } catch (RuntimeException ignored) {}
        }
    }
}
