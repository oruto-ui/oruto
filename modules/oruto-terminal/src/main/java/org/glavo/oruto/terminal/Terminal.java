package org.glavo.oruto.terminal;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TerminalWidget}.
@NotNullByDefault
public final class Terminal extends AbstractWidgetSpec<Terminal> {
    /// Attached terminal session.
    private final TerminalSession session;
    /// Optional session ownership toggle.
    private final @Nullable Boolean owned;
    /// Optional explicit color scheme.
    private final @Nullable TerminalColorScheme colorScheme;
    /// Optional monospace font family.
    private final @Nullable String fontFamily;
    /// Optional em size in logical units.
    private final @Nullable Float fontSize;
    /// Optional clipboard policy.
    private final @Nullable TerminalClipboardPolicy clipboardPolicy;
    /// Optional hyperlink activation callback.
    private final @Nullable Consumer<String> onLinkClick;
    /// Optional cursor blink half-cycle interval.
    private final @Nullable Duration cursorBlinkInterval;

    /// Full immutable constructor.
    private Terminal(
            WidgetModifiers modifiers,
            TerminalSession session,
            @Nullable Boolean owned,
            @Nullable TerminalColorScheme colorScheme,
            @Nullable String fontFamily,
            @Nullable Float fontSize,
            @Nullable TerminalClipboardPolicy clipboardPolicy,
            @Nullable Consumer<String> onLinkClick,
            @Nullable Duration cursorBlinkInterval
    ) {
        super(modifiers);
        this.session = Objects.requireNonNull(session, "session");
        this.owned = owned;
        this.colorScheme = colorScheme;
        this.fontFamily = fontFamily;
        this.fontSize = fontSize;
        this.clipboardPolicy = clipboardPolicy;
        this.onLinkClick = onLinkClick;
        this.cursorBlinkInterval = cursorBlinkInterval;
    }

    /// Creates a declarative terminal surface bound to {@code session}.
    public static Terminal of(TerminalSession session) {
        return new Terminal(WidgetModifiers.EMPTY, session, null, null, null, null, null, null, null);
    }

    @Override
    protected Terminal withModifiers(WidgetModifiers next) {
        return new Terminal(next, session, owned, colorScheme, fontFamily, fontSize,
                clipboardPolicy, onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy controlling whether unmounting closes {@code session}.
    public Terminal owned(boolean value) {
        return new Terminal(modifiers, session, value, colorScheme, fontFamily, fontSize,
                clipboardPolicy, onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy setting an explicit terminal palette.
    public Terminal colorScheme(TerminalColorScheme scheme) {
        return new Terminal(modifiers, session, owned, Objects.requireNonNull(scheme, "scheme"),
                fontFamily, fontSize, clipboardPolicy, onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy setting the terminal font family.
    public Terminal fontFamily(String family) {
        return new Terminal(modifiers, session, owned, colorScheme,
                Objects.requireNonNull(family, "family"), fontSize, clipboardPolicy, onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy setting the logical font size.
    public Terminal fontSize(float size) {
        return new Terminal(modifiers, session, owned, colorScheme, fontFamily, size,
                clipboardPolicy, onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy configuring clipboard OSC/paste policy.
    public Terminal clipboardPolicy(TerminalClipboardPolicy policy) {
        return new Terminal(modifiers, session, owned, colorScheme, fontFamily, fontSize,
                Objects.requireNonNull(policy, "policy"), onLinkClick, cursorBlinkInterval);
    }

    /// Returns a copy registering an explicit hyperlink click handler.
    public Terminal onLinkClick(Consumer<String> listener) {
        return new Terminal(modifiers, session, owned, colorScheme, fontFamily, fontSize,
                clipboardPolicy, Objects.requireNonNull(listener, "listener"), cursorBlinkInterval);
    }

    /// Returns a copy setting cursor blink half-cycle duration.
    public Terminal cursorBlinkInterval(Duration interval) {
        return new Terminal(modifiers, session, owned, colorScheme, fontFamily, fontSize,
                clipboardPolicy, onLinkClick, Objects.requireNonNull(interval, "interval"));
    }

    @Override
    protected Widget createWidget() {
        var view = TerminalWidget.of(session);
        if (owned != null) view.owned(owned);
        if (colorScheme != null) view.colorScheme(colorScheme);
        if (fontFamily != null) view.fontFamily(fontFamily);
        if (fontSize != null) view.fontSize(fontSize);
        if (clipboardPolicy != null) view.clipboardPolicy(clipboardPolicy);
        if (onLinkClick != null) view.onLinkClick(onLinkClick);
        if (cursorBlinkInterval != null) view.cursorBlinkInterval(cursorBlinkInterval);
        return view;
    }
}
