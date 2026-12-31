package org.glavo.oruto.widgets.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.CallerRole;
import org.glavo.oruto.core.semantics.CommandId;
import org.glavo.oruto.core.semantics.CommandRegistry;
import org.glavo.oruto.widgets.UIAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link UIAction#bindToCommandRegistry(CommandRegistry, EffectScope)} live sync and disposal.
@NotNullByDefault
final class UIActionCommandRegistryBridgeTest {
    /// Registers, updates label/tooltip/enabled live, dispatches through CommandRegistry, and unregisters on dispose.
    @Test
    void bindSyncsMetadataExecutesAndDisposesCleanly() {
        var calls = new AtomicInteger();
        var action = UIAction.of("doc.save", "Save", calls::incrementAndGet).tooltip("Write file");
        var registry = new CommandRegistry();
        var id = new CommandId("doc.save");
        try (var scope = new EffectScope()) {
            var sub = action.bindToCommandRegistry(registry, scope);
            var catalog = registry.discover();
            assertEquals(1, catalog.size());
            assertEquals("Save", catalog.getFirst().name());
            assertEquals("Write file", catalog.getFirst().description());
            assertTrue(catalog.getFirst().enabled());

            assertEquals(ActionDispatchStatus.EXECUTED, registry.execute(id, null, CallerRole.LOCAL_AT));
            assertEquals(1, calls.get());

            action.label().set("Save All");
            action.tooltip("Write all open files");
            action.enabled(false);
            var updated = registry.discover().getFirst();
            assertEquals("Save All", updated.name());
            assertEquals("Write all open files", updated.description());
            assertFalse(updated.enabled());
            assertEquals(ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED,
                    registry.execute(id, null, CallerRole.LOCAL_AT));
            assertEquals(1, calls.get());

            sub.unsubscribe();
            assertTrue(registry.discover().isEmpty());
            assertEquals(ActionDispatchStatus.UNSUPPORTED_ACTION,
                    registry.execute(id, null, CallerRole.LOCAL_AT));
        }
    }

    /// Closing the owning scope automatically unregisters the command binding.
    @Test
    void scopeCloseUnregistersCommand() {
        var action = UIAction.of("app.quit", "Quit", () -> {});
        var registry = new CommandRegistry();
        var scope = new EffectScope();
        action.bindToCommandRegistry(registry, scope);
        assertEquals(1, registry.discover().size());
        scope.close();
        assertTrue(registry.discover().isEmpty());
    }
}
