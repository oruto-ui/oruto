package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.StateOwner;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.KeyedEachWidget;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.PropertyKey;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Mount identity, branch lifetime and context retention through the public UI runtime.
@NotNullByDefault
final class LifecycleTest {
    /// Test component whose leaf output records item, index and persistent state together.
    @NotNullByDefault
    private static final class Probe extends Component {
        /// Live binding supplied by the parent.
        private final Supplier<String> label;
        /// Each entry represents one call to build.
        final List<BuildContext> builds = new ArrayList<>();
        /// Leaf updates in observation order.
        final List<String> values = new ArrayList<>();
        /// Count of released bindings.
        int disposals;

        /// Allocates a fresh state identity.
        Probe(Supplier<String> label) {
            this(new StateOwner(), label);
        }

        /// Attaches to an existing state identity.
        Probe(StateOwner owner, Supplier<String> label) {
            super(owner);
            this.label = label;
        }

        /// Retrieves the state initialized during build.
        IntSignal counter() {
            return stateOwner().intState("counter", -1);
        }

        /// Installs a single live leaf and a lifetime observer.
        @Override
        protected Widget build(BuildContext cx) {
            builds.add(cx);
            var count = cx.intState("counter", 0);
            cx.scope().onDispose(() -> disposals++);
            cx.scope().effect(() -> values.add(label.get() + "/" + count.get()));
            return new ContainerWidget();
        }
    }

    /// Rebinding invalidates old callbacks, while a compatible owner preserves keyed state.
    @Test
    void buildOnceAndCompatibleRemount() {
        try (var ui = new UIRuntime()) {
            var first = new Probe(() -> "first");
            ui.mount(first);
            ui.commitFrame(0);
            var original = first.builds.getFirst();
            var id = first.mountId();
            var count = first.counter();
            var task = original.latestTaskSlot().start();
            ui.runEventBatch(() -> {
                count.inc();
                count.inc();
            });
            ui.commitFrame(1);
            assertEquals(List.of("first/0", "first/2"), first.values);
            assertEquals(1, first.builds.size());
            assertEquals(id, first.mountId());
            ui.unmount();
            ui.commitFrame(2);
            assertFalse(original.mountGuard().isAlive());
            assertTrue(original.scope().isDisposed());
            assertTrue(task.cancellationToken().isCancelled());
            assertEquals(1, first.disposals);
            ui.mount(first);
            ui.commitFrame(3);
            assertEquals(id.id(), first.mountId().id());
            assertTrue(first.mountId().generation() > id.generation());
            assertEquals(2, first.builds.size());
            assertFalse(original.mountGuard().isAlive());
            assertSame(count, first.counter());
            ui.unmount();
            ui.commitFrame(4);
            var replacement = new Probe(first.stateOwner(), () -> "replacement");
            ui.mount(replacement);
            ui.commitFrame(5);
            assertNotEquals(first.nodeId(), replacement.nodeId());
            assertSame(count, replacement.counter());
            ui.runEventBatch(count::inc);
            ui.commitFrame(6);
            assertEquals(List.of("replacement/2", "replacement/3"), replacement.values);
            assertEquals(List.of("first/0", "first/2", "first/2"), first.values);
        }
    }

    /// Logical identity is independent of the displayed label.
    @NotNullByDefault
    private record Item(int key, String label) {}

