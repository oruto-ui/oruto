package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.RadialMenu;
import org.glavo.oruto.widgets.RadialMenuController;
import org.glavo.oruto.widgets.RadialMenuItem;
import org.glavo.oruto.widgets.RadialMenuTriggerMode;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive preview card showcasing Blender-style continuous drag scrubbing on {@link NumberField}
/// (bounded with range fill and unbounded) alongside click and hold-flick {@link RadialMenu} demos.
@NotNullByDefault
final class ScrubAndRadialPreview {
    /// Static factory holder only.
    private ScrubAndRadialPreview() {}

    /// Builds the interactive NumberField Scrub & RadialMenu gallery card.
    static WidgetSpec card(GalleryState state) {
        return GalleryComponents.surfaceCard(new ScrubAndRadialView(state));
    }

    /// Declarative preview view owning local demo signals and radial menu controller.
    @NotNullByDefault
    private record ScrubAndRadialView(GalleryState state) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var opacity = Signal.ofDouble(68.0);
            var exposure = Signal.ofDouble(1.25);
            var lastAction = Signal.of("Drag a field or open the pie menu");
            var pieController = new RadialMenuController();

            var boundedField = NumberField.controlled(opacity, v -> {
                        opacity.set(v);
                        state.lastControlEvent.set(String.format(Locale.ROOT, "Opacity: %.1f%%", v));
                    })
                    .range(0.0, 100.0)
                    .step(1.0)
                    .fractionDigits(0, 1)
                    .suffix("%")
                    .dragScrub(true)
                    .showRangeFill(true)
                    .onDragCommit(v -> lastAction.set(String.format(Locale.ROOT, "Committed opacity: %.1f%%", v)));

            var unboundedField = NumberField.controlled(exposure, v -> {
                        exposure.set(v);
                        state.lastControlEvent.set(String.format(Locale.ROOT, "Exposure: %.2f EV", v));
                    })
                    .step(0.1)
                    .fractionDigits(2, 2)
                    .suffix(" EV")
                    .dragScrub(true)
                    .dragSensitivity(0.05)
                    .onDragCommit(v -> lastAction.set(String.format(Locale.ROOT, "Committed exposure: %.2f EV", v)));

            var scrubPanel = Flex.column(
                    Text.of("Blender-Style NumberField Drag Scrub").fontSize(14f).fontWeight(600),
                    Text.of("Drag horizontally to scrub · Shift = 0.1× fine · Ctrl = snap · Right-click/Esc = cancel · Click = type")
                            .fontSize(12f),
                    FormField.of("Bounded Opacity (Range Fill)", boundedField),
                    FormField.of("Unbounded Exposure", unboundedField),
                    GalleryComponents.boundText(state.theme, lastAction::get, 12f, 500, true))
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);

            var pieItems = List.of(
                    RadialMenuItem.of("shade", "Shading", StandardIcon.EYE, "1",
                            () -> reportAction(lastAction, "Shading")),
                    RadialMenuItem.submenu("transform", "Transform", StandardIcon.SETTINGS, List.of(
                            RadialMenuItem.of("move", "Move", StandardIcon.CHEVRON_RIGHT, () -> reportAction(lastAction, "Move")),
                            RadialMenuItem.of("rotate", "Rotate", StandardIcon.CLOCK, () -> reportAction(lastAction, "Rotate")),
                            RadialMenuItem.of("scale", "Scale", StandardIcon.STAR, () -> reportAction(lastAction, "Scale")),
                            RadialMenuItem.of("reset", "Reset", StandardIcon.CLOSE, () -> reportAction(lastAction, "Reset")))),
                    RadialMenuItem.of("search", "Search", StandardIcon.SEARCH, "3",
                            () -> reportAction(lastAction, "Search")),
                    RadialMenuItem.of("confirm", "Apply", StandardIcon.CHECK, "4",
                            () -> reportAction(lastAction, "Apply")),
                    RadialMenuItem.disabled("locked", "Locked", StandardIcon.ERROR),
                    RadialMenuItem.of("info", "Inspect", StandardIcon.INFO, "6",
                            () -> reportAction(lastAction, "Inspect")));

            var radialOverlay = RadialMenu.of(pieController, pieItems)
                    .innerRadius(26f)
                    .outerRadius(86f)
                    .startAngleDegrees(-90f)
                    .sectorGapDegrees(3f)
                    .showDirectionArrow(true)
                    .viewportMargin(12f);

            var openClickBtn = ActionButton.of("Open Pie (Click Mode)",
                    () -> pieController.openCentered(RadialMenuTriggerMode.CLICK))
                    .size(ControlSize.S)
                    .controlStyle(ControlStyle.OUTLINE);
            var openFlickBtn = ActionButton.of("Hold-Flick Pie",
                    () -> pieController.openCentered(RadialMenuTriggerMode.HOLD_RELEASE))
                    .size(ControlSize.S)
                    .controlStyle(ControlStyle.FILL);

            var stageHint = Box.of(
                    GalleryComponents.subtlePanel(state.theme,
                            Flex.column(
                                    Text.of("Click anywhere inside this stage to open the pie menu at pointer.")
                                            .fontSize(12f),
                                    GalleryComponents.boundText(state.theme, () -> {
                                        String hovered = pieController.hoveredItemIdSignal().get();
                                        return hovered == null ? "Hover sector: none" : "Hover sector: " + hovered;
                                    }, 12f, 500, true))
                                    .gap(4f)
                                    .crossAxisAlignment(CrossAxisAlignment.START)))
                    .onPointer(EventPhase.AT_TARGET, ev -> {
                        if (ev.event().action() == PointerAction.DOWN && ev.event().button() <= 1
                                && !pieController.isOpen()) {
                            pieController.openAt(ev.localX(), ev.localY(), RadialMenuTriggerMode.CLICK);
                            ev.stopPropagation();
                        }
                    });

            var radialPanel = Flex.column(
                    Text.of("RadialMenu (Pie Menu)").fontSize(14f).fontWeight(600),
                    Flex.inline(openClickBtn, openFlickBtn).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                    Box.of(Stack.of(stageHint, radialOverlay)).height(230f))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);

            return AdaptivePair.of(680f, scrubPanel, radialPanel).gap(20f).weights(1f, 1f);
        }

        /// Records the selected radial menu item in both local readout and global status.
        private void reportAction(Signal<String> lastAction, String name) {
            String text = "Pie selected: " + name;
            lastAction.set(text);
            state.lastControlEvent.set(text);
        }
    }
}
