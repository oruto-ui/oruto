package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.spi.ime.*;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Mirrors input context and projects only the realized portion of an opted-in tree.
@NotNullByDefault
final class WebInput implements ImeInputCapability, AccessibilityCapability {
    /// Surface whose input context is mirrored.
    private final WebSurface surface;
    /// Peers currently subscribed to accessibility updates.
    private final Set<Connection> subscribers = new HashSet<>();
    /// Application semantics bridge, if installed.
    private @Nullable AccessibilityBridgeHandler bridge;
    /// Destination for active composition events.
    private @Nullable Consumer<ImeEvent> listener;
    /// Whether an editor currently accepts input.
    private boolean active;
    /// Requested browser input mode.
    private ImeInputOptions options = ImeInputOptions.of(ImeInputMode.TEXT);
    /// Last known caret and target clause geometry.
    private @Nullable ImeAnchor anchor;
    /// Latest reported semantic commit version.
    private long version;

    /// Creates an inactive input context for one surface.
    WebInput(WebSurface surface) { this.surface = surface; }

    /// Replaces or removes the composition listener.
    @Override public void setListener(@Nullable Consumer<ImeEvent> listener) { this.listener = listener; }

    /// Announces the active editor and input mode to connected peers.
    @Override public void setActive(boolean active, ImeInputMode mode) {
        setActive(active, ImeInputOptions.of(mode));
    }

    /// Keeps the full configuration for peer replay.
    @Override public void setActive(boolean active, ImeInputOptions options) {
        this.active = active;
        this.options = options;
        broadcastEdit(state());
    }

    /// Publishes changed geometry while the editor is active.
    @Override public void updateAnchor(ImeAnchor next) {
        if (next.equals(anchor)) return;
        anchor = next;
        if (active) broadcastEdit(state());
    }

    /// Excludes observers from all input-context notifications.
    private void broadcastEdit(String message) {
        for (var peer : surface.viewers) if (peer.role() == WebMirrorRole.INTERACTIVE) peer.text(message);
    }

    /// Caret geometry excludes editor contents.
    private String state() {
        return Wire.message("ime_state", surface.id, "active", active, "mode", options.mode().name(),
                "multiline", options.multiline(), "autocorrect", options.autocorrect(), "autocapitalize", options.autocapitalize(),
                "orientation", anchor == null ? "HORIZONTAL" : anchor.orientation().name(),
                "caret", anchor == null ? null : Wire.rect(anchor.caretLogical()),
                "targetClause", anchor == null ? null : Wire.rect(anchor.targetClauseLogical()));
    }

    /// Restores the active input context for a newly connected peer.
    void replay(Connection peer) {
        if (active && peer.role() == WebMirrorRole.INTERACTIVE) peer.text(state());
    }

    /// Requests cancellation of browser composition.
    @Override public void cancelComposition() { broadcastEdit(Wire.message("ime_cancel", surface.id)); }

    /// Delivers composition updates for active editors, allowing only plain commits in password mode.
    private void edit(Wire m) {
        if (!active || listener == null) return;
        ImeEventKind kind = ImeEventKind.valueOf(m.text("kind", ""));
        String text = m.text("text", "");
        var clauses = new ArrayList<ImeCompositionClause>();
        if (m.fields().get("clauses") instanceof List<?> list) {
            for (@Nullable Object item : list) {
                if (item instanceof Map<?, ?> fields) {
                    Wire clause = new Wire(fields);
                    clauses.add(new ImeCompositionClause(clause.integer("startUtf16"), clause.integer("endUtf16"),
                            clause.flag("targetClause")));
                }
            }
        }
        if (options.mode() == ImeInputMode.PASSWORD && (kind != ImeEventKind.COMMIT || !clauses.isEmpty())) return;
        listener.accept(new ImeEvent(kind, text,
                m.number("replaceStartUtf16", -1).intValue(), m.number("replaceEndUtf16", -1).intValue(), clauses,
                m.number("selectionStartUtf16", text.length()).intValue(),
                m.number("selectionEndUtf16", text.length()).intValue()));
    }

