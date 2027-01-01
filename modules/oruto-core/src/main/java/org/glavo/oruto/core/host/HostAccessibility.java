package org.glavo.oruto.core.host;

import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.spi.a11y.*;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Writer-confined adapter. No projection exists on this bridge until a client attaches.
@NotNullByDefault
final class HostAccessibility implements AccessibilityBridgeHandler, AutoCloseable {
    /// Window publishing the tree.
    private final WindowHostSession session;
    /// Single writer for queries and commands.
    private final UIRuntime ui;
    /// Native update sink.
    private final AccessibilityCapability capability;
    /// On-demand subscription.
    private @Nullable SemanticsBus.Subscription subscription;
    /// Root of the latest patch.
    private long rootId;

    /// Registers a dormant provider.
    HostAccessibility(WindowHostSession session, AccessibilityCapability capability) {
        this.session = session;
        ui = session.runtime();
        this.capability = capability;
        capability.setHandler(this);
    }

    /// Makes an initial tree available to the first synchronous query.
    @Override public void onClientAttached() {
        if (subscription != null) return;
        subscription = ui.semanticsBus().subscribe(this::publish);
        if (ui.currentPhase() == CommitPhase.IDLE && ui.commitVersion() > 0) session.commit();
    }

    /// Retires the retained tree when the last client disconnects.
    @Override public void onClientDetached() {
        if (subscription != null) subscription.close();
        subscription = null;
    }

    /// Includes tombstones so cached providers can invalidate removed nodes.
    private void publish(SemanticTreePatch patch) {
        rootId = patch.rootId();
        var ids = new ArrayList<Long>();
        for (var item : patch.upserted()) ids.add(item.semanticId());
        ids.addAll(patch.removedIds());
        capability.notifyTreeUpdated(patch.commitVersion(), List.copyOf(ids), focusedNodeId());
    }

    /// Exposes only values already filtered by semantic projection.
    private @Nullable A11yNodeSnapshot snapshot(@Nullable SemanticNode n) {
        return snapshot(n, session.presentation());
    }

    /// Keeps the hit and its returned rectangle on one physical presentation.
    private @Nullable A11yNodeSnapshot snapshot(@Nullable SemanticNode n, PresentedVisualPose visual) {
        if (n == null) return null;
        @Nullable var hits = session.presentedHits(visual);
        var bounds = hits == null ? n.bounds() : ui.semanticsBus().visualBounds(n, hits, visual.pose());
        int flags = 0;
        for (var flag : SemanticFlag.values()) {
            if (n.hasFlag(flag)) flags |= toA11yFlag(flag).mask();
        }
        var customActions = n.customActions().isEmpty()
                ? java.util.List.<String>of()
                : n.customActions().stream().map(a -> a.label()).toList();
        return new A11yNodeSnapshot(n.semanticId(), toA11yRole(n.role()), n.name(),
                n.value(), bounds, flags, n.childIds(), n.valueMin(), n.valueMax(), n.valueNow(),
                n.description(), n.acceleratorKey(), customActions);
    }

    /// Maps a core {@link SemanticFlag} to its SPI {@link A11yFlag} peer without runtime name lookup.
    private static A11yFlag toA11yFlag(SemanticFlag flag) {
        return switch (flag) {
            case ENABLED -> A11yFlag.ENABLED;
            case FOCUSABLE -> A11yFlag.FOCUSABLE;
            case FOCUSED -> A11yFlag.FOCUSED;
            case PASSWORD -> A11yFlag.PASSWORD;
            case SENSITIVE -> A11yFlag.SENSITIVE;
            case MODAL -> A11yFlag.MODAL;
            case READ_ONLY -> A11yFlag.READ_ONLY;
            case CHECKED -> A11yFlag.CHECKED;
            case MIXED -> A11yFlag.MIXED;
            case SELECTED -> A11yFlag.SELECTED;
            case EXPANDED -> A11yFlag.EXPANDED;
        };
    }