    /// Reordering and replacing the same key produces one coherent binding refresh without remount.
    @Test
    void keyedRowsRetainMountAndUpdateBothInputs() {
        var a = new Item(1, "a");
        var b = new Item(2, "b");
        var c = new Item(3, "c");
        Signal<@Unmodifiable List<Item>> items = Signal.of(List.of(a, b, c));
        var rows = KeyedEachWidget.of(items, Item::key,
                (item, index) -> new Probe(() -> item.get().label() + ":" + index.get()));
        try (var ui = new UIRuntime()) {
            ui.mount(rows);
            ui.commitFrame(0);
            var retained = (Probe) rows.children().getFirst();
            var removed = (Probe) rows.children().get(1);
            var moved = (Probe) rows.children().getLast();
            var id = retained.mountId();
            var scope = retained.mountScope();
            var counter = retained.counter();
            ui.runEventBatch(counter::inc);
            ui.commitFrame(1);
            ui.runEventBatch(() -> items.set(List.of(c, new Item(1, "renamed"), new Item(4, "new"))));
            ui.commitFrame(2);
            assertSame(moved, rows.children().getFirst());
            assertSame(retained, rows.children().get(1));
            assertSame(scope, retained.mountScope());
            assertEquals(id, retained.mountId());
            assertEquals(1, retained.builds.size());
            assertSame(counter, retained.counter());
            assertEquals(List.of("a:0/0", "a:0/1", "renamed:1/1"), retained.values);
            assertEquals(List.of("c:2/0", "c:0/0"), moved.values);
            assertEquals(List.of("new:2/0"), ((Probe) rows.children().getLast()).values);
            assertEquals(1, removed.disposals);
            assertFalse(removed.builds.getFirst().mountGuard().isAlive());
            ui.runEventBatch(removed.counter()::inc);
            ui.commitFrame(3);
            assertEquals(List.of("b:1/0"), removed.values);
            ui.runEventBatch(() -> items.set(List.of(b)));
            ui.commitFrame(4);
            assertEquals(1, retained.disposals);
            assertNotSame(removed, rows.children().getFirst());
            assertEquals(List.of("b:0/0"), ((Probe) rows.children().getFirst()).values);
        }
    }

    /// Hiding a branch disconnects both the selector and all descendant bindings.
    @Test
    void conditionalAndSwitchReleaseOldBranches() {
        var visible = Signal.ofBoolean(false);
        var selection = Signal.of("one");
        var source = Signal.ofInt(1);
        var branches = new ArrayList<Probe>();
        var show = ShowWidget.when(visible, () -> SwitchWidget.of(selection, key -> {
            var child = new Probe(() -> key + ":" + source.get());
            branches.add(child);
            return child;
        }));
        try (var ui = new UIRuntime()) {
            ui.mount(show);
            ui.commitFrame(0);
            assertTrue(branches.isEmpty());
            ui.runEventBatch(visible::toggle);
            ui.commitFrame(1);
            var first = branches.getFirst();
            ui.runEventBatch(() -> selection.set("two"));
            ui.commitFrame(2);
            assertEquals(1, first.disposals);
            assertEquals(2, branches.size());
            assertEquals(List.of("two:1/0"), branches.getLast().values);
            ui.runEventBatch(visible::toggle);
            ui.commitFrame(3);
            assertEquals(1, branches.getLast().disposals);
            assertTrue(show.children().isEmpty());
            ui.runEventBatch(() -> {
                source.inc();
                selection.set("three");
            });
            ui.commitFrame(4);
            assertEquals(2, branches.size());
            assertEquals(List.of("one:1/0"), first.values);
            assertEquals(List.of("two:1/0"), branches.getLast().values);
            ui.runEventBatch(visible::toggle);
            ui.commitFrame(5);
            assertEquals(List.of("three:2/0"), branches.getLast().values);
        }
    }

    /// The moved child outlives its old parent and is eventually disposed by its new host.
    @Test
    void movableContentKeepsLiveBindings() {
        var child = new Probe(() -> "live");
        var movable = new MovableContent(child);
        var left = new ContainerWidget().children(movable);
        var right = new ContainerWidget();
        var root = new ContainerWidget().children(left, right);
        try (var ui = new UIRuntime()) {
            ui.mount(root);
            ui.commitFrame(0);
            var guard = child.mountGuard();
            var id = child.mountId();
            var owner = child.stateOwner();
            var scope = child.mountScope();
            var count = child.counter();
            ui.runEventBatch(() -> {
                count.inc();
                movable.moveTo(right);
            });
            assertSame(left, movable.parent());
            ui.commitFrame(1);
            assertTrue(left.children().isEmpty());
            assertSame(right, movable.parent());
            assertSame(movable, right.children().getFirst());
            ui.runEventBatch(() -> root.children(right));
            ui.commitFrame(2);
            assertFalse(left.isMounted());
            assertTrue(guard.isAlive());
            assertSame(scope, child.mountScope());
            assertSame(owner, child.stateOwner());
            assertSame(count, child.counter());
            assertEquals(id, child.mountId());
            assertEquals(1, child.builds.size());
            ui.runEventBatch(count::inc);
            ui.commitFrame(3);
            assertEquals(List.of("live/0", "live/1", "live/2"), child.values);
            assertEquals(0, child.disposals);
        }
        assertEquals(1, child.disposals);
    }

