package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// A conditional branch with no retained subscriptions while hidden.
@NotNullByDefault
public final class ShowWidget extends Widget {
    /// Visibility dependency.
    private final BooleanSupplier condition;
    /// Lazy child description.
    private final Supplier<? extends WidgetSource> builder;
    /// Last observed choice.
    private boolean visible;
    /// Whether the condition has been evaluated during this mount.
    private boolean initialized;

    /// Saves the two independent lazy computations.
    private ShowWidget(BooleanSupplier condition, Supplier<? extends WidgetSource> builder) {
        this.condition = Objects.requireNonNull(condition);
        this.builder = Objects.requireNonNull(builder);
    }

    /// Evaluates the condition reactively.
    public static ShowWidget when(BooleanSupplier condition, Supplier<? extends WidgetSource> builder) {
        return new ShowWidget(condition, builder);
    }

    /// Observes a primitive source.
    public static ShowWidget when(ReadableBooleanSignal condition, Supplier<? extends WidgetSource> builder) {
        return when(condition::get, builder);
    }

    /// Only the condition participates in dependency tracking.
    @Override
    void attach() {
        initialized = false;
        mountScope().effect(() -> {
            boolean next = condition.getAsBoolean();
            if (!initialized || next != visible) {
                initialized = true;
                visible = next;
                host().structure(this);
            }
        });
    }

    /// Preserves the child while the condition stays true.
    @Override
    void reconcile() {
        if (visible == children.isEmpty()) {
            host().replace(this, visible ? List.of(host().initialize(() -> builder.get().materialize())) : List.of());
        }
    }

    /// Releases the conditional branch.
    @Override
    void detach() {
        clearGenerated();
    }
}
