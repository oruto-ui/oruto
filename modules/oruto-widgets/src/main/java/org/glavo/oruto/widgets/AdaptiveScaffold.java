package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.WindowSizeClass;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.AdaptiveContext;
import org.glavo.oruto.theme.AdaptiveNavigationMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative description for {@link AdaptiveScaffoldWidget}.
@NotNullByDefault
public final class AdaptiveScaffold extends AbstractWidgetSpec<AdaptiveScaffold> {
    /// Navigation destinations.
    private final @Unmodifiable List<AdaptiveDestination> destinations;
    /// Selected destination identifier signal.
    private final ReadableSignal<String> selectedId;
    /// Selection change callback.
    private final Consumer<String> onSelect;
    /// Body content supplier returning a reusable {@link WidgetSpec}.
    private final Supplier<? extends WidgetSpec> bodyBuilder;
    /// Optional compact header and drawer title.
    private final @Nullable String title;
    /// Optional compact header spec beside the menu button.
    private final @Nullable Supplier<? extends WidgetSpec> header;
    /// Optional permanent navigation header spec.
    private final @Nullable Supplier<? extends WidgetSpec> railHeader;
    /// Optional permanent navigation footer spec.
    private final @Nullable Supplier<? extends WidgetSpec> railFooter;
    /// Optional compact breakpoint threshold.
    private final @Nullable Float compactBreakpoint;
    /// Optional expanded breakpoint threshold.
    private final @Nullable Float expandedBreakpoint;
    /// Optional modal drawer width.
    private final @Nullable Float drawerWidth;
    /// Optional rail width.
    private final @Nullable Float railWidth;
    /// Optional permanent sidebar width.
    private final @Nullable Float sidebarWidth;
    /// Optional safe-area inset consumption flag.
    private final @Nullable Boolean safeArea;
    /// Optional window-size-class mode resolver.
    private final @Nullable Function<WindowSizeClass, AdaptiveNavigationMode> modeResolver;
    /// Optional adaptive-context mode resolver.
    private final @Nullable Function<AdaptiveContext, AdaptiveNavigationMode> contextModeResolver;
    /// Optional custom navigation builder.
    private final @Nullable Function<AdaptiveNavigationSlot, ? extends WidgetSpec> navigationBuilder;

    /// Full immutable constructor.
    private AdaptiveScaffold(
            WidgetModifiers modifiers,
            List<AdaptiveDestination> destinations,
            ReadableSignal<String> selectedId,
            Consumer<String> onSelect,
            Supplier<? extends WidgetSpec> bodyBuilder,
            @Nullable String title,
            @Nullable Supplier<? extends WidgetSpec> header,
            @Nullable Supplier<? extends WidgetSpec> railHeader,
            @Nullable Supplier<? extends WidgetSpec> railFooter,
            @Nullable Float compactBreakpoint,
            @Nullable Float expandedBreakpoint,
            @Nullable Float drawerWidth,
            @Nullable Float railWidth,
            @Nullable Float sidebarWidth,
            @Nullable Boolean safeArea,
            @Nullable Function<WindowSizeClass, AdaptiveNavigationMode> modeResolver,
            @Nullable Function<AdaptiveContext, AdaptiveNavigationMode> contextModeResolver,
            @Nullable Function<AdaptiveNavigationSlot, ? extends WidgetSpec> navigationBuilder
    ) {
        super(modifiers);
        this.destinations = List.copyOf(Objects.requireNonNull(destinations, "destinations"));
        this.selectedId = Objects.requireNonNull(selectedId, "selectedId");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.bodyBuilder = Objects.requireNonNull(bodyBuilder, "bodyBuilder");
        this.title = title;
        this.header = header;
        this.railHeader = railHeader;
        this.railFooter = railFooter;
        this.compactBreakpoint = compactBreakpoint;
        this.expandedBreakpoint = expandedBreakpoint;
        this.drawerWidth = drawerWidth;
        this.railWidth = railWidth;
        this.sidebarWidth = sidebarWidth;
        this.safeArea = safeArea;
        this.modeResolver = modeResolver;
        this.contextModeResolver = contextModeResolver;
        this.navigationBuilder = navigationBuilder;
    }

