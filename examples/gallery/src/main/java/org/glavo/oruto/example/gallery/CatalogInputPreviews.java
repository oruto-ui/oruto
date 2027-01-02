package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.Autocomplete;
import org.glavo.oruto.widgets.AutocompleteOption;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.NumberField;
import org.glavo.oruto.widgets.NumberFieldStepMode;
import org.glavo.oruto.widgets.PasswordField;
import org.glavo.oruto.widgets.PinInput;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.TagInput;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.editor.TextArea;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.osk.OSKKeyboard;
import org.glavo.oruto.widgets.osk.OSKLayouts;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;

/// Input control previews for the widget catalog.
@NotNullByDefault
final class CatalogInputPreviews {
    /// Static helpers only.
    private CatalogInputPreviews() {}

    /// Card preview for TextField.
    static WidgetSpec textFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var val = Signal.of("Oruto UI");
        return TextField.controlled(val, v -> {
            val.set(v);
            ctx.onEvent().accept("TextField: " + v);
        }).placeholder("Enter text…").clearable(true).disabled(ctx.disabled());
    }

    /// Detail preview for TextField sizes, icons, read-only, and invalid states.
    static WidgetSpec textFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var val = Signal.of("Workspace");
        return col(
                caption("Standard / Icons / Validation / Read-Only"),
                TextField.controlled(val, val::set).leadingIcon(StandardIcon.SEARCH).clearable(true)
                        .placeholder("Search…").disabled(ctx.disabled()),
                TextField.of("Invalid value").invalid(true).trailingIcon(StandardIcon.INFO).disabled(ctx.disabled()),
                TextField.of("Read-only text").readOnly(true).disabled(ctx.disabled()),
                caption("Sizes (S / M / L)"),
                col(
                        TextField.of("Small").size(ControlSize.S).disabled(ctx.disabled()),
                        TextField.of("Medium").size(ControlSize.M).disabled(ctx.disabled()),
                        TextField.of("Large").size(ControlSize.L).disabled(ctx.disabled())));
    }

    /// Card preview for PasswordField.
    static WidgetSpec passwordFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var secret = Signal.of("s3cr3t!");
        return PasswordField.controlled(secret, secret::set)
                .placeholder("Password…").disabled(ctx.disabled());
    }

    /// Detail preview for PasswordField.
    static WidgetSpec passwordFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var secret = Signal.of("oruto-token-2027");
        return col(
                caption("Masked Input with Toggleable Reveal"),
                PasswordField.controlled(secret, v -> {
                    secret.set(v);
                    ctx.onEvent().accept("Password length=" + v.length());
                }).placeholder("Enter passphrase…").disabled(ctx.disabled()),
                caption("Invalid State"),
                PasswordField.of("weak").invalid(true).disabled(ctx.disabled()));
    }

    /// Card preview for NumberField.
    static WidgetSpec numberFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var num = Signal.ofDouble(128.0);
        return NumberField.controlled(num, v -> {
            num.set(v);
            ctx.onEvent().accept("NumberField: " + v);
        }).range(0, 4096).step(16).suffix(" px").evaluateExpressions(true).disabled(ctx.disabled());
    }

    /// Detail preview for NumberField arithmetic expressions, adaptive step, and cursor-digit stepping.
    static WidgetSpec numberFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var width = Signal.ofDouble(1920.0);
        var opacity = Signal.ofDouble(85.0);
        var frequency = Signal.ofDouble(25.5);
        return col(
                caption("Expression Evaluation (try typing 1920/2)"),
                NumberField.controlled(width, v -> {
                    width.set(v);
                    ctx.onEvent().accept("Width=" + v);
                }).range(1, 8192).step(10).adaptiveStep(true).evaluateExpressions(true)
                        .suffix(" px").disabled(ctx.disabled()),
                caption("Percentage with Fraction Digits"),
                NumberField.controlled(opacity, opacity::set)
                        .range(0, 100).step(0.5).fractionDigits(1, 2).suffix(" %").disabled(ctx.disabled()),
                caption("HMI Cursor-Digit Mode (Left/Right select digit, Up/Down step 10^k)"),
                NumberField.controlled(frequency, frequency::set)
                        .range(0, 9999.999)
                        .stepMode(NumberFieldStepMode.CURSOR_DIGIT)
                        .fixedWidthDigits(4, 3)
                        .suffix(" Hz")
                        .disabled(ctx.disabled()));
    }

    /// Card preview for SearchField.
    static WidgetSpec searchFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        var q = Signal.of("");
        return SearchField.controlled(q, v -> {
            q.set(v);
            ctx.onEvent().accept("Search: " + v);
        }).placeholder("Filter items…").disabled(ctx.disabled());
    }

    /// Detail preview for SearchField across sizes.
    static WidgetSpec searchFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var q = Signal.of("ThemeScope");
        return col(
                SearchField.controlled(q, q::set).size(ControlSize.S).placeholder("Small search…").disabled(ctx.disabled()),
                SearchField.controlled(q, q::set).size(ControlSize.M).placeholder("Medium search…").disabled(ctx.disabled()),
                SearchField.controlled(q, q::set).size(ControlSize.L).placeholder("Large search…").disabled(ctx.disabled()));
    }

    /// Card preview for TextArea.
    static WidgetSpec textAreaCard(CatalogPreviewContext ctx, StudioMessages m) {
        var body = Signal.of("Multi-line editable text inside ThemeScope.");
        return TextArea.controlled(body, body::set)
                .rows(3).placeholder("Write notes…").disabled(ctx.disabled());
    }

    /// Detail preview for TextArea with character counter and auto-resize.
    static WidgetSpec textAreaDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var body = Signal.of("Oruto renders sharp vector text across horizontal, RTL, and vertical scripts.");
        return col(
                caption("Character Counter & Max Length"),
                TextArea.controlled(body, v -> {
                    body.set(v);
                    ctx.onEvent().accept("TextArea chars=" + v.length());
                }).rows(4).maxLength(200).showCharacterCount(true).disabled(ctx.disabled()),
                caption("Read-Only"),
                TextArea.of("Immutable preview text").rows(2).readOnly(true).disabled(ctx.disabled()));
    }

    /// Card preview for Autocomplete.
    static WidgetSpec autocompleteCard(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of(
                AutocompleteOption.of("oruto", "Oruto Default"),
                AutocompleteOption.of("s2", "Spectrum 2"),
                AutocompleteOption.of("m3", "Material 3"),
                AutocompleteOption.of("f2", "Fluent 2"));
        return Autocomplete.of(items, "m3").disabled(ctx.disabled());
    }

    /// Detail preview for Autocomplete with grouped suggestions.
    static WidgetSpec autocompleteDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var items = List.of(
                AutocompleteOption.grouped("d3d11", "Direct3D 11", "Windows"),
                AutocompleteOption.grouped("metal", "Metal", "macOS"),
                AutocompleteOption.grouped("vulkan", "Vulkan", "Cross-Platform"),
                AutocompleteOption.grouped("webgpu", "WebGPU", "Web"),
                AutocompleteOption.grouped("cpu", "CPU Rasterizer", "Fallback"));
        var chosen = Signal.of((@Nullable String) "vulkan");
        return col(
                caption("Grouped Suggestions"),
                Autocomplete.controlled(items, chosen, next -> {
                    chosen.set(next);
                    ctx.onEvent().accept("Autocomplete: " + next);
                }).disabled(ctx.disabled()));
    }

    /// Card preview for ComboBox.
    static WidgetSpec comboBoxCard(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("Balanced");
        return ComboBox.controlled(List.of("Compact", "Balanced", "Spacious"), v -> v, selected, v -> {
            selected.set(v);
            ctx.onEvent().accept("ComboBox: " + v);
        }).disabled(ctx.disabled());
    }

    /// Detail preview for ComboBox sizes.
    static WidgetSpec comboBoxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var selected = Signal.of("Vulkan");
        var options = List.of("Direct3D 11", "Metal", "Vulkan", "OpenGL", "CPU");
        return col(
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()),
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()),
                ComboBox.controlled(options, v -> v, selected, selected::set).disabled(ctx.disabled()));
    }

    /// Card preview for FormField.
    static WidgetSpec formFieldCard(CatalogPreviewContext ctx, StudioMessages m) {
        return FormField.of("Workspace name", TextField.of("oruto-app").disabled(ctx.disabled()))
                .helperText("Visible in the window titlebar.")
                .required(true);
    }

    /// Detail preview for FormField helper and reactive error states.
    static WidgetSpec formFieldDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var showError = Signal.ofBoolean(false);
        return col(
                ToggleSwitch.controlled("Show validation error", showError, showError::set),
                FormField.of("Package ID", TextField.of("org.glavo.demo").invalid(showError).disabled(ctx.disabled()))
                        .required(true)
                        .description("Lowercase reverse-DNS identifier.")
                        .error(Signal.computed(() -> showError.get() ? "Package ID is already registered." : null)));
    }

    /// Card preview for OSKKeyboard.
    static WidgetSpec oskKeyboardCard(CatalogPreviewContext ctx, StudioMessages m) {
        return mutedText("Embedded QWERTY & Numeric virtual keyboard (open Detail to type).");
    }

    /// Detail preview for OSKKeyboard bound to a live local TextField.
    static WidgetSpec oskKeyboardDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var numeric = Signal.ofBoolean(false);
        return () -> {
            var targetRef = new @Nullable TextInputClient[1];
            WidgetSpec field = () -> {
                var widget = (TextFieldWidget) TextField.of("").placeholder("Tap keys below…")
                        .disabled(ctx.disabled()).materialize();
                targetRef[0] = widget.input();
                return widget;
            };
            var toggle = ToggleSwitch.controlled("Numeric layout", numeric, numeric::set);
            var keyboard = Switch.of(Signal.computed(numeric::get), isNum -> OSKKeyboard.of(() -> targetRef[0])
                    .layout(isNum ? OSKLayouts.numeric() : OSKLayouts.qwerty())
                    .onDismiss(() -> ctx.onEvent().accept("OSK dismiss pressed")));
            return col(field, toggle, frame(keyboard)).materialize();
        };
    }

    /// Card preview for TagInput.
    static WidgetSpec tagInputCard(CatalogPreviewContext ctx, StudioMessages m) {
        var tags = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.of("java", "oruto", "ui"));
        return TagInput.controlled(tags, next -> {
            tags.set(next);
            ctx.onEvent().accept("Tags: " + next);
        }).placeholder("Add tag…").disabled(ctx.disabled());
    }

    /// Detail preview for TagInput with delimiter parsing, max tags, validation, and suggestions.
    static WidgetSpec tagInputDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var tags = Signal.<@org.jetbrains.annotations.Unmodifiable List<String>>of(List.of("desktop", "gpu"));
        var presets = List.of("java", "kotlin", "vulkan", "metal", "opengl", "wayland", "fluent2", "material3");
        return col(
                caption("Free-Form Entry (Comma / Enter / Paste / Backspace)"),
                TagInput.controlled(tags, next -> {
                    tags.set(next);
                    ctx.onEvent().accept("Tags: " + next);
                }).placeholder("Type or paste a, b, c…")
                        .delimiters(",;")
                        .maxTags(6)
                        .validator(t -> t.length() < 2 ? "Use at least 2 characters." : null)
                        .suggestions(q -> presets.stream()
                                .filter(p -> q.isBlank() || p.contains(q.toLowerCase(java.util.Locale.ROOT)))
                                .limit(5).toList())
                        .disabled(ctx.disabled()),
                mutedText("Try pasting \"alpha, beta\" or pressing Backspace on an empty buffer."));
    }

    /// Card preview for PinInput.
    static WidgetSpec pinInputCard(CatalogPreviewContext ctx, StudioMessages m) {
        var pin = Signal.of("482");
        return PinInput.controlled(6, pin, next -> {
            pin.set(next);
            ctx.onEvent().accept("PIN: " + next);
        }).groupSize(3).placeholder('○').disabled(ctx.disabled());
    }

    /// Detail preview for PinInput with masking, error highlight, and alphanumeric modes.
    static WidgetSpec pinInputDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var otp = Signal.of("1234");
        var secret = Signal.of("9042");
        var error = Signal.ofBoolean(false);
        return col(
                caption("Grouped 6-Digit OTP"),
                PinInput.controlled(6, otp, otp::set)
                        .groupSize(3)
                        .placeholder('○')
                        .error(error)
                        .onComplete(code -> ctx.onEvent().accept("OTP complete: " + code))
                        .disabled(ctx.disabled()),
                ToggleSwitch.controlled("Show error state", error, error::set),
                caption("Masked 4-Digit PIN"),
                PinInput.controlled(4, secret, secret::set).masked(true).disabled(ctx.disabled()));
    }
}
