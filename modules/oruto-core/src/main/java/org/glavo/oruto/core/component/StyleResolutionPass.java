package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages style dirty queues, incremental inheritance, active transitions, and animation transaction scoping.
@NotNullByDefault
final class StyleResolutionPass {
    /// Origins of tree mutations awaiting publication; null shadows an unrelated ancestor mutation.
    private final Map<Widget, @Nullable AnimationTransaction> commitTransactions = new IdentityHashMap<>();
    /// Mounts awaiting style resolution.
    private final ArrayList<Widget> dirtyStyleNodes = new ArrayList<>();
    /// Active style transitions requiring per-frame sampling.
    private final Map<Widget, Boolean> animatingStyleNodes = new IdentityHashMap<>();
    /// Reusable parent-first scratch list.
    private final ArrayList<Widget> workScratch = new ArrayList<>();
    /// Distinguishes overlapping style invalidations.
    private long stylePass;
    /// Nodes considered in the most recent style resolution pass.
    int lastStyleResolvedNodes;
    /// Whether dormant style transitions still require sampling.
    boolean styleActive;
    /// Saved transition active flag restored if staging a new root fails.
    boolean previousStyleActive;

    /// Returns the current reactive mutation origin if it is an {@link AnimationTransaction}.
    static @Nullable AnimationTransaction activeTransaction() {
        return ReactiveContext.mutationCause() instanceof AnimationTransaction tx ? tx : null;
    }

    /// Computes the effective animation transaction policy from ancestors.
    static TransactionPolicy effectivePolicy(Widget node) {
        var result = TransactionPolicy.INHERIT;
        for (@Nullable Widget current = node; current != null; current = current.parent) {
            var policy = current.transactionPolicy();
            if (policy == TransactionPolicy.DISABLE_ALL) return policy;
            if (policy == TransactionPolicy.IGNORE_IMPLICIT) result = policy;
        }
        return result;
    }

    /// Finds the closest tagged mutation, applying all policy boundaries above {@code node}.
    @Nullable AnimationTransaction effectiveTransaction(Widget node) {
        return transactionFor(node, effectivePolicy(node));
    }

    /// Suppression crosses an implicit-motion boundary while transition specifications do not.
    @Nullable AnimationTransaction transactionFor(Widget node, TransactionPolicy policy) {
        if (policy == TransactionPolicy.DISABLE_ALL) return AnimationTransaction.DISABLED;
        if (commitTransactions.isEmpty()) return null;
        for (@Nullable Widget current = node; current != null; current = current.parent) {
            if (!commitTransactions.containsKey(current)) continue;
            @Nullable var tx = commitTransactions.get(current);
            return tx == null || tx.disablesAnimation() || policy == TransactionPolicy.INHERIT ? tx : null;
        }
        return null;
    }

    /// Applies a departure's original policy before detaching its ancestors.
    @Nullable AnimationTransaction transitionCause(Widget node, @Nullable AnimationTransaction cause) {
        var policy = effectivePolicy(node);
        if (cause == null || policy == TransactionPolicy.DISABLE_ALL) return transactionFor(node, policy);
        return cause.disablesAnimation() || policy == TransactionPolicy.INHERIT ? cause : null;
    }

    /// Records the transaction origin for a non-ticker mutation when outside resolution phases.
    void recordMutation(Widget node, int mask, boolean ticking, CommitPhase phase) {
        if (!ticking && phase != CommitPhase.STYLE_RESOLUTION && phase != CommitPhase.LAYOUT_AND_SNAP
                && mask != DirtyDomain.REACTIVE.mask()) {
            @Nullable var tx = activeTransaction();
            int mutations = DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask();
            if (tx != null || phase != CommitPhase.STRUCTURAL_RECONCILIATION && (mask & mutations) != 0) {
                commitTransactions.put(node, tx);
            }
        }
    }

    /// Enqueues a node once for style resolution.
    void enqueue(Widget node) {
        if (!node.queuedStyle) {
            node.queuedStyle = true;
            dirtyStyleNodes.add(node);
        }
    }

    /// Removes a disposed widget from transaction and animation tracking.
    void onDispose(Widget node) {
        commitTransactions.remove(node);
        animatingStyleNodes.remove(node);
    }

    /// Clears recorded mutation origins.
    void clearTransactions() {
        commitTransactions.clear();
    }

