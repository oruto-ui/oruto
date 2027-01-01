package org.glavo.oruto.theme.fluent2.component;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Fluent2NavigationViewWidget}.
///
/// @param <K> navigation destination key type
@NotNullByDefault
public final class Fluent2NavigationView<K> extends AbstractWidgetSpec<Fluent2NavigationView<K>> {
    private final @Nullable K initialSelection;
    private final @Nullable ReadableSignal<K> selectedSignal;
    private final @Nullable Consumer<K> onSelect;
    private final @Unmodifiable List<Fluent2NavigationEntry<K>> menuItems;
    private final @Unmodifiable List<Fluent2NavigationEntry<K>> footerItems;
    private final boolean showSettings;
    private final @Nullable K settingsKey;
    private final Fluent2PaneDisplayMode displayMode;
    private final float compactThreshold;
    private final float expandedThreshold;
    private final float openPaneLength;
    private final float compactPaneLength;
    private final boolean backButtonVisible;
    private final @Nullable ReadableBooleanSignal backEnabled;
    private final @Nullable Runnable onBackRequested;
    private final @Nullable WidgetSpec searchBox;
    private final @Nullable Consumer<String> onSearchQueryChanged;
    private final @Nullable WidgetSpec header;
    private final @Nullable String paneTitle;
    private final @Nullable WidgetSpec content;
    private final @Nullable Function<K, WidgetSpec> contentBuilder;
    private final @Nullable Fluent2NavigationViewController controller;

    private Fluent2NavigationView(
            WidgetModifiers modifiers,
            @Nullable K initialSelection,
            @Nullable ReadableSignal<K> selectedSignal,
            @Nullable Consumer<K> onSelect,
            List<Fluent2NavigationEntry<K>> menuItems,
            List<Fluent2NavigationEntry<K>> footerItems,
            boolean showSettings,
            @Nullable K settingsKey,
            Fluent2PaneDisplayMode displayMode,
            float compactThreshold,
            float expandedThreshold,
            float openPaneLength,
            float compactPaneLength,
            boolean backButtonVisible,
            @Nullable ReadableBooleanSignal backEnabled,
            @Nullable Runnable onBackRequested,
            @Nullable WidgetSpec searchBox,
            @Nullable Consumer<String> onSearchQueryChanged,
            @Nullable WidgetSpec header,
            @Nullable String paneTitle,
            @Nullable WidgetSpec content,
            @Nullable Function<K, WidgetSpec> contentBuilder,
            @Nullable Fluent2NavigationViewController controller
    ) {
        super(modifiers);
        this.initialSelection = initialSelection;
        this.selectedSignal = selectedSignal;
        this.onSelect = onSelect;
        this.menuItems = List.copyOf(menuItems);
        this.footerItems = List.copyOf(footerItems);
        this.showSettings = showSettings;
        this.settingsKey = settingsKey;
        this.displayMode = displayMode;
        this.compactThreshold = compactThreshold;
        this.expandedThreshold = expandedThreshold;
        this.openPaneLength = openPaneLength;
        this.compactPaneLength = compactPaneLength;
        this.backButtonVisible = backButtonVisible;
        this.backEnabled = backEnabled;
        this.onBackRequested = onBackRequested;
        this.searchBox = searchBox;
        this.onSearchQueryChanged = onSearchQueryChanged;
        this.header = header;
        this.paneTitle = paneTitle;
        this.content = content;
        this.contentBuilder = contentBuilder;
        this.controller = controller;
    }

