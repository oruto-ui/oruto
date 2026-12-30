package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reactive, type-safe navigation route stack supporting Java 25 sealed route hierarchies.
@NotNullByDefault
public final class NavigationPath<R> {
    /// Direction of the most recent stack mutation for transition choreography.
    @NotNullByDefault
    public enum NavigationDirection {
        /// A new destination was pushed onto the stack.
        PUSH,
        /// One or more destinations were popped from the stack.
        POP,
        /// The top destination or entire stack was replaced without growing depth.
        REPLACE
    }

    /// Backing immutable snapshot signal of route entries from bottom to top.
    private final Signal<@Unmodifiable List<R>> entries;
    /// Derived top entry signal (`null` when empty).
    private final ReadableSignal<@Nullable R> top;
    /// Derived entry count signal.
    private final IntSignal depth;
    /// Derived back-navigation availability signal.
    private final BooleanSignal canPop;
    /// Direction of the most recent stack mutation.
    private NavigationDirection lastDirection = NavigationDirection.REPLACE;

    /// Initializes the stack with a validated immutable snapshot.
    private NavigationPath(List<R> initial) {
        var copy = validateAndCopy(initial);
        entries = Signal.of(copy);
        top = Signal.computed(() -> {
            var list = entries.get();
            return list.isEmpty() ? null : list.getLast();
        });
        depth = Signal.ofInt(copy.size());
        canPop = Signal.ofBoolean(!copy.isEmpty());
    }

    /// Copies a list while rejecting null route elements.
    private static <R> @Unmodifiable List<R> validateAndCopy(List<R> source) {
        Objects.requireNonNull(source, "routes");
        if (source.isEmpty()) return List.of();
        var copy = new ArrayList<R>(source.size());
        for (var route : source) {
            copy.add(Objects.requireNonNull(route, "route"));
        }
        return List.copyOf(copy);
    }

    /// Creates an empty navigation path positioned at the root view.
    public static <R> NavigationPath<R> empty() {
        return new NavigationPath<>(List.of());
    }

    /// Creates a navigation path initialized with {@code initial} entries (bottom to top).
    public static <R> NavigationPath<R> of(List<R> initial) {
        return new NavigationPath<>(initial);
    }

    /// Creates a navigation path initialized with {@code initial} entries (bottom to top).
    @SafeVarargs
    public static <R> NavigationPath<R> of(R... initial) {
        return new NavigationPath<>(List.of(initial));
    }

    /// Commits a new immutable snapshot and records the transition direction.
    private void commit(@Unmodifiable List<R> next, NavigationDirection direction) {
        lastDirection = direction;
        depth.set(next.size());
        canPop.set(!next.isEmpty());
        entries.set(next);
    }

    /// Pushes {@code route} onto the top of the stack.
    public void push(R route) {
        Objects.requireNonNull(route, "route");
        var current = entries.peek();
        var copy = new ArrayList<R>(current.size() + 1);
        copy.addAll(current);
        copy.add(route);
        commit(List.copyOf(copy), NavigationDirection.PUSH);
    }

    /// Pops the top route if present, returning {@code true} when an entry was removed.
    public boolean pop() {
        return pop(1) > 0;
    }

    /// Pops up to {@code count} routes from the top, returning the actual number removed.
    public int pop(int count) {
        if (count < 0) throw new IllegalArgumentException("count must be >= 0: " + count);
        var current = entries.peek();
        int removed = Math.min(count, current.size());
        if (removed == 0) return 0;
        commit(List.copyOf(current.subList(0, current.size() - removed)), NavigationDirection.POP);
        return removed;
    }

    /// Clears all pushed routes back to the root view, returning the number removed.
    public int popToRoot() {
        var current = entries.peek();
        int removed = current.size();
        if (removed == 0) return 0;
        commit(List.of(), NavigationDirection.POP);
        return removed;
    }

    /// Replaces the top route, or pushes {@code route} when the stack is empty.
    public void replaceTop(R route) {
        Objects.requireNonNull(route, "route");
        var current = entries.peek();
        var copy = new ArrayList<R>(Math.max(1, current.size()));
        if (!current.isEmpty()) {
            copy.addAll(current.subList(0, current.size() - 1));
        }
        copy.add(route);
        commit(List.copyOf(copy), NavigationDirection.REPLACE);
    }

    /// Atomically replaces the entire stack (e.g., for deep linking or browser {@code popstate}).
    public void replaceAll(List<R> routes) {
        var next = validateAndCopy(routes);
        if (next.equals(entries.peek())) return;
        commit(next, NavigationDirection.REPLACE);
    }

    /// Pops routes from the top while {@code predicate} matches.
    public boolean popWhile(Predicate<R> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        var current = entries.peek();
        int end = current.size();
        while (end > 0 && predicate.test(current.get(end - 1))) {
            end--;
        }
        if (end == current.size()) return false;
        commit(end == 0 ? List.of() : List.copyOf(current.subList(0, end)), NavigationDirection.POP);
        return true;
    }

    /// Reactive signal emitting immutable snapshots of all stack entries (bottom to top).
    public ReadableSignal<@Unmodifiable List<R>> entriesSignal() {
        return entries;
    }

    /// Reactive signal emitting the current top route, or {@code null} at the root view.
    public ReadableSignal<@Nullable R> topSignal() {
        return top;
    }

    /// Reactive signal emitting the number of pushed routes.
    public ReadableIntSignal depthSignal() {
        return depth;
    }

    /// Reactive signal reporting whether at least one route can be popped.
    public ReadableBooleanSignal canPopSignal() {
        return canPop;
    }

    /// Immediate non-subscribing snapshot of stack entries.
    public @Unmodifiable List<R> entries() {
        return entries.peek();
    }

    /// Immediate non-subscribing top route, or {@code null} at root.
    public @Nullable R top() {
        var current = entries.peek();
        return current.isEmpty() ? null : current.getLast();
    }

    /// Immediate non-subscribing stack depth.
    public int depth() {
        return entries.peek().size();
    }

    /// Immediate non-subscribing check for whether the stack is non-empty.
    public boolean canPop() {
        return !entries.peek().isEmpty();
    }

    /// Immediate non-subscribing check for whether the stack has no pushed routes.
    public boolean isEmpty() {
        return entries.peek().isEmpty();
    }

    /// Reports the direction of the most recent mutation.
    public NavigationDirection lastDirection() {
        return lastDirection;
    }
}
