package org.glavo.oruto.core.semantics;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextBlock;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Private links between a frozen semantic tree and its generation-checked action targets.
@NotNullByDefault
final class SemanticProjection {
    /// Mask of safe state flags absorbed from non-boundary descendants when not overridden by the merging node.
    private static final int MERGEABLE_STATE_FLAGS =
            SemanticFlag.CHECKED.mask()
                    | SemanticFlag.MIXED.mask()
                    | SemanticFlag.SELECTED.mask()
                    | SemanticFlag.EXPANDED.mask();
    /// Mask marking private content that must never be absorbed into an ancestor label or description.
    private static final int PRIVATE_FLAGS =
            SemanticFlag.PASSWORD.mask() | SemanticFlag.SENSITIVE.mask();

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

    /// Merged accessibility tree exposed by default to assistive technologies and standard queries.
    final @Unmodifiable List<SemanticNode> nodes;
    /// Unmerged raw structural semantic tree in document order.
    final @Unmodifiable List<SemanticNode> unmergedNodes;
    /// Forward action map for merged publication.
    final @Unmodifiable Map<Long, Target> targets;
    /// Fast lookup by widget and part in the merged tree.
    final @Unmodifiable Map<Target, SemanticNode> byTarget;
    /// Forward map for unmerged lookups.
    final @Unmodifiable Map<Long, Target> unmergedTargets;
    /// Fast lookup by widget and part in the unmerged tree.
    final @Unmodifiable Map<Target, SemanticNode> unmergedByTarget;
    /// Compact delta prepared against the preceding merged publication.
    final SemanticTreePatch patch;
    /// Negative identifiers distinguish parts from positive widget identifiers.
    final long nextPart;