    /// Creates a controlled adaptive scaffold.
    public static AdaptiveScaffold controlled(
            List<AdaptiveDestination> destinations,
            ReadableSignal<String> selectedId,
            Consumer<String> onSelect,
            Supplier<? extends WidgetSpec> bodyBuilder
    ) {
        return new AdaptiveScaffold(WidgetModifiers.EMPTY, destinations, selectedId, onSelect, bodyBuilder,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected AdaptiveScaffold withModifiers(WidgetModifiers next) {
        return new AdaptiveScaffold(next, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the compact header and drawer title.
    public AdaptiveScaffold title(String title) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                Objects.requireNonNull(title, "title"), header, railHeader, railFooter,
                compactBreakpoint, expandedBreakpoint, drawerWidth, railWidth, sidebarWidth,
                safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy supplying the compact header content beside the menu button.
    public AdaptiveScaffold header(Supplier<? extends WidgetSpec> header) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, Objects.requireNonNull(header, "header"), railHeader, railFooter,
                compactBreakpoint, expandedBreakpoint, drawerWidth, railWidth, sidebarWidth,
                safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy adding a pinned header to permanent navigation.
    public AdaptiveScaffold railHeader(Supplier<? extends WidgetSpec> railHeader) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, Objects.requireNonNull(railHeader, "railHeader"), railFooter,
                compactBreakpoint, expandedBreakpoint, drawerWidth, railWidth, sidebarWidth,
                safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy adding a pinned footer to permanent navigation.
    public AdaptiveScaffold railFooter(Supplier<? extends WidgetSpec> railFooter) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, Objects.requireNonNull(railFooter, "railFooter"),
                compactBreakpoint, expandedBreakpoint, drawerWidth, railWidth, sidebarWidth,
                safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the lower bound for rail mode.
    public AdaptiveScaffold compactBreakpoint(float value) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, value, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the lower bound for sidebar mode.
    public AdaptiveScaffold expandedBreakpoint(float value) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, value,
                drawerWidth, railWidth, sidebarWidth, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the modal drawer width.
    public AdaptiveScaffold drawerWidth(float value) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                value, railWidth, sidebarWidth, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the navigation rail width.
    public AdaptiveScaffold railWidth(float value) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, value, sidebarWidth, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy setting the permanent sidebar width.
    public AdaptiveScaffold sidebarWidth(float value) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, value, safeArea, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy toggling system inset consumption.
    public AdaptiveScaffold safeArea(boolean enabled) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, enabled, modeResolver, contextModeResolver, navigationBuilder);
    }

    /// Returns a copy overriding breakpoints with a discrete window-size-class resolver.
    public AdaptiveScaffold modeResolver(Function<WindowSizeClass, AdaptiveNavigationMode> resolver) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, safeArea,
                Objects.requireNonNull(resolver, "resolver"), contextModeResolver, navigationBuilder);
    }

    /// Returns a copy overriding all other policies with a local adaptive-context resolver.
    public AdaptiveScaffold contextModeResolver(Function<AdaptiveContext, AdaptiveNavigationMode> resolver) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, safeArea, modeResolver,
                Objects.requireNonNull(resolver, "resolver"), navigationBuilder);
    }

    /// Returns a copy installing a custom navigation chrome builder.
    public AdaptiveScaffold navigationBuilder(@Nullable Function<AdaptiveNavigationSlot, ? extends WidgetSpec> builder) {
        return new AdaptiveScaffold(modifiers, destinations, selectedId, onSelect, bodyBuilder,
                title, header, railHeader, railFooter, compactBreakpoint, expandedBreakpoint,
                drawerWidth, railWidth, sidebarWidth, safeArea, modeResolver, contextModeResolver, builder);
    }

    @Override
    protected Widget createWidget() {
        var scaffold = AdaptiveScaffoldWidget.controlled(destinations, selectedId, onSelect,
                () -> bodyBuilder.get().materialize());
        if (title != null) scaffold.title(title);
        if (header != null) scaffold.header(() -> header.get().materialize());
        if (railHeader != null) scaffold.railHeader(() -> railHeader.get().materialize());
        if (railFooter != null) scaffold.railFooter(() -> railFooter.get().materialize());
        if (compactBreakpoint != null) scaffold.compactBreakpoint(compactBreakpoint);
        if (expandedBreakpoint != null) scaffold.expandedBreakpoint(expandedBreakpoint);
        if (drawerWidth != null) scaffold.drawerWidth(drawerWidth);
        if (railWidth != null) scaffold.railWidth(railWidth);
        if (sidebarWidth != null) scaffold.sidebarWidth(sidebarWidth);
        if (safeArea != null) scaffold.safeArea(safeArea);
        if (modeResolver != null) scaffold.modeResolver(modeResolver);
        if (contextModeResolver != null) scaffold.contextModeResolver(contextModeResolver);
        if (navigationBuilder != null) {
            var builder = navigationBuilder;
            scaffold.navigationBuilder(slot -> builder.apply(slot).materialize());
        }
        return scaffold;
    }
}
