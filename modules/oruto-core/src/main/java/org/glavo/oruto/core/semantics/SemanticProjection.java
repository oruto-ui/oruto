package org.glavo.oruto.core.semantics;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.TextBlock;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Private links between a frozen semantic tree and its generation-checked action targets.
@NotNullByDefault
final class SemanticProjection {
    /// Identity is stable for the life of a widget, with generation checked separately.
    @NotNullByDefault
    record Target(Widget widget, @Nullable PartId part) {
        /// Application-defined widget equality must not alias two mounted targets.
        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Target t && widget == t.widget && part == t.part;
        }

        /// Hashes the same two identities used by equality.
        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(widget) + System.identityHashCode(part);
        }
    }

    /// Accessibility reading order.
    final @Unmodifiable List<SemanticNode> nodes;
    /// Forward and reverse action maps retained for this publication only.
    final @Unmodifiable Map<Long, Target> targets;
    /// Fast lookup by widget and part.
    final @Unmodifiable Map<Target, SemanticNode> byTarget;
    /// Compact delta prepared before publication.
    final SemanticTreePatch patch;
    /// Negative identifiers distinguish parts from positive widget identifiers.
    final long nextPart;

    /// Builds a new tree without modifying the accepted projection.
    SemanticProjection(HitTestSnapshot hits, @Nullable SemanticProjection previous, long nextPart) {
        var links = new LinkedHashMap<Long, Target>();
        var children = new HashMap<Long, List<Long>>();
        @Nullable HashSet<Long> scrolling = null;
        var parts = new HashMap<Target, Long>();
        long root = 0;
        for (var hit : hits.documentEntries()) {
            var widget = hit.widget();
            long id = widget.nodeId();
            var target = new Target(widget, hit.partId());
            @Nullable Widget parent = widget.parent();
            if (parent instanceof ScrollableViewport
                    || parent != null && scrolling != null && scrolling.contains(parent.nodeId())) {
                if (scrolling == null) scrolling = new HashSet<>();
                scrolling.add(id);
            }
            if (hit.partId() != null) {
                @Nullable SemanticNode old = previous == null ? null : previous.byTarget.get(target);
                id = old == null ? nextPart-- : old.semanticId();
                parts.put(target, id);
                parent = widget;
            }
            if (parent == null) root = id;
            else {
                @Nullable PartId group = hit.partId() == null ? null : widget.semanticParentPart(hit.partId());
                long parentId = group == null ? parent.nodeId()
                        : Objects.requireNonNull(parts.get(new Target(widget, group)), "Missing semantic parent part");
                if (id == parentId) throw new IllegalArgumentException("Self-parenting semantic part");
                children.computeIfAbsent(parentId, key -> new ArrayList<>()).add(id);
            }
            links.put(id, target);
        }
        this.nextPart = nextPart;
        var current = new LinkedHashMap<Target, SemanticNode>();
        var changed = new ArrayList<SemanticNode>();
        var removed = new ArrayList<Long>();
        var all = new ArrayList<SemanticNode>(links.size());
        int i = 0;
        for (var link : links.entrySet()) {
            long id = link.getKey();
            var target = link.getValue();
            var node = describe(id, hits, hits.documentEntries().get(i++), children.getOrDefault(id, List.of()),
                    scrolling != null && scrolling.contains(target.widget().nodeId()));
            @Nullable SemanticNode old = previous == null ? null : previous.byTarget.get(target);
            if (!node.equals(old)) changed.add(node);
            else node = Objects.requireNonNull(old);
            current.put(target, node);
            all.add(node);
        }
        if (previous != null) {
            for (var old : previous.nodes) {
                if (!links.containsKey(old.semanticId())) removed.add(old.semanticId());
            }
        }
        targets = Map.copyOf(links);
        byTarget = Map.copyOf(current);
        nodes = List.copyOf(all);
        patch = new SemanticTreePatch(hits.commitVersion(), root, changed, removed);
    }

    /// A target can be revealed through its closest enclosing scroll viewport.
    static @Nullable Widget viewport(Widget widget) {
        for (@Nullable Widget p = widget.parent(); p != null; p = p.parent()) {
            if (p instanceof ScrollableViewport) return p;
        }
        return null;
    }

    /// Derives accessible information without falling back to private content for names.
    private static SemanticNode describe(long id, HitTestSnapshot hits, HitTestEntry hit, List<Long> children,
                                         boolean scrollable) {
        Widget widget = hit.widget();
        @Nullable SubPart part = hit.partId() == null ? null : Objects.requireNonNull(hits.part(widget, hit.partId()));
        var actions = EnumSet.noneOf(SemanticAction.class);
        boolean password = widget instanceof TextInput input && input.passwordMode();
        boolean sensitive = widget.isSensitive();
        int flags = widget.semanticFlags(hit.partId()) & ~SemanticFlag.ENABLED.mask();
        if (!hit.disabled()) flags |= SemanticFlag.ENABLED.mask();
        if (password) flags |= SemanticFlag.PASSWORD.mask();
        if (sensitive) flags |= SemanticFlag.SENSITIVE.mask();
        if (hit.policy() == HitTestPolicy.MODAL_BARRIER) flags |= SemanticFlag.MODAL.mask();
        boolean focusable = part == null ? widget.isFocusable() : part.focusable();
        if (focusable) {
            flags |= SemanticFlag.FOCUSABLE.mask();
            actions.add(SemanticAction.FOCUS);
        }
        int states = part == null ? widget.pseudoStateMask()
                : ((Control<?, ?>) widget).partPseudoStateMask(part.id());
        if ((states & PseudoState.FOCUSED.mask()) != 0) flags |= SemanticFlag.FOCUSED.mask();
        if (scrollable) actions.add(SemanticAction.SCROLL_INTO_VIEW);
        SemanticRole role;
        String name = Objects.requireNonNullElse(widget.semanticName(), "");
        @Nullable String value = null;
        if (part != null) {
            name = part.accessibleName();
            role = part.role();
            if (role == SemanticRole.SLIDER) {
                actions.add(SemanticAction.INCREMENT);
                actions.add(SemanticAction.DECREMENT);
                actions.add(SemanticAction.SET_VALUE);
                if (!sensitive && part.valueNow() != null) value = part.valueNow().toString();
            }
        } else if (widget.semanticRole() != null) {
            role = Objects.requireNonNull(widget.semanticRole());
            if (!sensitive && widget.semanticValueNow() != null) value = widget.semanticValueNow().toString();
        } else if (widget instanceof Button button) {
            role = SemanticRole.BUTTON;
            if (name.isEmpty() && !sensitive) name = button.label();
            actions.add(SemanticAction.CLICK);
        } else if (widget instanceof TextInput input) {
            role = SemanticRole.TEXT_FIELD;
            if (!sensitive && !password) value = input.text();
            if (!input.isReadOnly()) actions.add(SemanticAction.SET_TEXT);
        } else if (widget instanceof TextBlock text) {
            role = SemanticRole.TEXT;
            if (!sensitive) {
                value = text.text();
                if (name.isEmpty()) name = value;
            }
            flags |= SemanticFlag.READ_ONLY.mask();
        } else if (widget instanceof VirtualListWidget<?>) {
            role = SemanticRole.LIST;
            actions.add(SemanticAction.REALIZE_ITEM);
        } else if (widget.parent() instanceof VirtualListWidget<?>) role = SemanticRole.LIST_ITEM;
        else if (hit.policy() == HitTestPolicy.MODAL_BARRIER) role = SemanticRole.DIALOG;
        else role = widget.parent() == null ? SemanticRole.WINDOW : SemanticRole.GROUP;
        if (widget instanceof Control<?, ?>) {
            switch (role) {
                case TEXT_FIELD -> {
                    if ((flags & SemanticFlag.READ_ONLY.mask()) == 0) actions.add(SemanticAction.SET_TEXT);
                }
                case BUTTON, CHECKBOX, RADIO, SWITCH, TAB, MENU, MENU_ITEM, COMBO_BOX, LIST_ITEM ->
                        actions.add(SemanticAction.CLICK);
                case SLIDER -> {
                    actions.add(SemanticAction.INCREMENT);
                    actions.add(SemanticAction.DECREMENT);
                    actions.add(SemanticAction.SET_VALUE);
                }
                default -> {}
            }
        }
        @Nullable String acceleratorKey = null;
        if (part == null) {
            var accels = widget.accelerators();
            if (!accels.isEmpty()) {
                int primaryMask = widget.environment().get(Environment.PRIMARY_MODIFIER_MASK);
                acceleratorKey = accels.getFirst().formatA11y(primaryMask);
            }
        }
        return new SemanticNode(id, widget.nodeId(), hit.mountId(), hit.partId(), role, name,
                part == null ? widget.testTag() : null, value, hit.worldBounds(), flags, actions, children,
                part == null ? widget.semanticValueMin() : part.valueMin(),
                part == null ? widget.semanticValueMax() : part.valueMax(),
                sensitive ? null : (part == null ? widget.semanticValueNow() : part.valueNow()),
                acceleratorKey);
    }
}