    /// Builds raw and merged trees without modifying the accepted projection.
    SemanticProjection(HitTestSnapshot hits, @Nullable SemanticProjection previous, long nextPart) {
        var links = new LinkedHashMap<Long, Target>();
        var children = new HashMap<Long, List<Long>>();
        @Nullable HashSet<Long> scrolling = null;
        var parts = new HashMap<Target, Long>();
        long root = 0;
        boolean hasRoot = false;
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
                @Nullable SemanticNode old = previous == null ? null : previous.unmergedByTarget.get(target);
                id = old == null ? nextPart-- : old.semanticId();
                parts.put(target, id);
                parent = widget;
            }
            if (parent == null) {
                root = id;
                hasRoot = true;
            } else {
                @Nullable PartId group = hit.partId() == null ? null : widget.semanticParentPart(hit.partId());
                long parentId = group == null ? parent.nodeId()
                        : Objects.requireNonNull(parts.get(new Target(widget, group)), "Missing semantic parent part");
                if (id == parentId) throw new IllegalArgumentException("Self-parenting semantic part");
                children.computeIfAbsent(parentId, _ -> new ArrayList<>()).add(id);
            }
            links.put(id, target);
        }
        this.nextPart = nextPart;

        var rawById = new LinkedHashMap<Long, SemanticNode>(links.size());
        var rawByTarget = new LinkedHashMap<Target, SemanticNode>(links.size());
        var rawList = new ArrayList<SemanticNode>(links.size());
        int i = 0;
        for (var link : links.entrySet()) {
            long id = link.getKey();
            var target = link.getValue();
            var node = describe(id, hits, hits.documentEntries().get(i++), children.getOrDefault(id, List.of()),
                    scrolling != null && scrolling.contains(target.widget().nodeId()));
            @Nullable SemanticNode oldRaw = previous == null ? null : previous.unmergedByTarget.get(target);
            if (node.equals(oldRaw)) {
                node = Objects.requireNonNull(oldRaw);
            }
            rawById.put(id, node);
            rawByTarget.put(target, node);
            rawList.add(node);
        }
        this.unmergedTargets = Map.copyOf(links);
        this.unmergedByTarget = Map.copyOf(rawByTarget);
        this.unmergedNodes = List.copyOf(rawList);

        var mergedLinks = new LinkedHashMap<Long, Target>(links.size());
        var mergedCurrent = new LinkedHashMap<Target, SemanticNode>(links.size());
        var mergedList = new ArrayList<SemanticNode>(links.size());
        if (hasRoot && rawById.containsKey(root)) {
            emitMerged(root, rawById, links, mergedLinks, mergedCurrent, mergedList, previous, true);
        }

        var changed = new ArrayList<SemanticNode>();
        var removed = new ArrayList<Long>();
        for (var node : mergedList) {
            @Nullable SemanticNode old = previous == null ? null : previous.byTarget.get(mergedLinks.get(node.semanticId()));
            if (!node.equals(old)) changed.add(node);
        }
        if (previous != null) {
            for (var old : previous.nodes) {
                if (!mergedLinks.containsKey(old.semanticId())) removed.add(old.semanticId());
            }
        }
        this.targets = Map.copyOf(mergedLinks);
        this.byTarget = Map.copyOf(mergedCurrent);
        this.nodes = List.copyOf(mergedList);
        this.patch = new SemanticTreePatch(hits.commitVersion(), root, changed, removed);
    }

    /// Emits a node and its surviving descendants into the merged tree in pre-order reading order.
    private static boolean emitMerged(
            long id,
            Map<Long, SemanticNode> rawById,
            Map<Long, Target> rawLinks,
            Map<Long, Target> mergedLinks,
            Map<Target, SemanticNode> mergedByTarget,
            List<SemanticNode> mergedList,
            @Nullable SemanticProjection previous,
            boolean isRoot
    ) {
        SemanticNode raw = Objects.requireNonNull(rawById.get(id));
        Target target = Objects.requireNonNull(rawLinks.get(id));
        SemanticProperties props = target.part() == null
                ? target.widget().semanticProperties()
                : SemanticProperties.EMPTY;
        if (!isRoot && props.invisibleToUser()) {
            return false;
        }
        SemanticNode merged;
        var keptChildren = new ArrayList<Long>();
        if (props.mergePolicy() == SemanticMergePolicy.CLEAR_AND_SET) {
            merged = withChildren(raw, List.of());
            insertMergedNode(merged, target, mergedLinks, mergedByTarget, mergedList, previous);
            return true;
        }

        // Reserve pre-order slot before emitting child subtrees.
        int slotIndex = mergedList.size();
        mergedList.add(raw);
        mergedLinks.put(id, target);

        if (props.mergePolicy() == SemanticMergePolicy.MERGE_DESCENDANTS) {
            var nameParts = new ArrayList<String>();
            if (!raw.name().isEmpty()) nameParts.add(raw.name());
            var descParts = new ArrayList<String>();
            if (raw.description() != null && !raw.description().isEmpty()) descParts.add(raw.description());
            int[] mergedFlags = {raw.flags()};
            int overriddenFlags = props.extraFlags() | props.clearedFlags();
            boolean hostInteractive = hasInteractiveAction(raw.actions()) || !raw.customActions().isEmpty();
            boolean hostPrivate = (raw.flags() & PRIVATE_FLAGS) != 0;

            for (long childId : raw.childIds()) {
                absorbOrEmitChild(childId, rawById, rawLinks, mergedLinks, mergedByTarget, mergedList,
                        previous, keptChildren, nameParts, descParts, mergedFlags, overriddenFlags,
                        hostInteractive, hostPrivate);
            }
            String mergedName = hostPrivate ? raw.name() : joinDistinctAdjacent(nameParts);
            @Nullable String mergedDesc = hostPrivate ? null
                    : (descParts.isEmpty() ? null : joinDistinctAdjacent(descParts));
            merged = new SemanticNode(
                    raw.semanticId(), raw.widgetNodeId(), raw.mountId(), raw.partId(),
                    raw.role(), mergedName, raw.testTag(), raw.value(), raw.bounds(),
                    mergedFlags[0], raw.actions(), keptChildren,
                    raw.valueMin(), raw.valueMax(), raw.valueNow(),
                    raw.acceleratorKey(), mergedDesc, raw.customActions());
        } else {
            for (long childId : raw.childIds()) {
                if (emitMerged(childId, rawById, rawLinks, mergedLinks, mergedByTarget, mergedList, previous, false)) {
                    keptChildren.add(childId);
                }
            }
            merged = keptChildren.equals(raw.childIds()) ? raw : withChildren(raw, keptChildren);
        }

        @Nullable SemanticNode old = previous == null ? null : previous.byTarget.get(target);
        if (merged.equals(old)) merged = Objects.requireNonNull(old);
        mergedList.set(slotIndex, merged);
        mergedByTarget.put(target, merged);
        return true;
    }

    /// Either preserves a boundary descendant as a direct child or absorbs its non-private metadata.
    private static void absorbOrEmitChild(
            long childId,
            Map<Long, SemanticNode> rawById,
            Map<Long, Target> rawLinks,
            Map<Long, Target> mergedLinks,
            Map<Target, SemanticNode> mergedByTarget,
            List<SemanticNode> mergedList,
            @Nullable SemanticProjection previous,
            List<Long> keptChildren,
            List<String> nameParts,
            List<String> descParts,
            int[] mergedFlags,
            int overriddenFlags,
            boolean hostInteractive,
            boolean privateAncestor
    ) {
        SemanticNode child = Objects.requireNonNull(rawById.get(childId));
        Target childTarget = Objects.requireNonNull(rawLinks.get(childId));
        SemanticProperties childProps = childTarget.part() == null
                ? childTarget.widget().semanticProperties()
                : SemanticProperties.EMPTY;
        if (childProps.invisibleToUser()) {
            return;
        }
        if (isSemanticBoundary(child, childTarget, childProps)) {
            if (emitMerged(childId, rawById, rawLinks, mergedLinks, mergedByTarget, mergedList, previous, false)) {
                keptChildren.add(childId);
            }
            return;
        }
        boolean isPrivate = privateAncestor || (child.flags() & PRIVATE_FLAGS) != 0;
        if (!isPrivate) {
            if (!child.name().isEmpty()) {
                appendDistinctAdjacent(nameParts, child.name());
            } else if (child.value() != null && !child.value().isEmpty()) {
                appendDistinctAdjacent(nameParts, child.value());
            }
            if (child.description() != null && !child.description().isEmpty()) {
                appendDistinctAdjacent(descParts, child.description());
            }
        }
        int safeFlags = child.flags() & MERGEABLE_STATE_FLAGS & ~overriddenFlags;
        mergedFlags[0] |= safeFlags;
        if (!hostInteractive && (child.flags() & SemanticFlag.READ_ONLY.mask()) != 0
                && (overriddenFlags & SemanticFlag.READ_ONLY.mask()) == 0) {
            mergedFlags[0] |= SemanticFlag.READ_ONLY.mask();
        }
        for (long grandChildId : child.childIds()) {
            absorbOrEmitChild(grandChildId, rawById, rawLinks, mergedLinks, mergedByTarget, mergedList,
                    previous, keptChildren, nameParts, descParts, mergedFlags, overriddenFlags,
                    hostInteractive, isPrivate);
        }
    }

    /// Inserts a leaf node into the merged tables reusing the previous instance when unchanged.
    private static void insertMergedNode(
            SemanticNode node,
            Target target,
            Map<Long, Target> mergedLinks,
            Map<Target, SemanticNode> mergedByTarget,
            List<SemanticNode> mergedList,
            @Nullable SemanticProjection previous
    ) {
        @Nullable SemanticNode old = previous == null ? null : previous.byTarget.get(target);
        SemanticNode stable = node.equals(old) ? Objects.requireNonNull(old) : node;
        mergedLinks.put(stable.semanticId(), target);
        mergedByTarget.put(target, stable);
        mergedList.add(stable);
    }

    /// Reports whether {@code node} must remain a distinct child of a merging ancestor.
    private static boolean isSemanticBoundary(SemanticNode node, Target target, SemanticProperties props) {
        if (target.part() != null) return true;
        if ((node.flags() & SemanticFlag.FOCUSABLE.mask()) != 0) return true;
        if (props.mergePolicy() != SemanticMergePolicy.NONE) return true;
        Widget widget = target.widget();
        if ((widget instanceof Control<?, ?> && widget.hitTestPolicy() != HitTestPolicy.PASSTHROUGH)
                || widget instanceof ScrollableViewport) return true;
        if (node.role() == SemanticRole.DIALOG || (node.flags() & SemanticFlag.MODAL.mask()) != 0) return true;
        return hasInteractiveAction(node.actions()) || !node.customActions().isEmpty();
    }

    /// Reports whether {@code actions} contains any user-facing interactive action.
    private static boolean hasInteractiveAction(java.util.Set<SemanticAction> actions) {
        for (SemanticAction action : actions) {
            if (SemanticProperties.isInteractiveAction(action)) return true;
        }
        return false;
    }

    /// Appends {@code segment} unless it matches the immediately preceding segment.
    private static void appendDistinctAdjacent(List<String> out, String segment) {
        if (out.isEmpty() || !out.getLast().equals(segment)) {
            out.add(segment);
        }
    }

    /// Joins collected label or description segments with {@code ", "}.
    private static String joinDistinctAdjacent(List<String> parts) {
        if (parts.isEmpty()) return "";
        if (parts.size() == 1) return parts.getFirst();
        return String.join(", ", parts);
    }

    /// Returns a copy of {@code node} with replaced child IDs.
    private static SemanticNode withChildren(SemanticNode node, List<Long> childIds) {
        return new SemanticNode(
                node.semanticId(), node.widgetNodeId(), node.mountId(), node.partId(),
                node.role(), node.name(), node.testTag(), node.value(), node.bounds(),
                node.flags(), node.actions(), childIds,
                node.valueMin(), node.valueMax(), node.valueNow(),
                node.acceleratorKey(), node.description(), node.customActions());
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
        SemanticProperties props = part == null ? widget.semanticProperties() : SemanticProperties.EMPTY;
        var actions = EnumSet.noneOf(SemanticAction.class);
        boolean password = widget instanceof TextInput input && input.passwordMode();
        boolean sensitive = widget.isSensitive();
        int flags = widget.semanticFlags(hit.partId());
        if (part == null) {
            flags = props.applyFlags(flags);
        }
        flags &= ~SemanticFlag.ENABLED.mask();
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
        } else {
            // Resolve intrinsic widget defaults independently so explicit role overrides preserve text, value, and actions.
            SemanticRole defaultRole;
            if (widget instanceof Button button) {
                defaultRole = SemanticRole.BUTTON;
                if (name.isEmpty() && !sensitive) name = button.label();
                actions.add(SemanticAction.CLICK);
            } else if (widget instanceof TextInput input) {
                defaultRole = SemanticRole.TEXT_FIELD;
                if (!sensitive && !password) value = input.text();
                if (!input.isReadOnly()) actions.add(SemanticAction.SET_TEXT);
            } else if (widget instanceof TextBlock text) {
                defaultRole = SemanticRole.TEXT;
                if (!sensitive) {
                    value = text.text();
                    if (name.isEmpty()) name = value;
                }
                flags |= SemanticFlag.READ_ONLY.mask();
            } else if (widget instanceof VirtualSemanticsHost) {
                defaultRole = SemanticRole.LIST;
                actions.add(SemanticAction.REALIZE_ITEM);
            } else if (widget.parent() instanceof VirtualSemanticsHost) {
                defaultRole = SemanticRole.LIST_ITEM;
            } else if (hit.policy() == HitTestPolicy.MODAL_BARRIER) {
                defaultRole = SemanticRole.DIALOG;
            } else {
                defaultRole = widget.parent() == null ? SemanticRole.WINDOW : SemanticRole.GROUP;
            }
            if (!sensitive && value == null && widget.semanticValueNow() != null) {
                value = widget.semanticValueNow().toString();
            }
            if (props.role() != null) {
                role = Objects.requireNonNull(props.role());
            } else if (widget.semanticRole() != null) {
                role = Objects.requireNonNull(widget.semanticRole());
            } else {
                role = defaultRole;
            }
        }
        if (widget instanceof Control<?, ?>) {
            switch (role) {
                case TEXT_FIELD -> {
                    if ((flags & SemanticFlag.READ_ONLY.mask()) == 0) actions.add(SemanticAction.SET_TEXT);
                }
                case BUTTON, LINK, CHECKBOX, RADIO, SWITCH, TAB, MENU, MENU_ITEM, COMBO_BOX, LIST_ITEM ->
                        actions.add(SemanticAction.CLICK);
                case SLIDER -> {
                    actions.add(SemanticAction.INCREMENT);
                    actions.add(SemanticAction.DECREMENT);
                    actions.add(SemanticAction.SET_VALUE);
                }
                default -> {}
            }
        }
        @Unmodifiable List<SemanticCustomAction> customActions = List.of();
        if (part == null) {
            actions.addAll(props.actions().keySet());
            actions.removeAll(props.clearedActions());
            customActions = props.enabledCustomActions();
            if (!customActions.isEmpty()) {
                actions.add(SemanticAction.CUSTOM);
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
        @Nullable String description = (part == null && !password && !sensitive) ? props.description() : null;
        return new SemanticNode(id, widget.nodeId(), hit.mountId(), hit.partId(), role, name,
                part == null ? widget.testTag() : null, value, hit.worldBounds(), flags, actions, children,
                part == null ? widget.semanticValueMin() : part.valueMin(),
                part == null ? widget.semanticValueMax() : part.valueMax(),
                sensitive ? null : (part == null ? widget.semanticValueNow() : part.valueNow()),
                acceleratorKey, description, customActions);
    }
}
