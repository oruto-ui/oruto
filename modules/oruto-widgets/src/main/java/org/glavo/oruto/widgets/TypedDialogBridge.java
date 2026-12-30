package org.glavo.oruto.widgets;

import java.util.List;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Internal bridge connecting {@code TypedDialogSpec} to package-private {@link TypedDialogController}
/// and {@link Dialog} hooks without leaking mutable resolution methods into the public API.
@NotNullByDefault
public final class TypedDialogBridge {
    private TypedDialogBridge() {}

    /// Materializes a typed {@link Dialog} wired to {@code controller}.
    @SuppressWarnings("unchecked")
    public static <R extends @Nullable Object> Dialog create(
            TypedDialogController<R> controller,
            String title,
            Widget body,
            List<DialogAction<R>> actions,
            @Nullable Boolean autoFocusCancel,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        var dialog = Dialog.controlled(title, body, controller.isOpenSignal(), controller::setOpenFromDialog)
                .buttonBar(actions);
        dialog.onTypedResult(result -> controller.completeFromAction((R) result));
        if (autoFocusCancel != null) dialog.autoFocusCancel(autoFocusCancel);
        if (onCloseRequest != null) dialog.onCloseRequest(onCloseRequest);
        dialog.attachMountEffect(scope -> {
            var mountId = controller.attach(dialog, dialog::canClose);
            scope.onDispose(() -> controller.detach(dialog, mountId));
        });
        return dialog;
    }
}
