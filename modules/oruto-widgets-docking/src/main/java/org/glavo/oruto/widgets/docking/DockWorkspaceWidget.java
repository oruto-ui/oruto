package org.glavo.oruto.widgets.docking;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Interactive docking workspace rendering recursive split panes, tab groups, and directional drop overlays.
@NotNullByDefault
public final class DockWorkspaceWidget extends Component implements OverlayPainter {
    /// Drag-and-drop payload key carrying a dragged {@link DockPanel#id()}.
    public static final DragDataKey<String> DOCK_PANEL_ID = DragDataKey.of("oruto.dock.panelId");

    /// Workspace state coordinator.
    private final DockController controller;
    /// Active drop-zone preview during drag operations.
    private @Nullable Rect previewBounds;

    /// Creates a docking workspace bound to {@code controller}.
    public DockWorkspaceWidget(DockController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Returns the backing controller.
    public DockController controller() {
        return controller;
    }

    /// Computes the directional {@link DockZone} for a local point inside {@code bounds}
    /// (center 40% = `CENTER`, outer 30% edges = `LEFT`/`RIGHT`/`TOP`/`BOTTOM`).
    public static DockZone zoneAt(Rect bounds, float x, float y) {
        if (bounds.isEmpty()) return DockZone.CENTER;
        float rx = (x - bounds.x()) / bounds.width();
        float ry = (y - bounds.y()) / bounds.height();
        if (rx >= 0.30f && rx <= 0.70f && ry >= 0.30f && ry <= 0.70f) return DockZone.CENTER;
        float dxLeft = rx;
        float dxRight = 1f - rx;
        float dyTop = ry;
        float dyBottom = 1f - ry;
        float min = Math.min(Math.min(dxLeft, dxRight), Math.min(dyTop, dyBottom));
        if (min == dxLeft) return DockZone.LEFT;
        if (min == dxRight) return DockZone.RIGHT;
        if (min == dyTop) return DockZone.TOP;
        return DockZone.BOTTOM;
    }

    /// Computes the visual preview rectangle corresponding to docking into {@code zone} inside {@code bounds}.
    public static Rect previewRectFor(Rect bounds, DockZone zone) {
        if (bounds.isEmpty()) return Rect.EMPTY;
        return switch (zone) {
            case CENTER -> bounds;
            case LEFT -> new Rect(bounds.x(), bounds.y(), bounds.width() * 0.5f, bounds.height());
            case RIGHT -> new Rect(bounds.x() + bounds.width() * 0.5f, bounds.y(), bounds.width() * 0.5f, bounds.height());
            case TOP -> new Rect(bounds.x(), bounds.y(), bounds.width(), bounds.height() * 0.5f);
            case BOTTOM -> new Rect(bounds.x(), bounds.y() + bounds.height() * 0.5f, bounds.width(), bounds.height() * 0.5f);
        };
    }

    /// Updates or clears the active drop preview rectangle during interactive drags.
    public void setDropPreview(@Nullable Rect targetBounds, @Nullable DockZone zone) {
        checkMutation();
        previewBounds = (targetBounds == null || zone == null) ? null : previewRectFor(targetBounds, zone);
        markDirty(DirtyDomain.PAINT);
    }

    /// Paints the active translucent drop-zone preview highlight.
    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var preview = previewBounds;
        if (preview == null || preview.isEmpty()) return;
        var clipped = preview.intersect(area);
        if (clipped.isEmpty()) return;
        var accent = Theme.from(environment()).palette().accent();
        var fill = Color.of(accent.space(), accent.c0(), accent.c1(), accent.c2(), 0.22f);
        canvas.fillRoundedRect(RoundedRect.of(clipped, CornerRadii.all(4f)), Brush.solid(fill));
        canvas.strokeRoundedRect(RoundedRect.of(clipped, CornerRadii.all(4f)), 2f, Brush.solid(accent));
    }

    @Override protected void onMount() {
        super.onMount();
        @Nullable var manager = environment().get(WindowManager.CURRENT);
        if (manager != null) controller.attachWindowManager(manager);
    }

    @Override protected void onUnmount() {
        controller.closeFloatingWindows();
        super.onUnmount();
    }

    @Override protected Widget build(BuildContext cx) {
        // Key SwitchWidget strictly on topology so tab switches and divider drags keep existing widgets mounted.
        var structureKey = org.glavo.oruto.base.reactive.Signal.computed(() -> {
            var root = controller.layoutSignal().get().root();
            return root == null ? "" : topologyKey(root);
        });
        return SwitchWidget.of(structureKey, _ -> {
            var root = controller.layout().root();
            return root == null ? BoxWidget.create() : buildNode(root);
        });
    }

    /// Encodes split/group topology and panel order without active tab or weight values.
    private static String topologyKey(DockNode node) {
        var sb = new StringBuilder();
        appendTopologyKey(node, sb);
        return sb.toString();
    }

