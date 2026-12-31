package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.ManagedWindow;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ColorPickerWidget;
import org.glavo.oruto.widgets.FormFieldWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.base.reactive.Signal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
        return SwitchWidget.of(localeKey, key -> {
            var m = StudioMessages.forLocale(key.locale());
            var content = FlexWidget.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(
                            header(state, manager, m),
                            pageCard(state, m),
                            appearanceCard(state, m),
                            projectCard(state, m),
                            collectionsCard(state, m),
                            footer(self, m));
            var scroll = ScrollViewWidget.of(BoxWidget.create().style(s -> s.paddingInline(18f).paddingBlock(16f)).child(content))
                    .fitWidth(true);
            var root = BoxWidget.create().child(scroll);
            root.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(root.environment()).palette().canvas()))
                    .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.familyStack(state.uiFontFamily.get())));
            return root;
        });
    }

    /// Composite key triggering localized rebuilds on language or font changes.
    @NotNullByDefault
    private record LocaleKey(Locale locale, String fontFamily) {}

    /// Builds the header with title, subtitle, and reactive open-window counter badge.
    private static Widget header(GalleryState state, WindowManager manager, StudioMessages m) {
        var badge = GalleryComponents.badge(
                () -> m.mwWindowsOpen(manager.windows().get().size()),
                GalleryComponents.Tone.INFORMATIVE);
        return FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexLayoutData.grow(1).applyTo(GalleryComponents.text(m.mwTitle(), 18f, 700, false).maxLines(1)),
                        badge),
                GalleryComponents.text(m.mwSubtitle(), 12.5f, 400, true).maxLines(2));
    }

    /// Builds quick-jump buttons synced bidirectionally with the primary window's active room.
    private static Widget pageCard(GalleryState state, StudioMessages m) {
        var names = List.of(
                m.navOverview(), m.navControls(), m.navTypography(),
                m.navData(), m.navGraphics(), m.navPlatform());
        var rows = new ArrayList<Widget>();
        for (int row = 0; row < names.size(); row += 2) {
            var pair = new ArrayList<Widget>(2);
            for (int i = row; i < Math.min(row + 2, names.size()); i++) {
                int target = i;
                String label = names.get(i);
                pair.add(FlexLayoutData.grow(1).applyTo(SwitchWidget.of(
                        Signal.computed(() -> state.page.get() == target),
                        active -> ActionButtonWidget.of(label, () -> state.page.set(target))
                                .size(ControlSize.S)
                                .variant(active ? ControlVariant.ACCENT : ControlVariant.SECONDARY)
                                .controlStyle(active ? ControlStyle.FILL : ControlStyle.OUTLINE))));
            }
            rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(pair.toArray(Widget[]::new)));
        }
        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.fieldLabel(m.mwActivePage()),
                        GalleryComponents.boundText(() -> names.get(Math.clamp(state.page.get(), 0, names.size() - 1)),
                                13f, 600, false).maxLines(1),
                        FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                .children(rows.toArray(Widget[]::new))));
    }

    /// Builds the shared appearance switcher and accent ColorPicker.
    private static Widget appearanceCard(GalleryState state, StudioMessages m) {
        var appearance = Signal.computed(() -> state.theme.get().appearance());
        var switcher = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(ThemeAppearance.LIGHT, m.light()),
                SegmentOption.of(ThemeAppearance.DARK, m.dark()),
                SegmentOption.of(ThemeAppearance.HIGH_CONTRAST, m.highContrast())),
                appearance, next -> {
                    state.followSystem.set(false);
                    state.setAppearance(next);
                }).fullWidth(true);
        var picker = ColorPickerWidget.controlled(state.accentPreview, state.accentPreview::set);
        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        FormFieldWidget.of(m.menuTheme(), switcher),
                        FormFieldWidget.of(m.ctColorPicker(), picker)));
    }

    /// Builds the live project name input bound to {@link GalleryState#projectName}.
    private static Widget projectCard(GalleryState state, StudioMessages m) {
        var input = TextFieldWidget.controlled(state.projectName, state.projectName::set).clearable(true);
        return GalleryComponents.surfaceCard(FormFieldWidget.of(m.ctProjectName(), input));
    }

    /// Builds live readouts for the Collections table selection, starred count, and Kanban board counts.
    private static Widget collectionsCard(GalleryState state, StudioMessages m) {
        var selectionText = GalleryComponents.boundText(() -> {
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

        var kanbanRow = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.badge(() -> m.coBoardBacklog() + ": " + state.kanbanBacklog.get().size(),
                        GalleryComponents.Tone.NEUTRAL),
                GalleryComponents.badge(() -> m.coBoardProgress() + ": " + state.kanbanInProgress.get().size(),
                        GalleryComponents.Tone.INFORMATIVE),
                GalleryComponents.badge(() -> m.coBoardDone() + ": " + state.kanbanDone.get().size(),
                        GalleryComponents.Tone.POSITIVE));

        return GalleryComponents.surfaceCard(
                FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(GalleryComponents.fieldLabel(m.mwSelectedEntry())),
                                starredBadge),
                        selectionText,
                        GalleryComponents.divider(false),
                        GalleryComponents.fieldLabel(m.mwKanban()),
                        kanbanRow));
    }

    /// Builds the footer action closing only the secondary inspector window.
    private static Widget footer(ManagedWindow self, StudioMessages m) {
        return RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                ActionButtonWidget.of(m.mwClose(), self::close)
                        .size(ControlSize.S)
                        .variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.OUTLINE));
    }
}