    /// A detached surface overlays only device properties on the retained logical owner.
    @Test
    void retainedEnvironmentAndHostOverrides() {
        var theme = EnvironmentKey.of(() -> "default");
        var other = EnvironmentKey.of(() -> "default");
        var logical = Environment.empty().with(theme, "dark").with(Environment.LOCALE, Locale.JAPAN)
                .with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL)
                .with(Environment.TEXT_DIRECTION, TextDirection.LTR)
                .with(Environment.RENDER_SCALE, 1.5f);
        var host = Environment.empty().with(theme, "light").with(Environment.LOCALE, Locale.US)
                .with(Environment.RENDER_SCALE, 2f);
        var popup = Environment.mergeSurfaceOverrides(logical, host);
        assertEquals(2f, popup.get(Environment.RENDER_SCALE));
        assertEquals(1.5f, logical.get(Environment.RENDER_SCALE));
        assertEquals(Locale.JAPAN, popup.get(Environment.LOCALE));
        assertEquals("dark", popup.get(theme));
        assertTrue(popup.containsLocal(theme));
        assertFalse(popup.containsLocal(other));
        assertEquals("default", popup.get(other));
        var overrides = Environment.empty().with(Environment.LOCALE, Locale.KOREA)
                .with(Environment.REDUCED_MOTION, true);
        var child = new Probe(() -> "child");
        var sibling = new Probe(() -> "sibling");
        try (var ui = new UIRuntime()) {
            ui.mount(new ContainerWidget().children(new EnvironmentProvider(overrides, child), sibling), popup);
            ui.commitFrame(0);
            var cx = child.builds.getFirst();
            Supplier<Locale> delayed = () -> cx.environment().get(Environment.LOCALE);
            assertSame(cx.environment(), child.environment());
            assertEquals(Locale.KOREA, delayed.get());
            assertTrue(cx.environment().get(Environment.REDUCED_MOTION));
            assertEquals(2f, cx.environment().get(Environment.RENDER_SCALE));
            assertEquals(WritingMode.VERTICAL_RL, cx.environment().get(Environment.WRITING_MODE));
            assertEquals(TextDirection.LTR, cx.environment().get(Environment.TEXT_DIRECTION));
            assertEquals(Locale.JAPAN, sibling.environment().get(Environment.LOCALE));
            assertFalse(sibling.environment().get(Environment.REDUCED_MOTION));
            ui.unmount();
            ui.commitFrame(1);
            assertFalse(cx.mountGuard().isAlive());
            assertEquals(Locale.KOREA, delayed.get());
        }
    }

    /// Sparse extension slots remain independent through growth and removal.
    @Test
    void typedPropertySlots() {
        var node = new ContainerWidget();
        var keys = new ArrayList<PropertyKey<Integer>>();
        for (int i = 0; i < 20; i++) {
            var key = new PropertyKey<Integer>();
            keys.add(key);
            assertNull(node.property(key));
            node.setProperty(key, i);
        }
        node.setProperty(keys.get(3), null);
        var label = new PropertyKey<String>();
        node.setProperty(label, "label");
        assertNull(node.property(keys.get(3)));
        assertEquals("label", node.property(label));
        for (int i = 0; i < keys.size(); i++) {
            if (i != 3) assertEquals(i, node.property(keys.get(i)));
        }
    }
}
