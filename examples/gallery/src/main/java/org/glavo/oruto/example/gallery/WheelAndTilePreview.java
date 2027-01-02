package org.glavo.oruto.example.gallery;

import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.TileCoord;
import org.glavo.oruto.widgets.TileDirection;
import org.glavo.oruto.widgets.TileSpec;
import org.glavo.oruto.widgets.TileView;
import org.glavo.oruto.widgets.TimeFormat;
import org.glavo.oruto.widgets.TimePicker;
import org.glavo.oruto.widgets.TimePickerDisplayMode;
import org.glavo.oruto.widgets.WheelPicker;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive preview card showcasing inertial {@link WheelPicker}, wheel-mode {@link TimePicker},
/// and a 2D adjacency-constrained {@link TileView} topology inside the Design System room.
@NotNullByDefault
final class WheelAndTilePreview {
    /// Static factory holder only.
    private WheelAndTilePreview() {}

    /// Builds the interactive WheelPicker & 2D TileView gallery card.
    static WidgetSpec card(GalleryState state) {
        return GalleryComponents.surfaceCard(new WheelAndTileView(state));
    }

    /// Declarative preview view owning local demo signals for WheelPicker and TileView.
    @NotNullByDefault
    private record WheelAndTileView(GalleryState state) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var hour = Signal.ofInt(9);
            var mode = Signal.ofInt(1);
            var touchTime = Signal.of(LocalTime.of(14, 30));
            var activeTile = Signal.of("center");
            var modes = List.of("Eco", "Balanced", "Sport", "Track", "Custom");

            var hourWheel = WheelPicker.range(0, 23, hour, v -> {
                        hour.set(v);
                        state.lastControlEvent.set(String.format(Locale.ROOT, "Wheel hour: %02d", v));
                    }, v -> String.format(Locale.ROOT, "%02d", v))
                    .visibleCount(5)
                    .wrapAround(true)
                    .minWidth(68f);

            var modeWheel = WheelPicker.controlled(modes, s -> s, mode, idx -> {
                        mode.set(idx);
                        state.lastControlEvent.set("Wheel mode: " + modes.get(idx));
                    })
                    .visibleCount(5)
                    .wrapAround(false)
                    .minWidth(112f);

            var wheelTimePicker = TimePicker.controlled(touchTime, next -> {
                        touchTime.set(next);
                        state.lastControlEvent.set("Touch time: " + next);
                    })
                    .format(TimeFormat.HOUR_24)
                    .minuteStep(15)
                    .inline(true)
                    .displayMode(TimePickerDisplayMode.WHEEL);

            var wheelsPanel = Flex.column(
                    Text.of("Inertial WheelPicker & Touch TimePicker").fontSize(14f).fontWeight(600),
                    Flex.inline(hourWheel, modeWheel, wheelTimePicker)
                            .gap(16f)
                            .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.START);

            var tiles = List.of(
                    TileSpec.of("center", new TileCoord(0, 0),
                            () -> tileBody(state, "Home (0, 0)", "Swipe or use arrows: Left, Right, Up, Down")),
                    TileSpec.of("left", new TileCoord(-1, 0),
                            () -> tileBody(state, "Media (-1, 0)", "Swipe right to return Home")),
                    TileSpec.of("right", new TileCoord(1, 0),
                            () -> tileBody(state, "Status (+1, 0)", "Swipe left to return Home")),
                    TileSpec.of("up", new TileCoord(0, -1),
                            () -> tileBody(state, "Quick Actions (0, -1)", "Swipe down to return Home")),
                    TileSpec.of("down", new TileCoord(0, 1),
                            () -> tileBody(state, "Gated Detail (0, +1)", "Up exit locked — use button or Home"),
                            EnumSet.of(TileDirection.LEFT, TileDirection.RIGHT, TileDirection.DOWN)));

            var tileView = TileView.controlled(tiles, activeTile, next -> {
                        activeTile.set(next);
                        state.lastControlEvent.set("Tile: " + next);
                    })
                    .showEdgeIndicators(true);

            var tileControls = Flex.inline(
                    ActionButton.of("Home", () -> activeTile.set("center")).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of("Left", () -> activeTile.set("left")).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                    ActionButton.of("Right", () -> activeTile.set("right")).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                    ActionButton.of("Up", () -> activeTile.set("up")).size(ControlSize.S).controlStyle(ControlStyle.QUIET),
                    ActionButton.of("Down", () -> activeTile.set("down")).size(ControlSize.S).controlStyle(ControlStyle.QUIET))
                    .gap(6f);

            var tilePanel = Flex.column(
                    Text.of(Signal.computed(() -> "2D Topology TileView · active: " + activeTile.get()))
                            .fontSize(14f).fontWeight(600),
                    Box.of(tileView).height(150f),
                    tileControls)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);

            return AdaptivePair.of(680f, wheelsPanel, tilePanel).gap(20f).weights(1f, 1f);
        }

        /// Builds compact centered tile content inside the gallery preview.
        private static WidgetSpec tileBody(GalleryState state, String title, String subtitle) {
            return GalleryComponents.subtlePanel(state.theme,
                    Flex.column(
                            Text.of(title).fontSize(14f).fontWeight(600),
                            Text.of(subtitle).fontSize(12f))
                            .gap(4f)
                            .crossAxisAlignment(CrossAxisAlignment.START));
        }
    }
}
