package org.glavo.oruto.webview;

import java.util.Objects;
import java.util.function.Predicate;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.webview.spi.WebViewEngineProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link WebViewWidget}.
@NotNullByDefault
public final class WebView extends AbstractWidgetSpec<WebView> {
    /// Optional application-owned controller.
    private final @Nullable WebViewController controller;
    /// Optional configuration when creating an owned controller.
    private final @Nullable WebViewConfig config;
    /// Optional explicit engine provider when creating an owned controller.
    private final @Nullable WebViewEngineProvider provider;
    /// Optional host accelerator preemptor.
    private final @Nullable Predicate<HostKeyEvent> acceleratorPreemptor;

    /// Full immutable constructor.
    private WebView(
            WidgetModifiers modifiers,
            @Nullable WebViewController controller,
            @Nullable WebViewConfig config,
            @Nullable WebViewEngineProvider provider,
            @Nullable Predicate<HostKeyEvent> acceleratorPreemptor
    ) {
        super(modifiers);
        this.controller = controller;
        this.config = config;
        this.provider = provider;
        this.acceleratorPreemptor = acceleratorPreemptor;
    }

    /// Creates a web view backed by an application-owned {@code controller}.
    public static WebView of(WebViewController controller) {
        return new WebView(WidgetModifiers.EMPTY, Objects.requireNonNull(controller, "controller"),
                null, null, null);
    }

    /// Creates a web view owning a controller built from {@code config}.
    public static WebView of(WebViewConfig config) {
        return new WebView(WidgetModifiers.EMPTY, null, Objects.requireNonNull(config, "config"),
                null, null);
    }

    /// Creates a web view owning a controller built from {@code config} and explicit {@code provider}.
    public static WebView of(WebViewConfig config, WebViewEngineProvider provider) {
        return new WebView(WidgetModifiers.EMPTY, null, Objects.requireNonNull(config, "config"),
                Objects.requireNonNull(provider, "provider"), null);
    }

    @Override
    protected WebView withModifiers(WidgetModifiers next) {
        return new WebView(next, controller, config, provider, acceleratorPreemptor);
    }

    /// Returns a copy installing a host accelerator preemptor checked before embedded native key handling.
    public WebView acceleratorPreemptor(@Nullable Predicate<HostKeyEvent> preemptor) {
        return new WebView(modifiers, controller, config, provider, preemptor);
    }

    @Override
    protected Widget createWidget() {
        WebViewWidget widget;
        if (controller != null) {
            widget = new WebViewWidget(controller);
        } else if (provider != null) {
            widget = new WebViewWidget(Objects.requireNonNull(config), provider);
        } else {
            widget = new WebViewWidget(Objects.requireNonNull(config));
        }
        if (acceleratorPreemptor != null) widget.acceleratorPreemptor(acceleratorPreemptor);
        return widget;
    }
}
