package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared backend-selector chrome helpers extracted from {@link GalleryShell}.
@NotNullByDefault
final class GalleryChrome {
    private GalleryChrome() {}

    /// Builds the renderer selection combo box restoring focus after pointer-driven handoffs.
    static WidgetSpec buildBackendCombo(
            GalleryState state,
            WindowHostSession session,
            @Unmodifiable List<BackendOption> choices,
            Consumer<BackendOption> onSelect
    ) {
        return () -> {
            var selected = Signal.computed(() -> {
                @Nullable var active = BackendOption.resolveActive(
                        choices, state.backendId.get(), state.backendAdapterIndex.get());
                return active != null ? active : choices.getLast();
            });
            var previous = new AtomicReference<@Nullable FocusTarget>();
            var control = ComboBoxWidget.controlled(choices, state::backendLabel, selected, option -> {
                var focus = session.runtime().focusManager();
                var trigger = focus.currentFocus();
                var restore = previous.getAndSet(null);
                session.platformHost().eventLoop().post(() -> {
                    if (session.runtime().isClosed()) return;
                    onSelect.accept(option);
                    if (restore != null && restore.widget().isMounted() && Objects.equals(trigger, focus.currentFocus())) {
                        focus.requestFocus(restore, FocusOrigin.PROGRAMMATIC);
                    }
                });
            });
            control.testTag("gallery.renderer");
            control.onFocus(event -> {
                if (event.origin() == FocusOrigin.POINTER) previous.set(event.relatedTarget());
            });
            control.onBlur(event -> previous.set(null));
            return control;
        };
    }
}
