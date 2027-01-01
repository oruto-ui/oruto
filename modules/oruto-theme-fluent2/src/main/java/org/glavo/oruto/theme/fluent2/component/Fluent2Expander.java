package org.glavo.oruto.theme.fluent2.component;

import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.DividerWidget;
import org.glavo.oruto.widgets.icon.IconWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Windows 11 `SettingsExpander`-style collapsible card with header accessory and divider-separated body.
@NotNullByDefault
public final class Fluent2Expander extends AbstractWidgetSpec<Fluent2Expander> {
    private final String title;
    private final @Nullable String description;
    private final @Nullable StandardIcon icon;
    private final @Nullable WidgetSpec headerAccessory;
    private final WidgetSpec content;
    private final boolean initialExpanded;
    private final @Nullable ReadableBooleanSignal expandedSignal;
    private final @Nullable Consumer<Boolean> onExpandedChange;

    private Fluent2Expander(WidgetModifiers modifiers, String title, @Nullable String description,
                            @Nullable StandardIcon icon, @Nullable WidgetSpec headerAccessory,
                            WidgetSpec content, boolean initialExpanded,
                            @Nullable ReadableBooleanSignal expandedSignal,
                            @Nullable Consumer<Boolean> onExpandedChange) {
        super(modifiers);
        this.title = Objects.requireNonNull(title, "title");
        this.description = description;
        this.icon = icon;
        this.headerAccessory = headerAccessory;
        this.content = Objects.requireNonNull(content, "content");
        this.initialExpanded = initialExpanded;
        this.expandedSignal = expandedSignal;
        this.onExpandedChange = onExpandedChange;
    }

    /// Creates an uncontrolled Fluent 2 expander card.
    public static Fluent2Expander of(String title, WidgetSpec content) {
        return new Fluent2Expander(WidgetModifiers.EMPTY, title, null, null, null, content, false, null, null);
    }

    /// Returns a copy setting the muted subtitle description.
    public Fluent2Expander description(@Nullable String value) {
        return new Fluent2Expander(modifiers, title, value, icon, headerAccessory, content,
                initialExpanded, expandedSignal, onExpandedChange);
    }

    /// Returns a copy setting the leading vector icon.
    public Fluent2Expander icon(@Nullable StandardIcon value) {
        return new Fluent2Expander(modifiers, title, description, value, headerAccessory, content,
                initialExpanded, expandedSignal, onExpandedChange);
    }

    /// Returns a copy placing an inline accessory inside the header row.
    public Fluent2Expander headerAccessory(@Nullable WidgetSpec value) {
        return new Fluent2Expander(modifiers, title, description, icon, value, content,
                initialExpanded, expandedSignal, onExpandedChange);
    }

    /// Returns a copy setting the initial expanded state for uncontrolled mode.
    public Fluent2Expander expanded(boolean value) {
        return new Fluent2Expander(modifiers, title, description, icon, headerAccessory, content,
                value, null, onExpandedChange);
    }

    /// Returns a copy binding a controlled expanded signal and toggle callback.
    public Fluent2Expander expanded(ReadableBooleanSignal source, Consumer<Boolean> onChange) {
        return new Fluent2Expander(modifiers, title, description, icon, headerAccessory, content,
                false, Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"));
    }

    @Override
    protected Fluent2Expander withModifiers(WidgetModifiers next) {
        return new Fluent2Expander(next, title, description, icon, headerAccessory, content,
                initialExpanded, expandedSignal, onExpandedChange);
    }

    @Override
    protected Widget createWidget() {
        @Nullable BooleanSignal local = expandedSignal == null ? Signal.ofBoolean(initialExpanded) : null;
        ReadableBooleanSignal source = expandedSignal != null ? expandedSignal : Objects.requireNonNull(local);
        if (icon == null && (description == null || description.isEmpty())) {
            var disclosure = org.glavo.oruto.widgets.DisclosureWidget.controlled(
                    source,
                    next -> {
                        if (local != null) local.set(next);
                        if (onExpandedChange != null) onExpandedChange.accept(next);
                    },
                    title,
                    () -> {
                        var body = BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(12f))
                                .child(content.materialize());
                        return FlexWidget.create(FlexDirection.BLOCK)
                                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                .children(DividerWidget.horizontal(), body);
                    });
            if (headerAccessory != null) disclosure.trailing(headerAccessory.materialize());
            return org.glavo.oruto.widgets.CardWidget.of(disclosure, org.glavo.oruto.widgets.CardVariant.OUTLINED, null)
                    .padding(0f, 0f)
                    .cornerRadius(6f);
        }
        Runnable toggle = () -> {
            boolean next = !source.peek();
            if (local != null) local.set(next);
            if (onExpandedChange != null) onExpandedChange.accept(next);
        };

        var headerItems = new ArrayList<Widget>();
        if (icon != null) {
            headerItems.add(org.glavo.oruto.widgets.icon.IconWidget.of(icon).size(20f));
        }
        var copyItems = new ArrayList<Widget>();
        var titleWidget = Fluent2Text.of(title, Fluent2TypeScale.BODY).wrap(true).materialize();
        titleWidget.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        copyItems.add(titleWidget);
        if (description != null && !description.isEmpty()) {
            var descWidget = Fluent2Text.of(description, Fluent2TypeScale.CAPTION).muted(true).wrap(true).materialize();
            descWidget.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            copyItems.add(descWidget);
        }
        var textCol = FlexWidget.create(FlexDirection.BLOCK).gap(2f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(copyItems.toArray(Widget[]::new));
        textCol.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        headerItems.add(FlexLayoutData.grow(1f).applyTo(textCol));
        if (headerAccessory != null) {
            headerItems.add(headerAccessory.materialize());
        }
        // Use a non-focusable chevron icon inside headerRow so the expander exposes a single Tab stop and valid BUTTON semantics.
        var chevron = ShowWidget.when(source, () -> {
            var up = IconWidget.of(StandardIcon.CHEVRON_UP).size(16f);
            up.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            return up;
        });
        var chevronCollapsed = ShowWidget.when(() -> !source.get(), () -> {
            var down = IconWidget.of(StandardIcon.CHEVRON_DOWN).size(16f);
            down.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            return down;
        });
        headerItems.add(chevron);
        headerItems.add(chevronCollapsed);

        var headerFlex = FlexWidget.create(FlexDirection.INLINE).gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(headerItems.toArray(Widget[]::new));
        headerFlex.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        var headerRow = BoxWidget.create()
                .style(s -> s.paddingInline(16f).paddingBlock(14f).cursor(CursorShape.POINTER))
                .child(headerFlex);
        headerRow.hitTestPolicy(HitTestPolicy.OPAQUE);
        headerRow.semanticName(title);
        WidgetDirectives.clickable(null, SemanticRole.BUTTON, "Toggle " + title, toggle).attach(headerRow);
        headerRow.semanticFlagsSupplier(() -> source.peek() ? SemanticFlag.EXPANDED.mask() : 0);
        headerRow.whenActive(scope -> headerRow.watchSemantics(scope, source::get));

        var bodySection = ShowWidget.when(source, () -> {
            var body = BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(12f))
                    .child(content.materialize());
            return FlexWidget.create(FlexDirection.BLOCK)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(DividerWidget.horizontal(), body);
        });

        var container = FlexWidget.create(FlexDirection.BLOCK)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(headerRow, bodySection);
        return Fluent2Surface.of(Fluent2SurfaceKind.CARD, () -> container)
                .cornerRadius(6f)
                .materialize();
    }
}