    /// Maps a core {@link SemanticRole} to its SPI {@link A11yRole} peer without runtime name lookup.
    private static A11yRole toA11yRole(SemanticRole role) {
        return switch (role) {
            case WINDOW -> A11yRole.WINDOW;
            case GROUP -> A11yRole.GROUP;
            case REGION -> A11yRole.REGION;
            case BUTTON -> A11yRole.BUTTON;
            case LINK -> A11yRole.LINK;
            case TEXT -> A11yRole.TEXT;
            case TEXT_FIELD -> A11yRole.TEXT_FIELD;
            case SLIDER -> A11yRole.SLIDER;
            case LIST -> A11yRole.LIST;
            case LIST_ITEM -> A11yRole.LIST_ITEM;
            case DIALOG -> A11yRole.DIALOG;
            case LIVE_REGION -> A11yRole.LIVE_REGION;
            case CHECKBOX -> A11yRole.CHECKBOX;
            case SWITCH -> A11yRole.SWITCH;
            case RADIO -> A11yRole.RADIO;
            case RADIO_GROUP -> A11yRole.RADIO_GROUP;
            case PROGRESS_BAR -> A11yRole.PROGRESS_BAR;
            case TAB_LIST -> A11yRole.TAB_LIST;
            case TAB -> A11yRole.TAB;
            case TAB_PANEL -> A11yRole.TAB_PANEL;
            case COMBO_BOX -> A11yRole.COMBO_BOX;
            case MENU -> A11yRole.MENU;
            case MENU_ITEM -> A11yRole.MENU_ITEM;
            case GRID -> A11yRole.GRID;
            case GRID_CELL -> A11yRole.GRID_CELL;
            case TREE -> A11yRole.TREE;
            case TREE_ITEM -> A11yRole.TREE_ITEM;
            case TABLE -> A11yRole.TABLE;
            case COLUMN_HEADER -> A11yRole.COLUMN_HEADER;
            case ROW -> A11yRole.ROW;
            case CELL -> A11yRole.CELL;
            case SEPARATOR -> A11yRole.SEPARATOR;
            case TOOLTIP -> A11yRole.TOOLTIP;
            case STATUS -> A11yRole.STATUS;
            case ALERT -> A11yRole.ALERT;
            case MENU_BAR -> A11yRole.MENU_BAR;
            case IMAGE -> A11yRole.IMAGE;
            case TOOLBAR -> A11yRole.TOOLBAR;
        };
    }

    /// Current root.
    @Override public @Nullable A11yNodeSnapshot root() {
        return node(rootId);
    }

    /// Live semantic identity.
    @Override public @Nullable A11yNodeSnapshot node(long id) {
        return subscription == null ? null : snapshot(ui.semanticsBus().node(id));
    }

    /// Includes clipped regions and subparts in hit resolution.
    @Override public @Nullable A11yNodeSnapshot hitTest(float x, float y) {
        var visual = session.presentation();
        @Nullable var frame = session.presentedHits(visual);
        if (subscription == null || frame == null) return null;
        @Nullable var hit = frame.hitTest(x, y, PointerKind.MOUSE, visual.pose());
        if (hit == null || !hit.mountId().equals(hit.widget().mountId())) return null;
        return snapshot(ui.semanticsBus().node(hit.widget(), hit.partId()), visual);
    }

    /// Focus in the same revision as the published tree.
    @Override public @Nullable Long focusedNodeId() {
        if (subscription != null) {
            for (var node : ui.semanticsBus().nodes()) {
                if (node.hasFlag(SemanticFlag.FOCUSED)) return node.semanticId();
            }
        }
        return null;
    }

    /// Rechecks mount identity, modal blocking and action permissions in the bus.
    private boolean dispatch(long id, SemanticAction action, @Nullable Object argument) {
        if (subscription == null || ui.currentPhase() != CommitPhase.IDLE) return false;
        @Nullable var n = ui.semanticsBus().node(id);
        if (n == null) return false;
        var request = new SemanticActionRequest(id, n.mountId(), action, argument, CallerRole.LOCAL_AT);
        if (ui.semanticsBus().dispatch(request) != ActionDispatchStatus.EXECUTED) return false;
        session.commit();
        return true;
    }

    /// Invokes a button.
    @Override public boolean invokeDefaultAction(long id) {
        return dispatch(id, SemanticAction.CLICK, null);
    }

    /// Requests keyboard focus.
    @Override public boolean setFocus(long id) {
        return dispatch(id, SemanticAction.FOCUS, null);
    }

    /// Replaces editable text.
    @Override public boolean setTextValue(long id, String text) {
        return dispatch(id, SemanticAction.SET_TEXT, text);
    }

    /// Moves one slider thumb.
    @Override public boolean setNumericValue(long id, double value) {
        return Double.isFinite(value) && dispatch(id, SemanticAction.SET_VALUE, value);
    }

    /// Seeks a list and publishes its new slots before returning.
    @Override public boolean realizeVirtualItem(long id, int index) {
        return dispatch(id, SemanticAction.REALIZE_ITEM, index);
    }

    /// Retrieves an already realized row.
    @Override public @Nullable A11yNodeSnapshot virtualItem(long id, int index) {
        return subscription == null ? null : snapshot(ui.semanticsBus().virtualItem(id, index));
    }

    /// Disconnects before tree disposal.
    @Override public void close() {
        onClientDetached();
        capability.setHandler(null);
    }
}