    /// Transfers an active accessibility subscription to a replacement bridge.
    @Override public void setHandler(@Nullable AccessibilityBridgeHandler handler) {
        if (bridge == handler) return;
        if (bridge != null && !subscribers.isEmpty()) bridge.onClientDetached();
        bridge = handler;
        if (handler != null && !subscribers.isEmpty()) handler.onClientAttached();
    }

    /// Releases the bridge subscription when the last peer leaves.
    void detach(Connection peer) {
        if (subscribers.remove(peer) && subscribers.isEmpty() && bridge != null) bridge.onClientDetached();
    }

    /// Sends the realized tree only to subscribed peers.
    @Override public void notifyTreeUpdated(long version, @Unmodifiable List<Long> changes, @Nullable Long focus) {
        this.version = version;
        if (subscribers.isEmpty() || bridge == null) return;
        @Nullable String message = tree(bridge);
        if (message != null) subscribers.forEach(peer -> peer.text(message));
    }

    /// Encodes up to 4096 reachable nodes, omitting cycles and missing children.
    private @Nullable String tree(AccessibilityBridgeHandler handler) {
        @Nullable A11yNodeSnapshot root = handler.root();
        if (root == null) return null;
        var pending = new LinkedHashSet<Long>();
        var nodes = new ArrayList<Map<String, @Nullable Object>>();
        var seen = new HashSet<Long>();
        pending.add(root.id());
        while (!pending.isEmpty()) {
            long id = pending.removeFirst();
            if (!seen.add(id)) continue;
            @Nullable A11yNodeSnapshot n = handler.node(id);
            if (n == null) continue;
            var fields = new LinkedHashMap<String, @Nullable Object>();
            boolean redacted = (n.flags() & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0;
            fields.put("id", id);
            fields.put("name", n.name());
            fields.put("role", n.role().name());
            fields.put("value", redacted ? null : n.value());
            fields.put("flags", n.flags());
            fields.put("bounds", Wire.rect(n.logicalBounds()));
            fields.put("valueMin", n.valueMin());
            fields.put("valueMax", n.valueMax());
            fields.put("valueNow", redacted ? null : n.valueNow());
            var children = new ArrayList<Long>();
            for (Long child : n.childIds()) {
                if (seen.size() + pending.size() >= 4096) break;
                if (!seen.contains(child) && pending.add(child)) children.add(child);
            }
            fields.put("childIds", children);
            nodes.add(fields);
        }
        return Wire.message("a11y_tree", surface.id, "rootId", root.id(), "nodes", nodes,
                "commitVersion", version, "focusedNodeId", handler.focusedNodeId());
    }

    /// Routes composition and accessibility commands from one browser peer.
    void receive(Connection peer, Wire m) {
        switch (m.type()) {
            case "ime" -> edit(m);
            case "a11y_attach" -> {
                if (!subscribers.add(peer) || bridge == null) return;
                long before = version;
                if (subscribers.size() == 1) bridge.onClientAttached();
                if (before == version) {
                    @Nullable String message = tree(bridge);
                    if (message != null) peer.text(message);
                }
            }
            case "a11y_detach" -> detach(peer);
            case "a11y_action" -> {
                if (bridge == null || !subscribers.contains(peer)) return;
                long id = m.number("nodeId", 0).longValue();
                switch (m.text("action", "")) {
                    case "invoke" -> bridge.invokeDefaultAction(id);
                    case "focus" -> bridge.setFocus(id);
                    case "set_text" -> bridge.setTextValue(id, m.text("value", ""));
                    case "set_number" -> bridge.setNumericValue(id, m.number("value", 0).doubleValue());
                    case "realize_item" -> bridge.realizeVirtualItem(id, m.number("index", m.integer("value")).intValue());
                }
            }
        }
    }
}