    /// Clears dirty style queue and updates active animation flag on publish.
    void publish() {
        commitTransactions.clear();
        dirtyStyleNodes.clear();
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Clears style queues and active animations on reset.
    void reset() {
        dirtyStyleNodes.clear();
        workScratch.clear();
        animatingStyleNodes.clear();
    }

    /// Restores a widget's style queue and animation entry during rollback.
    void restore(Widget node) {
        dirtyStyleNodes.add(node);
        @Nullable var resolver = node.property(Widget.RESOLVER);
        if (resolver != null && resolver.isAnimating()) animatingStyleNodes.put(node, true);
    }

    /// Resolves pending declarations and samples only active transitions.
    void resolveDirty(WidgetHost host, DirtyTracker dirty) {
        lastStyleResolvedNodes = 0;
        stylePass++;
        for (var node : dirtyStyleNodes) {
            node.queuedStyle = false;
            if (node.isMounted()) workScratch.add(node);
        }
        dirtyStyleNodes.clear();
        if (!animatingStyleNodes.isEmpty()) workScratch.addAll(animatingStyleNodes.keySet());
        workScratch.sort(Comparator.comparingInt(Widget::depth));
        for (var node : workScratch) resolveIncremental(host, dirty, node, false);
        workScratch.clear();
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Stops inheritance at unchanged local winners.
    private void resolveIncremental(WidgetHost host, DirtyTracker dirty, Widget node, boolean inherited) {
        if (!node.isMounted() || node.styleResolvedPass == stylePass) return;
        node.styleResolvedPass = stylePass;
        boolean existing = node.property(Widget.RESOLVER) != null;
        @Nullable EffectScope enclosing = host.callbackOwner();
        host.setCallbackOwner(node.mountScope);
        try {
            resolve(host, dirty, node);
        } catch (RuntimeException failure) {
            host.handle(node, failure);
            return;
        } finally {
            host.setCallbackOwner(enclosing);
        }
        @Nullable var resolver = node.property(Widget.RESOLVER);
        if (resolver == null ? inherited : !existing || resolver.inheritedChanged()) {
            for (var child : node.children) resolveIncremental(host, dirty, child, true);
        }
    }

    /// Binds styles lazily and propagates presented-value changes to the affected domains.
    void resolve(WidgetHost host, DirtyTracker dirty, Widget node) {
        node.styleResolvedPass = stylePass;
        lastStyleResolvedNodes++;
        @Nullable StyleResolver parent = node.parent == null ? null : node.parent.property(Widget.RESOLVER);
        @Nullable StyleResolver resolver = node.property(Widget.RESOLVER);
        if (resolver == null) {
            @Nullable StyleSheet sheet = node.property(Widget.SHEET);
            var defaults = node.defaultStyle();
            if (defaults == StyleSheet.EMPTY && sheet == null && parent == null
                    && !node.environment.containsLocal(StyleSheet.THEME)
                    && !node.environment.containsLocal(StyleSheet.FORCED_COLORS)) {
                dirty.syncOverlayRank(node);
                return;
            }
            resolver = new StyleResolver(sheet == null ? StyleSheet.EMPTY : sheet, node.mountScope(),
                    () -> host.markDirtyInternal(node, DirtyDomain.STYLE.mask()), defaults);
            node.store(Widget.RESOLVER, resolver);
        }
        // Rich text stores resolved span and decoration colors in its measured paragraph.
        @Nullable var ink = node instanceof RichTextWidget ? resolver.presented(StyleKey.FOREGROUND) : null;
        var policy = effectivePolicy(node);
        @Nullable var transaction = transactionFor(node, policy);
        // A lazily created resolver may belong to an already presented, previously unstyled widget.
        if (transaction != null && host.runtime().sceneProjector().lastNode(node) == null) transaction = null;
        int changes = resolver.resolve(node.environment, node.pseudoStateMask(), host.frameTime,
                host.compositionTimeNanos, parent,
                resolver.needsPartStates(node.environment) ? node::effectivePartPseudoStateMask : null,
                transaction, policy, !node.animationsEnabled());
        if (ink != null && (!ink.equals(resolver.presented(StyleKey.FOREGROUND))
                || resolver.inheritedChanged(StyleKey.FOREGROUND))) {
            changes |= DirtyDomain.LAYOUT.mask();
        }
        if (node instanceof BoxWidget && !node.children.isEmpty()) {
            var nextEnv = node.childEnvironment();
            var nextRadii = nextEnv.get(Environment.CONTAINER_CORNER_RADII);
            for (int i = 0, n = node.children.size(); i < n; i++) {
                var child = node.children.get(i);
                // Do not let a container's environment overwrite a projected portal subtree's logical context.
                if (child instanceof MovableContent mc && mc.logicalOwner() != null && mc.logicalOwner() != node) {
                    continue;
                }
                if (!Objects.equals(child.environment.get(Environment.CONTAINER_CORNER_RADII), nextRadii)) {
                    propagateContainerRadii(host, child, nextEnv);
                }
            }
        }
        host.markDirtyInternal(node, changes);
        dirty.syncOverlayRank(node);
        if (resolver.isAnimating()) animatingStyleNodes.put(node, true);
        else animatingStyleNodes.remove(node);
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Propagates updated container corner radii down descendants without dirtying hit tests.
    private static void propagateContainerRadii(WidgetHost host, Widget node, Environment env) {
        node.environment = env;
        host.markDirtyInternal(node, DirtyDomain.STYLE.mask() | DirtyDomain.PAINT.mask());
        if (!node.children.isEmpty()) {
            var inherited = node.childEnvironment();
            for (int i = 0, n = node.children.size(); i < n; i++) {
                var child = node.children.get(i);
                // Do not let a PortalTarget's container environment overwrite a projected subtree's logical context.
                if (child instanceof MovableContent mc && mc.logicalOwner() != null && mc.logicalOwner() != node) {
                    continue;
                }
                propagateContainerRadii(host, child, inherited);
            }
        }
    }
}
