package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ContextMenu;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogAction;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.Modal;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.Sheet;
import org.glavo.oruto.widgets.TeachingTip;
import org.glavo.oruto.widgets.TeachingTipController;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipAction;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.TypedDialog;
import org.glavo.oruto.widgets.TypedDialogController;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Overlay control previews for the widget catalog.
@NotNullByDefault
final class CatalogOverlayPreviews {
    /// Static helpers only.
    private CatalogOverlayPreviews() {}

    /// Three-way choice emitted by the TypedDialog preview.
    @NotNullByDefault
    private enum SaveChoice {
        /// Persist pending changes.
        SAVE,
        /// Discard pending changes.
        DISCARD
    }

    /// Card preview for Dialog launched in the active ThemeScope overlay host.
    static WidgetSpec dialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Dialog", () -> openScopedDialog(ctx, ActionRole.DESTRUCTIVE))
                .disabled(ctx.disabled());
    }

    /// Detail preview for Dialog roles.
    static WidgetSpec dialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Opens directly inside the preview ThemeScope overlay stack."),
                wrapRow(
                        ActionButton.of("Primary Dialog", () -> openScopedDialog(ctx, ActionRole.PRIMARY))
                                .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                        ActionButton.of("Destructive Dialog", () -> openScopedDialog(ctx, ActionRole.DESTRUCTIVE))
                                .variant(ControlVariant.NEGATIVE).disabled(ctx.disabled())));
    }

    /// Helper mounting a confirmation dialog inside the active ThemeScope overlay stack.
    private static void openScopedDialog(CatalogPreviewContext ctx, ActionRole role) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Dialog.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, role == ActionRole.DESTRUCTIVE ? "Delete draft?" : "Confirm action",
                mutedText("Inherited local ThemeScope styling applies to the scrim and dialog buttons."))
                .confirmRole(role)
                .actions(role == ActionRole.DESTRUCTIVE ? "Delete" : "Confirm", "Cancel")
                .onConfirm(() -> ctx.onEvent().accept("Dialog confirmed (" + role + ")")));
    }

    /// Card preview for TypedDialog.
    static WidgetSpec typedDialogCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open TypedDialog", () -> openScopedTypedDialog(ctx)).disabled(ctx.disabled());
    }

    /// Detail preview for TypedDialog.
    static WidgetSpec typedDialogDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Resolves a strongly-typed enum result without nested event loops."),
                ActionButton.of("Launch Save Prompt", () -> openScopedTypedDialog(ctx))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()));
    }

    /// Helper mounting a 3-way typed dialog inside the stage overlay stack.
    private static void openScopedTypedDialog(CatalogPreviewContext ctx) {
        var controller = new TypedDialogController<SaveChoice>();
        controller.open().thenAccept(result -> {
            ctx.onEvent().accept("TypedDialog result: " + result.map(Enum::name).orElse("CANCEL"));
            ctx.closeStageOverlay().run();
        });
        ctx.openStageOverlay().accept(TypedDialog.of(controller, "Save changes?",
                mutedText("Choose how to handle unsaved modifications."),
                List.of(
                        DialogAction.of("Save", ActionRole.PRIMARY, SaveChoice.SAVE),
                        DialogAction.of("Don't Save", ActionRole.DESTRUCTIVE, SaveChoice.DISCARD),
                        DialogAction.cancel("Cancel"))));
    }

    /// Card preview for Modal.
    static WidgetSpec modalCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Modal", () -> openScopedModal(ctx, true)).disabled(ctx.disabled());
    }

    /// Detail preview for framed and unframed Modal.
    static WidgetSpec modalDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Framed Modal", () -> openScopedModal(ctx, true)).disabled(ctx.disabled()),
                ActionButton.of("Unframed Modal", () -> openScopedModal(ctx, false))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Helper mounting a modal inside the stage overlay stack.
    private static void openScopedModal(CatalogPreviewContext ctx, boolean framed) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Modal.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, () -> Box.of(col(
                envText(framed ? "Framed Modal" : "Unframed Modal", 15f, 600f),
                mutedText("Press Escape or click Close to dismiss."),
                ActionButton.of("Close", () -> {
                    open.set(false);
                    ctx.closeStageOverlay().run();
                }))).padding(16f, 14f))
                .title(framed ? "Modal Preview" : "")
                .framed(framed)
                .maxWidth(360f));
    }

    /// Card preview for Drawer.
    static WidgetSpec drawerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Drawer", () -> openScopedDrawer(ctx, DrawerSide.END)).disabled(ctx.disabled());
    }

    /// Detail preview for start/end Drawer.
    static WidgetSpec drawerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Start Drawer", () -> openScopedDrawer(ctx, DrawerSide.START)).disabled(ctx.disabled()),
                ActionButton.of("End Drawer", () -> openScopedDrawer(ctx, DrawerSide.END))
                        .controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Helper mounting a drawer inside the stage overlay stack.
    private static void openScopedDrawer(CatalogPreviewContext ctx, DrawerSide side) {
        var open = Signal.ofBoolean(true);
        ctx.openStageOverlay().accept(Drawer.controlled(open, v -> {
            open.set(v);
            if (!v) ctx.closeStageOverlay().run();
        }, side.name() + " Drawer", () -> Box.of(col(
                mutedText("Drawer anchored inside the local ThemeScope."),
                ActionButton.of("Close Drawer", () -> {
                    open.set(false);
                    ctx.closeStageOverlay().run();
                }))).padding(14f, 14f)).side(side).extent(260f));
    }

    /// Card preview for Sheet.
    static WidgetSpec sheetCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ActionButton.of("Open Sheet", () -> openScopedSheet(ctx)).disabled(ctx.disabled());
    }

    /// Detail preview for multi-detent Sheet.
    static WidgetSpec sheetDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Supports drag handle, spring detents, and Escape dismissal inside ThemeScope."),
                ActionButton.of("Present Multi-Detent Sheet", () -> openScopedSheet(ctx))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()));
    }

    /// Helper mounting a multi-detent sheet inside the stage overlay stack.
    private static void openScopedSheet(CatalogPreviewContext ctx) {
        var detent = Signal.of((@Nullable PresentationDetent) PresentationDetent.MEDIUM);
        ctx.openStageOverlay().accept(Sheet.controlled(detent, next -> {
            detent.set(next);
            if (next == null) ctx.closeStageOverlay().run();
        }, Box.of(col(
                envText("Presentation Sheet", 16f, 600f),
                mutedText("Drag the handle or switch detents."),
                ActionButton.of("Dismiss", () -> {
                    detent.set(null);
                    ctx.closeStageOverlay().run();
                }))).padding(18f, 16f))
                .detents(PresentationDetent.MEDIUM, PresentationDetent.LARGE));
    }

    /// Card preview for Popover.
    static WidgetSpec popoverCard(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        return Popover.controlled(open, open::set,
                ActionButton.of("Popover", () -> open.set(!open.peek())).disabled(ctx.disabled()),
                () -> Box.of(col(
                        envText("Anchored Popover", 13f, 600f),
                        mutedText("Inherits local ThemeScope."))).padding(12f, 10f));
    }

    /// Detail preview for Popover placement.
    static WidgetSpec popoverDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var open = Signal.ofBoolean(false);
        return wrapRow(Popover.controlled(open, open::set,
                ActionButton.of("Toggle Popover", () -> open.set(!open.peek()))
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                () -> Box.of(col(
                        envText("Interactive Popover", 13.5f, 600f),
                        ToggleSwitch.of("Remember choice", true),
                        ActionButton.of("Done", () -> open.set(false)).size(ControlSize.S)))
                        .padding(14f, 12f)).placement(PopoverPlacement.BOTTOM_START));
    }

    /// Card preview for ContextMenu.
    static WidgetSpec contextMenuCard(CatalogPreviewContext ctx, StudioMessages m) {
        return ContextMenu.of(
                frame(envText("Right-click me", 12.5f, 500f)),
                List.of(
                        MenuItem.of("Copy", () -> ctx.onEvent().accept("ContextMenu: Copy")),
                        MenuItem.separator(),
                        MenuItem.destructive("Delete", () -> ctx.onEvent().accept("ContextMenu: Delete"))));
    }

    /// Detail preview for ContextMenu with submenu and check item.
    static WidgetSpec contextMenuDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return ContextMenu.of(
                Box.of(frame(col(
                        envText("Context Menu Target Area", 13.5f, 600f),
                        mutedText("Right-click anywhere on this surface.")))).width(320f),
                List.of(
                        MenuItem.of("Open", () -> ctx.onEvent().accept("Open")),
                        MenuItem.checkbox("Pinned", true, () -> ctx.onEvent().accept("Toggle Pin")),
                        MenuItem.submenu("Share", List.of(
                                MenuItem.of("Copy Link", () -> ctx.onEvent().accept("Copy Link")),
                                MenuItem.of("Export PNG", () -> ctx.onEvent().accept("Export PNG")))),
                        MenuItem.separator(),
                        MenuItem.destructive("Delete", () -> ctx.onEvent().accept("Delete"))));
    }

    /// Card preview for Menu.
    static WidgetSpec menuCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Menu.of("Actions", List.of(
                MenuItem.of("Duplicate", () -> ctx.onEvent().accept("Menu: Duplicate")),
                MenuItem.checkbox("Auto-save", true, () -> ctx.onEvent().accept("Menu: Auto-save")),
                MenuItem.separator(),
                MenuItem.destructive("Remove", () -> ctx.onEvent().accept("Menu: Remove"))));
    }

    /// Detail preview for Menu.
    static WidgetSpec menuDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Menu.of("Edit Options", List.of(
                MenuItem.of("Undo", () -> ctx.onEvent().accept("Undo")),
                MenuItem.of("Redo", () -> ctx.onEvent().accept("Redo")),
                MenuItem.separator(),
                MenuItem.checkbox("Word Wrap", true, () -> ctx.onEvent().accept("Word Wrap")),
                MenuItem.disabled("Disabled Item"),
                MenuItem.separator(),
                MenuItem.destructive("Clear All", () -> ctx.onEvent().accept("Clear All"))));
    }

    /// Card preview for Tooltip.
    static WidgetSpec tooltipCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Tooltip.of(ActionButton.of("Hover me", () -> {}).disabled(ctx.disabled()),
                "Tooltip follows local ThemeScope").shortcut("Ctrl+K");
    }

    /// Detail preview for Tooltip placements and rich interactive tooltip.
    static WidgetSpec tooltipDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Tooltip.of(ActionButton.of("Top", () -> {}), "Placed above").placement(TooltipPlacement.TOP),
                Tooltip.of(ActionButton.of("Bottom", () -> {}), "Placed below").placement(TooltipPlacement.BOTTOM),
                Tooltip.of(ActionButton.of("Left", () -> {}), "Placed left").placement(TooltipPlacement.LEFT),
                Tooltip.of(ActionButton.of("Right", () -> {}), "Placed right").placement(TooltipPlacement.RIGHT),
                Tooltip.rich(ActionButton.of("Rich", () -> {}).controlStyle(ControlStyle.OUTLINE),
                        "Move pointer into the tooltip to click its action.")
                        .subhead("Rich Tooltip")
                        .actions(List.of(TooltipAction.of("Learn more",
                                () -> ctx.onEvent().accept("Tooltip action")))));
    }

    /// Card preview for TeachingTip.
    static WidgetSpec teachingTipCard(CatalogPreviewContext ctx, StudioMessages m) {
        var controller = new TeachingTipController();
        return Flex.inline(
                ActionButton.of("Show Tip", controller::toggle).disabled(ctx.disabled()),
                TeachingTip.of(controller, "Local ThemeScope", "Tips inherit colors and skins.")
                        .icon(StandardIcon.INFO)
                        .closeButton("Got it"))
                .gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Detail preview for TeachingTip with primary action and light dismiss.
    static WidgetSpec teachingTipDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var controller = new TeachingTipController();
        return col(
                ActionButton.of("Toggle TeachingTip", controller::toggle)
                        .variant(ControlVariant.ACCENT).disabled(ctx.disabled()),
                TeachingTip.of(controller, "Discover shortcuts", "Press Ctrl+K to jump straight to any control.")
                        .icon(StandardIcon.SEARCH)
                        .preferredPlacement(PopoverPlacement.BOTTOM_START)
                        .lightDismiss(true)
                        .actionButton("Try now", () -> {
                            ctx.onEvent().accept("TeachingTip action");
                            controller.close();
                        })
                        .closeButton("Close"));
    }

    /// Card preview for ToastHost triggers.
    static WidgetSpec toastCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Info", () -> ctx.showToast().accept(ToastRequest.info("Info toast")))
                        .size(ControlSize.S).disabled(ctx.disabled()),
                ActionButton.of("Success", () -> ctx.showToast().accept(ToastRequest.success("Saved!")))
                        .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE).disabled(ctx.disabled()));
    }

    /// Detail preview for ToastHost severities.
    static WidgetSpec toastDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ActionButton.of("Info", () -> ctx.showToast().accept(ToastRequest.info("Informational toast")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Success", () -> ctx.showToast().accept(ToastRequest.success("Operation succeeded")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Warning", () -> ctx.showToast().accept(ToastRequest.warning("Check settings")))
                        .disabled(ctx.disabled()),
                ActionButton.of("Error", () -> ctx.showToast().accept(ToastRequest.error("Request failed")))
                        .variant(ControlVariant.NEGATIVE).disabled(ctx.disabled()));
    }
}
