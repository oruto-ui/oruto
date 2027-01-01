package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.widgets.icon.*;
import java.util.*;
import org.glavo.oruto.core.layout.*;
import org.jetbrains.annotations.*;

/// Persistent in-flow notification with optional action and dismissal.
@NotNullByDefault
public final class InlineAlertWidget extends Component {
    private final Tone tone;
    private final String title;
    private final String message;
    private @Nullable StandardIcon icon;
    private @Nullable Widget action;
    private @Nullable Runnable dismiss;

    private InlineAlertWidget(Tone tone, String title, String message) {
        this.tone = tone;
        this.title = title;
        this.message = message;
        icon = defaultIcon(tone);
        semanticName(title);
    }

    private static @Nullable StandardIcon defaultIcon(Tone tone) {
        return switch (tone) {
            case INFORMATIVE -> StandardIcon.INFO;
            case POSITIVE -> StandardIcon.SUCCESS;
            case WARNING -> StandardIcon.WARNING;
            case NEGATIVE -> StandardIcon.ERROR;
            default -> null;
        };
    }

    private static org.glavo.oruto.base.color.Color softFill(Tone tone, Theme theme) {
        var p = theme.palette();
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? p.surface()
                : p.surface().lerpOklab(SkinDrawing.tone(tone, p), 0.12f);
    }

    private static org.glavo.oruto.base.color.Color softBorder(Tone tone, Theme theme) {
        var p = theme.palette();
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? SkinDrawing.tone(tone, p)
                : p.borderSubtle().lerpOklab(SkinDrawing.tone(tone, p), 0.32f);
    }

    public static InlineAlertWidget of(Tone tone, String title) { return of(tone, title, ""); }
    public static InlineAlertWidget of(Tone tone, String title, String message) { return new InlineAlertWidget(tone, title, message); }
    public InlineAlertWidget icon(@Nullable StandardIcon value) { checkBeforeMount(); icon = value; return this; }
    public InlineAlertWidget action(String label, Runnable onClick) {
        checkBeforeMount();
        action = ActionButtonWidget.of(label, onClick).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        return this;
    }
    /// Sets an arbitrary trailing action widget on the alert banner.
    public InlineAlertWidget action(@Nullable Widget widget) {
        checkBeforeMount();
        action = widget;
        return this;
    }
    public InlineAlertWidget dismissible(Runnable onDismiss) { checkBeforeMount(); dismiss = onDismiss; return this; }

    @Override public SemanticRole semanticRole() {
        return tone == Tone.WARNING || tone == Tone.NEGATIVE ? SemanticRole.ALERT : SemanticRole.STATUS;
    }

    private Theme theme() { return Theme.from(environment()); }

    @Override protected Widget build(BuildContext cx) {
        var items = new ArrayList<Widget>();
        if (icon != null) items.add(IconWidget.of(icon).size(16).style(s -> s.bind(StyleKey.FOREGROUND,
                () -> SkinDrawing.tone(tone, theme().palette()))));
        var heading = FormFieldWidget.caption(environment(), () -> title);
        heading.style(s -> s.fontSize(13).fontWeight(600).bind(StyleKey.FOREGROUND, () -> theme().palette().textPrimary()));
        var copy = FlexWidget.create(FlexDirection.BLOCK).gap(3);
        if (message.isEmpty()) copy.children(heading);
        else {
            var body = FormFieldWidget.caption(environment(), () -> message);
            body.style(s -> s.fontSize(12.5f).bind(StyleKey.FOREGROUND, () -> theme().palette().textSecondary()));
            copy.children(heading, body);
        }
        items.add(FlexLayoutData.grow(1).applyTo(copy));
        if (action != null) items.add(new ContentSlotWidget(action));
        if (dismiss != null) items.add(ActionButtonWidget.of("", dismiss).size(ControlSize.S)
                .controlStyle(ControlStyle.QUIET).leadingIcon(StandardIcon.CLOSE).semanticName("Dismiss"));
        var row = FlexWidget.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
        var card = BoxWidget.create().child(row).style(s -> s.paddingInline(12).paddingBlock(10).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(theme().metrics().radiusMd()))
                .bind(StyleKey.SHADOW, () -> theme().metrics().alertShadow())
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(softFill(tone, theme())))
                .bind(StyleKey.BORDER_COLOR, () -> softBorder(tone, theme())));
        var bar = BoxWidget.create().style(s -> s.rounded(1.5f).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(SkinDrawing.tone(tone, theme().palette()))));
        return new Banner(card, bar);
    }

    @NotNullByDefault
    private static final class Banner extends ContainerWidget {
        Banner(Widget card, Widget bar) { children(card, bar); }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var card = children().getFirst();
            var bar = children().getLast();
            var result = cx.layout(card, limits);
            cx.place(card, 0, 0);
            boolean vertical = cx.writingMode().isVertical();
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float length = Math.max(0, result.blockSize(cx.writingMode()) - 12);
            cx.layout(bar, BoxConstraints.tightFor(vertical ? length : 3, vertical ? 3 : length));
            cx.place(bar, vertical ? 6 : rtl ? result.width() - 3 : 0, vertical ? 0 : 6);
            return result;
        }

        /// Delegates intrinsic sizing to the banner card.
        @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
            return cx.intrinsic(children().getFirst());
        }
    }
}
