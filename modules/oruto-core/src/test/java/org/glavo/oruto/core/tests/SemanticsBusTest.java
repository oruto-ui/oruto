package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.CallerRole;
import org.glavo.oruto.core.semantics.CommandId;
import org.glavo.oruto.core.semantics.CommandRegistry;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionRequest;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.semantics.SemanticTreePatch;
import org.glavo.oruto.spi.a11y.A11yRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Public semantic discovery, transactional patches and execution-time revalidation.
@NotNullByDefault
final class SemanticsBusTest {
    /// Every role published by the semantic bus can cross the host accessibility bridge.
    @Test
    void allRolesHaveAccessibilityPeers() {
        for (var role : SemanticRole.values()) assertEquals(role.name(), A11yRole.valueOf(role.name()).name());
    }

    /// Starts with a configured surface and no subscribers.
    private static UIRuntime runtime() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(120, 80), 1, Color.WHITE);
        return ui;
    }

    /// Non-subscribed frames do no semantic work. Subscriptions start with a complete snapshot.
    @Test
    void coldStartAndDeltas() {
        try (var ui = runtime()) {
            var bus = ui.semanticsBus();
            var leaf = new ContainerWidget().testTag("leaf");
            var root = new ContainerWidget().children(leaf);
            ui.mount(root);
            ui.commitFrame(1);
            assertFalse(bus.isSubscribed());
            assertEquals(0, bus.projectionCount());
            assertTrue(bus.nodes().isEmpty());
            var patches = new ArrayList<SemanticTreePatch>();
            var subscription = bus.subscribe(patches::add);
            ui.commitFrame(2);
            assertEquals(2, patches.getFirst().upserted().size());
            var parent = Objects.requireNonNull(bus.node(root, null));
            var child = Objects.requireNonNull(bus.node(leaf, null));
            assertEquals(parent.semanticId(), patches.getFirst().rootId());
            assertEquals(List.of(child.semanticId()), parent.childIds());
            leaf.semanticName("Updated");
            ui.commitFrame(3);
            var update = Objects.requireNonNull(bus.node(leaf, null));
            assertEquals("Updated", update.name());
            assertEquals(List.of(update), patches.getLast().upserted());
            assertTrue(patches.getLast().removedIds().isEmpty());
            var second = new ArrayList<SemanticTreePatch>();
            var observer = bus.subscribe(second::add);
            ui.commitFrame(4);
            assertTrue(patches.getLast().upserted().isEmpty());
            assertEquals(2, second.getFirst().upserted().size());
            observer.close();
            root.children(new Widget[0]);
            ui.commitFrame(5);
            assertEquals(List.of(child.semanticId()), patches.getLast().removedIds());
            assertEquals(1, patches.getLast().upserted().size());
            assertEquals(ui.commitVersion(), patches.getLast().commitVersion());
            assertThrows(UnsupportedOperationException.class, patches.getLast().removedIds()::clear);
            subscription.close();
            assertFalse(bus.isSubscribed());
            assertTrue(bus.nodes().isEmpty());
            long count = bus.projectionCount();
            root.semanticName("Dormant");
            ui.commitFrame(6);
            assertEquals(count, bus.projectionCount());
        }
    }

    /// Failed publication keeps the old tree, including the next delta's comparison base.
    @Test
    void rejectedProjection() {
        try (var ui = runtime()) {
            var patches = new ArrayList<SemanticTreePatch>();
            var bus = ui.semanticsBus();
            bus.subscribe(patches::add);
            var root = BoxWidget.create().semanticName("Initial");
            ui.mount(root);
            ui.commitFrame(1);
            var prior = bus.nodes();
            root.semanticName("Replacement");
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> { throw new IllegalStateException("Reject frame"); });
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(2));
            assertEquals(1, patches.size());
            assertSame(prior, bus.nodes());
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            ui.commitFrame(3);
            assertEquals(2, patches.size());
            assertEquals("Replacement", patches.getLast().upserted().getFirst().name());
        }
    }

    /// Dispatch is not authorized merely by possessing the previous semantic node.
    @Test
    void permissionsModalAndGeneration() {
        try (var ui = runtime()) {
            var bus = ui.semanticsBus();
            bus.subscribe(patch -> {});
            var clicks = new ArrayList<String>();
            var button = Button.of("Run", () -> clicks.add("run")).fonts(TestFonts.chain());
            var root = new ContainerWidget().children(button);
            ui.mount(root);
            ui.commitFrame(1);
            var node = Objects.requireNonNull(bus.node(button, null));
            var request = new SemanticActionRequest(node.semanticId(), node.mountId(), SemanticAction.CLICK,
                    null, CallerRole.TEST_HARNESS);
            assertEquals(ActionDispatchStatus.DENIED_PERMISSION, bus.dispatch(new SemanticActionRequest(
                    node.semanticId(), node.mountId(), SemanticAction.CLICK, null, CallerRole.READ_ONLY_VIEWER)));
            assertEquals(ActionDispatchStatus.EXECUTED, bus.dispatch(request));
            button.disabled(true);
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED, bus.dispatch(request));
            button.disabled(false);
            var modal = BoxWidget.create().hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            root.children(button, modal);
            ui.commitFrame(2);
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED, bus.dispatch(request));
            root.children(modal);
            ui.commitFrame(3);
            root.children(button);
            ui.commitFrame(4);
            assertNotEquals(node.mountId(), button.mountId());
            assertEquals(ActionDispatchStatus.REJECTED_STALE_TARGET, bus.dispatch(request));
            assertEquals(List.of("run"), clicks);
        }
    }

    /// Sensitive display values must not survive in names, values or serialized diagnostics.
    @Test
    void privateContent() {
        try (var ui = runtime()) {
            var bus = ui.semanticsBus();
            var patches = new ArrayList<SemanticTreePatch>();
            bus.subscribe(patches::add);
            var label = TextWidget.of("private").fonts(TestFonts.chain()).sensitive(true);
            var password = TextInput.of("secret").passwordMode(true).fonts(TestFonts.chain()).testTag("password");
            ui.mount(new ContainerWidget().children(label, password));
            ui.commitFrame(0);
            var field = Objects.requireNonNull(bus.node(password, null));
            assertTrue(field.hasFlag(SemanticFlag.PASSWORD));
            assertNull(field.value());
            assertEquals("password", field.testTag());
            assertNull(Objects.requireNonNull(bus.node(label, null)).value());
            assertFalse(patches.toString().contains("private"));
            assertFalse(patches.toString().contains("secret"));
        }
    }

    /// Menu-independent commands recheck predicates and authority after discovery.
    @Test
    void commandDiscovery() {
        var registry = new CommandRegistry();
        var id = new CommandId("run");
        var values = new ArrayList<@Nullable Object>();
        registry.register(id, "Run", "Run once", "String", values::isEmpty, values::add);
        assertTrue(registry.discover().getFirst().enabled());
        assertEquals(ActionDispatchStatus.DENIED_PERMISSION, registry.execute(id, "x", CallerRole.AI_AGENT));
        registry.allowAgentActions(true);
        assertEquals(ActionDispatchStatus.EXECUTED, registry.execute(id, "y", CallerRole.AI_AGENT));
        assertFalse(registry.discover().getFirst().enabled());
        assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED, registry.execute(id, "z", CallerRole.LOCAL_AT));
        assertEquals(List.of("y"), values);
        registry.unregister(id);
        assertTrue(registry.discover().isEmpty());
    }
}