    /// Creates an uncontrolled Fluent 2 navigation view starting at {@code initialSelection}.
    public static <K> Fluent2NavigationView<K> of(K initialSelection) {
        return new Fluent2NavigationView<>(WidgetModifiers.EMPTY,
                Objects.requireNonNull(initialSelection, "initialSelection"), null, null,
                List.of(), List.of(), false, null, Fluent2PaneDisplayMode.AUTO,
                640f, 1008f, 280f, 48f, false, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled Fluent 2 navigation view bound to {@code selected}.
    public static <K> Fluent2NavigationView<K> controlled(ReadableSignal<K> selected, Consumer<K> onSelect) {
        return new Fluent2NavigationView<>(WidgetModifiers.EMPTY, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onSelect, "onSelect"),
                List.of(), List.of(), false, null, Fluent2PaneDisplayMode.AUTO,
                640f, 1008f, 280f, 48f, false, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Fluent2NavigationView<K> withModifiers(WidgetModifiers next) {
        return new Fluent2NavigationView<>(next, initialSelection, selectedSignal, onSelect, menuItems, footerItems,
                showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold, openPaneLength,
                compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox, onSearchQueryChanged,
                header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy with primary navigation entries.
    public Fluent2NavigationView<K> menuItems(List<Fluent2NavigationEntry<K>> items) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect,
                Objects.requireNonNull(items, "items"), footerItems, showSettings, settingsKey, displayMode,
                compactThreshold, expandedThreshold, openPaneLength, compactPaneLength, backButtonVisible,
                backEnabled, onBackRequested, searchBox, onSearchQueryChanged, header, paneTitle, content,
                contentBuilder, controller);
    }

    /// Returns a copy with pinned footer entries.
    public Fluent2NavigationView<K> footerItems(List<Fluent2NavigationEntry<K>> items) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                Objects.requireNonNull(items, "items"), showSettings, settingsKey, displayMode,
                compactThreshold, expandedThreshold, openPaneLength, compactPaneLength, backButtonVisible,
                backEnabled, onBackRequested, searchBox, onSearchQueryChanged, header, paneTitle, content,
                contentBuilder, controller);
    }

    /// Returns a copy enabling or disabling the built-in pinned Settings footer entry.
    public Fluent2NavigationView<K> showSettingsItem(boolean show, @Nullable K key) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, show, show ? Objects.requireNonNull(key, "key") : null, displayMode,
                compactThreshold, expandedThreshold, openPaneLength, compactPaneLength, backButtonVisible,
                backEnabled, onBackRequested, searchBox, onSearchQueryChanged, header, paneTitle, content,
                contentBuilder, controller);
    }

    /// Returns a copy setting the pane display mode.
    public Fluent2NavigationView<K> paneDisplayMode(Fluent2PaneDisplayMode mode) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, Objects.requireNonNull(mode, "mode"),
                compactThreshold, expandedThreshold, openPaneLength, compactPaneLength, backButtonVisible,
                backEnabled, onBackRequested, searchBox, onSearchQueryChanged, header, paneTitle, content,
                contentBuilder, controller);
    }

    /// Returns a copy configuring responsive breakpoints for {@link Fluent2PaneDisplayMode#AUTO}.
    public Fluent2NavigationView<K> breakpoints(float compactThreshold, float expandedThreshold) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy setting expanded left pane width.
    public Fluent2NavigationView<K> openPaneLength(float dp) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                dp, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy setting compact icon rail width.
    public Fluent2NavigationView<K> compactPaneLength(float dp) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, dp, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy configuring the Back button visibility.
    public Fluent2NavigationView<K> backButtonVisible(boolean visible) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, visible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy binding the Back button enabled state.
    public Fluent2NavigationView<K> backEnabled(ReadableBooleanSignal enabled) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, Objects.requireNonNull(enabled, "enabled"),
                onBackRequested, searchBox, onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy setting the Back button callback.
    public Fluent2NavigationView<K> onBackRequested(Runnable action) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled,
                Objects.requireNonNull(action, "action"), searchBox, onSearchQueryChanged, header, paneTitle,
                content, contentBuilder, controller);
    }

    /// Returns a copy supplying a custom search slot spec.
    public Fluent2NavigationView<K> searchBox(@Nullable WidgetSpec slot) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, slot,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy embedding a built-in search box reporting query edits.
    public Fluent2NavigationView<K> onSearchQueryChanged(@Nullable Consumer<String> listener) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                listener, header, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy setting an optional content header spec.
    public Fluent2NavigationView<K> header(@Nullable WidgetSpec value) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, value, paneTitle, content, contentBuilder, controller);
    }

    /// Returns a copy setting the pane title string.
    public Fluent2NavigationView<K> paneTitle(@Nullable String title) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, title, content, contentBuilder, controller);
    }

    /// Returns a copy supplying static content for the main stage.
    public Fluent2NavigationView<K> content(WidgetSpec source) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, Objects.requireNonNull(source, "source"), null, controller);
    }

    /// Returns a copy supplying a keyed content builder reacting to destination selection.
    public Fluent2NavigationView<K> contentBuilder(Function<K, WidgetSpec> builder) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, null, Objects.requireNonNull(builder, "builder"), controller);
    }

    /// Returns a copy attaching an optional imperative controller.
    public Fluent2NavigationView<K> controller(@Nullable Fluent2NavigationViewController value) {
        return new Fluent2NavigationView<>(modifiers, initialSelection, selectedSignal, onSelect, menuItems,
                footerItems, showSettings, settingsKey, displayMode, compactThreshold, expandedThreshold,
                openPaneLength, compactPaneLength, backButtonVisible, backEnabled, onBackRequested, searchBox,
                onSearchQueryChanged, header, paneTitle, content, contentBuilder, value);
    }

    @Override
    protected Widget createWidget() {
        Fluent2NavigationViewWidget<K> widget = selectedSignal != null
                ? Fluent2NavigationViewWidget.controlled(selectedSignal, Objects.requireNonNull(onSelect))
                : Fluent2NavigationViewWidget.of(Objects.requireNonNull(initialSelection));
        widget.menuItems(menuItems)
                .footerItems(footerItems)
                .showSettingsItem(showSettings, settingsKey)
                .paneDisplayMode(displayMode)
                .breakpoints(compactThreshold, expandedThreshold)
                .openPaneLength(openPaneLength)
                .compactPaneLength(compactPaneLength)
                .backButtonVisible(backButtonVisible);
        if (backEnabled != null) widget.backEnabled(backEnabled);
        if (onBackRequested != null) widget.onBackRequested(onBackRequested);
        if (searchBox != null) widget.searchBox(searchBox);
        if (onSearchQueryChanged != null) widget.onSearchQueryChanged(onSearchQueryChanged);
        if (header != null) widget.header(header);
        if (paneTitle != null) widget.paneTitle(paneTitle);
        if (contentBuilder != null) {
            var fn = contentBuilder;
            widget.contentBuilder(key -> fn.apply(key));
        } else if (content != null) {
            widget.content(content);
        }
        if (controller != null) widget.controller(controller);
        return widget;
    }
}
