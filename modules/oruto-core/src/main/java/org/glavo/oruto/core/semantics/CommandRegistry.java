package org.glavo.oruto.core.semantics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Discovers commands independently of menus. Executability is checked again on invocation.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CommandRegistry {
    /// Public metadata contains no executable capability.
    @NotNullByDefault
    public record Descriptor(CommandId id, String name, String description, String parameterType, boolean enabled) {}

    /// Writer-thread registration.
    @NotNullByDefault
    private record Binding(String name, String description, String parameterType,
                           BooleanSupplier enabledWhen, Consumer<@Nullable Object> executor) {}

    /// Application order is preserved in discovery results.
    private final Map<CommandId, Binding> bindings = new LinkedHashMap<>();
    /// Agent access is opt-in for each host.
    private boolean agentActions;

    /// Creates an empty registry.
    public CommandRegistry() {}

    /// Enables or revokes host authorization for agents.
    public void allowAgentActions(boolean allow) {
        agentActions = allow;
    }

    /// Applies the same caller policy to commands and semantic actions.
    boolean allows(CallerRole caller) {
        return Objects.requireNonNull(caller) != CallerRole.READ_ONLY_VIEWER
                && (caller != CallerRole.AI_AGENT || agentActions);
    }

    /// Installs or replaces a named command.
    public void register(CommandId id, String name, String description, String parameterType,
                         BooleanSupplier enabledWhen, Consumer<@Nullable Object> executor) {
        bindings.put(Objects.requireNonNull(id), new Binding(Objects.requireNonNull(name),
                Objects.requireNonNull(description), Objects.requireNonNull(parameterType),
                Objects.requireNonNull(enabledWhen), Objects.requireNonNull(executor)));
    }

    /// Drops an installed binding.
    public void unregister(CommandId id) {
        bindings.remove(id);
    }

    /// Snapshots the current command catalog including disabled entries.
    public @Unmodifiable List<Descriptor> discover() {
        var result = new ArrayList<Descriptor>(bindings.size());
        bindings.forEach((id, b) -> result.add(new Descriptor(id, b.name, b.description, b.parameterType,
                b.enabledWhen.getAsBoolean())));
        return List.copyOf(result);
    }

    /// Validates permissions before evaluating application code.
    public ActionDispatchStatus execute(CommandId id, @Nullable Object argument, CallerRole caller) {
        if (!allows(caller)) return ActionDispatchStatus.DENIED_PERMISSION;
        @Nullable Binding binding = bindings.get(id);
        if (binding == null) return ActionDispatchStatus.UNSUPPORTED_ACTION;
        if (!binding.enabledWhen.getAsBoolean()) return ActionDispatchStatus.REJECTED_BLOCKED_OR_DISABLED;
        binding.executor.accept(argument);
        return ActionDispatchStatus.EXECUTED;
    }

    /// Releases the callbacks retained by a closed host.
    void clear() {
        bindings.clear();
    }
}