    /// Recursively appends structural identity tokens for {@code node}.
    private static void appendTopologyKey(DockNode node, StringBuilder sb) {
        if (node instanceof DockNode.DockTabGroupNode g) {
            sb.append("G(").append(g.groupId()).append(':');
            for (int i = 0; i < g.panelIds().size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(g.panelIds().get(i));
            }
            sb.append(')');
            return;
        }
        var s = (DockNode.DockSplitNode) node;
        sb.append("S(").append(s.splitId()).append(':').append(s.orientation().name()).append('[');
        for (int i = 0; i < s.children().size(); i++) {
            if (i > 0) sb.append(';');
            appendTopologyKey(s.children().get(i), sb);
        }
        sb.append("])");
    }

    /// Recursively locates the active panel ID for {@code groupId} inside {@code node}.
    private static @Nullable String findActivePanel(@Nullable DockNode node, String groupId) {
        if (node == null) return null;
        if (node instanceof DockNode.DockTabGroupNode g) {
            return g.groupId().equals(groupId) ? g.activePanelId() : null;
        }
        var s = (DockNode.DockSplitNode) node;
        for (var child : s.children()) {
            @Nullable String found = findActivePanel(child, groupId);
            if (found != null) return found;
        }
        return null;
    }

    /// Recursively builds widgets for one {@link DockNode}.
    private Widget buildNode(DockNode node) {
        if (node instanceof DockNode.DockTabGroupNode group) {
            var tabs = new ArrayList<TabItem<String>>(group.panelIds().size());
            for (String pid : group.panelIds()) {
                @Nullable var desc = controller.panel(pid);
                String title = desc != null ? desc.title() : pid;
                boolean closable = desc == null || desc.closable();
                var builder = (java.util.function.Supplier<Widget>) () -> {
                    @Nullable var movable = controller.movableSlot(pid);
                    return movable != null ? new PanelSlot(movable) : BoxWidget.create();
                };
                tabs.add(closable
                        ? TabItem.closable(pid, title, builder)
                        : TabItem.of(pid, title, builder));
            }
            String groupId = group.groupId();
            String initialActive = group.activePanelId();
            var activeSignal = org.glavo.oruto.base.reactive.Signal.computed(() -> {
                @Nullable String active = findActivePanel(controller.layoutSignal().get().root(), groupId);
                return active != null ? active : initialActive;
            });
            var tabsWidget = TabsWidget.controlled(tabs, activeSignal, controller::activatePanel)
                    .keepAlive(true)
                    .onClose(controller::closePanel);
            tabsWidget.onPointerObserved(cx -> {
                if (cx.event().action() == PointerAction.DOWN) {
                    String active = tabsWidget.selectedKey();
                    if (!active.equals(controller.activePanelIdSignal().peek())) {
                        controller.activatePanel(active);
                    }
                }
            });
            return tabsWidget;
        }
        var split = (DockNode.DockSplitNode) node;
        var items = new ArrayList<SplitPaneItem>(split.children().size());
        for (int i = 0; i < split.children().size(); i++) {
            items.add(new SplitPaneItem(buildNode(split.children().get(i)),
                    0f, Float.POSITIVE_INFINITY, split.weights().get(i), false));
        }
        String splitId = split.splitId();
        return SplitPaneWidget.of(split.orientation(), items)
                .onRatiosChange(weights -> controller.resizeSplit(splitId, weights));
    }

    /// Lightweight container that safely claims or atomically moves a live {@link MovableContent} slot.
    @NotNullByDefault
    static final class PanelSlot extends ContainerWidget {
        /// Retained panel content slot.
        private final MovableContent movable;
        /// Whether {@link #movable} needs an atomic move or deferred claim after this slot mounts.
        private boolean needsMove;

        /// Attaches immediately if unowned, otherwise defers atomic reparenting until mount.
        PanelSlot(MovableContent movable) {
            this.movable = movable;
            if (movable.parent() == null) {
                children(movable);
                this.needsMove = false;
            } else {
                this.needsMove = true;
            }
        }

        @Override protected void onMount() {
            super.onMount();
            if (movable.parent() == this) {
                needsMove = false;
                return;
            }
            if (needsMove || movable.parent() == null) {
                runtime().scheduleAfterCommit(() -> {
                    if (!isMounted() || movable.parent() == this) return;
                    if (movable.parent() == null) {
                        children(movable);
                        needsMove = false;
                    } else if (movable.isMounted()) {
                        movable.moveTo(this);
                        needsMove = false;
                    }
                });
            }
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            if (children().isEmpty()) {
                return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
            }
            var child = children().getFirst();
            var m = cx.layout(child, constraints, false);
            cx.place(child, 0f, 0f);
            return m;
        }
    }
}
