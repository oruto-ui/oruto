package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ColorPicker;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Secondary native desktop window displaying live cross-window reactive state synced with the primary gallery.
@NotNullByDefault
final class SyncedInspectorWindow {
    /// Utility container only.
    private SyncedInspectorWindow() {}

    /// Builds the reactive root widget for the secondary synced inspector window.
    static Widget build(GalleryState state, WindowManager manager, ManagedWindow self) {
        var localeKey = Signal.computed(() -> new LocaleKey(state.locale.get(), state.uiFontFamily.get()));
        return Switch.of(localeKey, key -> {
            var m = StudioMessages.forLocale(key.locale());
            var content = Flex.block(
                    header(state, manager, m),
                    pageCard(state, m),
                    appearanceCard(state, m),
                    projectCard(state, m),
                    collectionsCard(state, m),
                    footer(self, m))
                    .gap(14f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var scroll = ScrollView.vertical(Box.of(content).padding(18f, 16f));
            return Box.of(scroll)
                    .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().canvas())))
                    .styleConfigurer(s -> s.bind(StyleKey.FONT_FAMILY,
                            () -> DemoFonts.familyStack(state.uiFontFamily.get())));
        }).materialize();
    }

    /// Composite key triggering localized rebuilds on language or font changes.
    @NotNullByDefault
    private record LocaleKey(Locale locale, String fontFamily) {}

    /// Builds the header with title, subtitle, and reactive open-window counter badge.
    private static WidgetSpec header(GalleryState state, WindowManager manager, StudioMessages m) {
        var badge = GalleryComponents.badge(
                () -> m.mwWindowsOpen(manager.windows().get().size()),
                GalleryComponents.Tone.INFORMATIVE);
        return Flex.block(
                Flex.inline(
                        Flex.grow(1f, GalleryComponents.text(state.theme, m.mwTitle(), 18f, 700, false).maxLines(1)),
                        badge)
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER),
                GalleryComponents.text(state.theme, m.mwSubtitle(), 12.5f, 400, true).maxLines(2))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds quick-jump buttons synced bidirectionally with the primary window's active room.
    private static WidgetSpec pageCard(GalleryState state, StudioMessages m) {
        var names = List.of(
                m.navOverview(), m.navControls(), m.navTypography(),
                m.navData(), m.navGraphics(), m.navPlatform());
        var rows = new ArrayList<WidgetSpec>();
        for (int row = 0; row < names.size(); row += 2) {
            var pair = new ArrayList<WidgetSpec>(2);
            for (int i = row; i < Math.min(row + 2, names.size()); i++) {
                int target = i;
                String label = names.get(i);
                pair.add(Flex.grow(1f, Switch.of(
                        Signal.computed(() -> state.page.get() == target),
                        active -> ActionButton.of(label, () -> state.page.set(target))
                                .size(ControlSize.S)
                                .variant(active ? ControlVariant.ACCENT : ControlVariant.SECONDARY)
                                .controlStyle(active ? ControlStyle.FILL : ControlStyle.OUTLINE))));
            }
            rows.add(Flex.inline(pair).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH));
        }
        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.fieldLabel(state.theme, m.mwActivePage()),
                        GalleryComponents.boundText(state.theme,
                                () -> names.get(Math.clamp(state.page.get(), 0, names.size() - 1)),
                                13f, 600, false).maxLines(1),
                        Flex.block(rows).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Builds the shared appearance switcher and accent ColorPicker.
    private static WidgetSpec appearanceCard(GalleryState state, StudioMessages m) {
        var appearance = Signal.computed(() -> state.theme.get().appearance());
        var switcher = SegmentedControl.controlled(List.of(
                SegmentOption.of(ThemeAppearance.LIGHT, m.light()),
                SegmentOption.of(ThemeAppearance.DARK, m.dark()),
                SegmentOption.of(ThemeAppearance.HIGH_CONTRAST, m.highContrast())),
                appearance, next -> {
                    state.followSystem.set(false);
                    state.setAppearance(next);
                }).fullWidth(true);
        var picker = ColorPicker.controlled(state.accentPreview, state.accentPreview::set);
        return GalleryComponents.surfaceCard(
                Flex.block(
                        FormField.of(m.menuTheme(), switcher),
                        FormField.of(m.ctColorPicker(), picker))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Builds the live project name input bound to {@link GalleryState#projectName}.
    private static WidgetSpec projectCard(GalleryState state, StudioMessages m) {
        var input = TextField.controlled(state.projectName, state.projectName::set).clearable(true);
        return GalleryComponents.surfaceCard(FormField.of(m.ctProjectName(), input));
    }

    /// Builds live readouts for the Collections table selection, starred count, and Kanban board counts.
    private static WidgetSpec collectionsCard(GalleryState state, StudioMessages m) {
        var selectionText = GalleryComponents.boundText(state.theme, () -> {
            var keys = state.tableSelection.selectedKeys().get();
            if (keys.isEmpty()) return m.coEmptySel();
            Object first = keys.iterator().next();
            if (first instanceof Integer id) {
                @Nullable var entry = state.findEntry(id);
                return entry != null ? entry.name() + " (" + state.ownerOf(entry) + ")" : "#" + id;
            }
            return String.valueOf(first);
        }, 12.5f, 500, false).maxLines(1);

        var starredBadge = GalleryComponents.badge(
                () -> m.mwStarredCount(state.starredIds.get().size()),
                GalleryComponents.Tone.POSITIVE);

        var kanbanRow = Flex.inline(
                GalleryComponents.badge(() -> m.coBoardBacklog() + ": " + state.kanbanBacklog.get().size(),
                        GalleryComponents.Tone.NEUTRAL),
                GalleryComponents.badge(() -> m.coBoardProgress() + ": " + state.kanbanInProgress.get().size(),
                        GalleryComponents.Tone.INFORMATIVE),
                GalleryComponents.badge(() -> m.coBoardDone() + ": " + state.kanbanDone.get().size(),
                        GalleryComponents.Tone.POSITIVE))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        Flex.inline(
                                Flex.grow(1f, GalleryComponents.fieldLabel(state.theme, m.mwSelectedEntry())),
                                starredBadge)
                                .gap(8f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER),
                        selectionText,
                        GalleryComponents.divider(false),
                        GalleryComponents.fieldLabel(state.theme, m.mwKanban()),
                        kanbanRow)
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Builds the footer action closing only the secondary inspector window.
    private static WidgetSpec footer(ManagedWindow self, StudioMessages m) {
        return Flex.row(
                Flex.grow(1f, Box.create()),
                ActionButton.of(m.mwClose(), self::close)
                        .size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.OUTLINE))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
    }
}
