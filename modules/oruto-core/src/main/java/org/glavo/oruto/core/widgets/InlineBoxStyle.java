package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.scene.Brush;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Decorative box styling applied to an inline {@link TextSpan} (such as code pills, mentions, or tags).
///
/// Inline padding is reserved directly during text layout so surrounding words never collide with
/// box chrome while UTF-16 caret and copy-paste offsets remain untouched.
///
/// @param background      optional background fill brush
/// @param borderColor     optional border stroke color
/// @param borderWidth     non-negative border stroke width in logical units
/// @param cornerRadii     corner radii applied according to {@code decorationBreak}
/// @param paddingInline   horizontal breathing room reserved on both ends of the span
/// @param paddingBlock    vertical expansion applied around the text selection fragment
/// @param decorationBreak whether wrapped fragments slice or clone borders and corner radii
@NotNullByDefault
public record InlineBoxStyle(
        @Nullable Brush background,
        @Nullable Color borderColor,
        float borderWidth,
        CornerRadii cornerRadii,
        float paddingInline,
        float paddingBlock,
        BoxDecorationBreak decorationBreak
) {
    /// Validates finite non-negative dimensions and non-null geometry/break policy.
    public InlineBoxStyle {
        if (!(borderWidth >= 0f) || !Float.isFinite(borderWidth)) {
            throw new IllegalArgumentException("Border width must be finite and non-negative: " + borderWidth);
        }
        if (!(paddingInline >= 0f) || !Float.isFinite(paddingInline)) {
            throw new IllegalArgumentException("Inline padding must be finite and non-negative: " + paddingInline);
        }
        if (!(paddingBlock >= 0f) || !Float.isFinite(paddingBlock)) {
            throw new IllegalArgumentException("Block padding must be finite and non-negative: " + paddingBlock);
        }
        Objects.requireNonNull(cornerRadii, "cornerRadii");
        Objects.requireNonNull(decorationBreak, "decorationBreak");
    }

    /// Creates a filled rounded pill style without a border using {@link BoxDecorationBreak#SLICE}.
    public static InlineBoxStyle pill(Color background, float padInline, float padBlock, float radius) {
        return new InlineBoxStyle(
                Brush.solid(Objects.requireNonNull(background, "background")),
                null,
                0f,
                CornerRadii.all(radius),
                padInline,
                padBlock,
                BoxDecorationBreak.SLICE
        );
    }

    /// Creates an inline code chip style with a subtle 1dp border and rounded corners.
    public static InlineBoxStyle code(Color background, Color border, float radius) {
        return new InlineBoxStyle(
                Brush.solid(Objects.requireNonNull(background, "background")),
                Objects.requireNonNull(border, "border"),
                1f,
                CornerRadii.all(radius),
                4f,
                1f,
                BoxDecorationBreak.SLICE
        );
    }

    /// Returns a copy with updated {@link BoxDecorationBreak}.
    public InlineBoxStyle decorationBreak(BoxDecorationBreak mode) {
        return new InlineBoxStyle(background, borderColor, borderWidth, cornerRadii,
                paddingInline, paddingBlock, Objects.requireNonNull(mode, "mode"));
    }

    /// Returns a copy with updated padding.
    public InlineBoxStyle padding(float inline, float block) {
        return new InlineBoxStyle(background, borderColor, borderWidth, cornerRadii,
                inline, block, decorationBreak);
    }

    /// Returns a copy with updated border color and width.
    public InlineBoxStyle border(@Nullable Color color, float width) {
        return new InlineBoxStyle(background, color, width, cornerRadii,
                paddingInline, paddingBlock, decorationBreak);
    }

    /// Returns a copy with updated corner radii.
    public InlineBoxStyle cornerRadii(CornerRadii radii) {
        return new InlineBoxStyle(background, borderColor, borderWidth,
                Objects.requireNonNull(radii, "radii"), paddingInline, paddingBlock, decorationBreak);
    }
}
