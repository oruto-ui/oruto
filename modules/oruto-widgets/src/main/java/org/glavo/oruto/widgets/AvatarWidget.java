package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Identity avatar rendering clipped images, custom/derived OKLCH gradient monograms, optional rings,
/// and reactive presence status badges.
@NotNullByDefault
public final class AvatarWidget extends ThemedControl<AvatarWidget> {
    /// Passive behavior because avatars are non-interactive unless wrapped in a button.
    @NotNullByDefault
    private static final class Passive implements ControlBehavior<AvatarWidget> {}

    /// Reactive display name used for semantic label, initials fallback, and deterministic hue hashing.
    private final ReadableSignal<String> nameSource;
    /// Optional explicit initials override.
    private @Nullable ReadableSignal<String> initialsOverride;
    /// Optional image resource id rendered instead of monogram initials.
    private @Nullable ImageResourceId imageId;
    /// Reactive start gradient (or solid fill) color.
    private final @Nullable ReadableSignal<Color> startSource;
    /// Reactive end gradient color (null when derived or solid).
    private final @Nullable ReadableSignal<Color> endSource;
    /// True when explicitly constructed with a solid single color.
    private final boolean solidFill;
    /// Reactive presence badge status.
    private ReadableSignal<AvatarStatus> statusSource = Signal.of(AvatarStatus.NONE);
    /// Logical edge length in dp.
    private float size = 36f;
    /// Outer silhouette.
    private AvatarShape shape = AvatarShape.CIRCLE;
    /// Optional cutout ring supplier separating the status dot from its background surface.
    private @Nullable Supplier<Color> statusRingColor;
    /// Whether an outer separator/selection border ring is painted.
    private boolean ringEnabled;
    /// Optional outer ring color supplier.
    private @Nullable Supplier<Color> ringColor;

    /// Initializes shared avatar state.
    private AvatarWidget(ReadableSignal<String> nameSource, @Nullable ImageResourceId imageId,
                   @Nullable ReadableSignal<Color> startSource, @Nullable ReadableSignal<Color> endSource,
                   boolean solidFill) {
        super(new Passive(), new Skin());
        this.nameSource = Objects.requireNonNull(nameSource);
        this.imageId = imageId;
        this.startSource = startSource;
        this.endSource = endSource;
        this.solidFill = solidFill;
        focusable(false);
        touchSlopEnabled(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        hitShape(org.glavo.oruto.core.input.HitShape.inscribedCircle());
    }

    /// Creates an avatar with auto-extracted initials and a deterministic OKLCH two-stop gradient derived from `name`.
    public static AvatarWidget of(String name) {
        Objects.requireNonNull(name);
        return new AvatarWidget(Signal.of(name), null, null, null, false);
    }

    /// Creates an avatar with auto-extracted initials and an explicit solid fill color.
    public static AvatarWidget of(String name, Color background) {
        Objects.requireNonNull(name);
        Objects.requireNonNull(background);
        return new AvatarWidget(Signal.of(name), null, Signal.of(background), null, true);
    }

    /// Creates an avatar with auto-extracted initials and an explicit diagonal two-stop gradient.
    public static AvatarWidget gradient(String name, Color start, Color end) {
        Objects.requireNonNull(name);
        Objects.requireNonNull(start);
        Objects.requireNonNull(end);
        return new AvatarWidget(Signal.of(name), null, Signal.of(start), Signal.of(end), false);
    }

    /// Creates an image avatar falling back cleanly to monogram initials when `image` is null.
    public static AvatarWidget image(@Nullable ImageResourceId image, String fallbackName) {
        Objects.requireNonNull(fallbackName);
        return new AvatarWidget(Signal.of(fallbackName), image, null, null, false);
    }

    /// Creates a reactive avatar bound directly to live name and gradient signals for recycled list cells and headers.
    public static AvatarWidget reactive(ReadableSignal<String> name, @Nullable ReadableSignal<Color> start,
                                  @Nullable ReadableSignal<Color> end) {
        Objects.requireNonNull(name);
        return new AvatarWidget(name, null, start, end, start != null && end == null);
    }

    /// Overrides automatically extracted monogram initials with explicit text.
    public AvatarWidget initials(String explicitInitials) {
        return initials(Signal.of(Objects.requireNonNull(explicitInitials)));
    }

    /// Binds explicit monogram initials reactively.
    public AvatarWidget initials(ReadableSignal<String> explicitInitials) {
        checkMutation();
        initialsOverride = Objects.requireNonNull(explicitInitials);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the logical edge length in dp.
    public AvatarWidget size(float logicalPx) {
        checkMutation();
        if (!(logicalPx > 0f) || !Float.isFinite(logicalPx)) {
            throw new IllegalArgumentException("Avatar size must be finite and positive");
        }
        size = logicalPx;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Maps standard control sizes (`S=24`, `M=36`, `L=48`, `XL=64`).
    public AvatarWidget size(ControlSize value) {
        return size(switch (Objects.requireNonNull(value)) {
            case S -> 24f;
            case M -> 36f;
            case L -> 48f;
            case XL -> 64f;
        });
    }

    /// Selects the outer clip silhouette.
    public AvatarWidget shape(AvatarShape value) {
        checkMutation();
        shape = Objects.requireNonNull(value);
        hitShape(shape == AvatarShape.CIRCLE ? org.glavo.oruto.core.input.HitShape.inscribedCircle() : null);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets a static presence status indicator dot.
    public AvatarWidget status(AvatarStatus value) {
        return status(Signal.of(Objects.requireNonNull(value)));
    }

    /// Binds a reactive presence status indicator dot without rebuilding the widget.
    public AvatarWidget status(ReadableSignal<AvatarStatus> value) {
        checkMutation();
        statusSource = Objects.requireNonNull(value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Overrides the cutout ring color surrounding the status dot.
    public AvatarWidget statusRingColor(@Nullable Color color) {
        checkMutation();
        statusRingColor = color == null ? null : () -> color;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Dynamically resolves the cutout ring color surrounding the status dot.
    public AvatarWidget statusRingColor(Supplier<Color> color) {
        checkMutation();
        statusRingColor = Objects.requireNonNull(color);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables the outer border ring.
    public AvatarWidget ring(boolean enabled) {
        checkMutation();
        ringEnabled = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit color for the outer border ring and enables it.
    public AvatarWidget ringColor(@Nullable Color color) {
        checkMutation();
        ringColor = color == null ? null : () -> color;
        if (color != null) ringEnabled = true;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Dynamically resolves the outer border ring color and enables it.
    public AvatarWidget ringColor(Supplier<Color> color) {
        checkMutation();
        ringColor = Objects.requireNonNull(color);
        ringEnabled = true;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the configured logical edge length.
    public float size() {
        return size;
    }

    /// Returns the outer silhouette shape.
    public AvatarShape shape() {
        return shape;
    }

    /// Returns the active presence status.
    public AvatarStatus status() {
        return statusSource.peek();
    }

    /// Returns the current display name.
    public String displayName() {
        return nameSource.peek();
    }

    /// Returns the monogram text currently displayed.
    public String initials() {
        return monogram();
    }

    /// Returns the monogram text currently displayed.
    String monogram() {
        if (initialsOverride != null) return initialsOverride.peek();
        return extractInitials(nameSource.peek());
    }

    /// Shapes monogram text using the control's inherited font chain.
    private @Nullable org.glavo.oruto.text.TextLayoutResult shapeText(String text, float fontSize, float weight) {
        return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
    }

    /// Extracts concise monogram initials: single character for CJK/Kana/Hangul names,
    /// first+last initials for multi-word Latin names, or first 2 uppercase chars for single words.
    static String extractInitials(String name) {
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return "?";
        int firstCp = trimmed.codePointAt(0);
        if (isEastAsianScript(firstCp)) {
            return new String(Character.toChars(firstCp));
        }
        String[] parts = trimmed.split("[\\s\\-_]+");
        var valid = new java.util.ArrayList<String>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) valid.add(part);
        }
        if (valid.isEmpty()) return "?";
        if (valid.size() >= 2) {
            int a = valid.getFirst().codePointAt(0);
            int b = valid.getLast().codePointAt(0);
            return (new String(Character.toChars(a)) + new String(Character.toChars(b))).toUpperCase(Locale.ROOT);
        }
        String single = valid.getFirst();
        int cp0 = single.codePointAt(0);
        int len0 = Character.charCount(cp0);
        if (single.length() > len0) {
            int cp1 = single.codePointAt(len0);
            return (new String(Character.toChars(cp0)) + new String(Character.toChars(cp1))).toUpperCase(Locale.ROOT);
        }
        return new String(Character.toChars(cp0)).toUpperCase(Locale.ROOT);
    }

    /// Detects CJK ideographs, Hiragana, Katakana, and Hangul syllables.
    private static boolean isEastAsianScript(int cp) {
        if (Character.isIdeographic(cp)) return true;
        var block = Character.UnicodeBlock.of(cp);
        return block == Character.UnicodeBlock.HIRAGANA
                || block == Character.UnicodeBlock.KATAKANA
                || block == Character.UnicodeBlock.HANGUL_SYLLABLES
                || block == Character.UnicodeBlock.HANGUL_JAMO;
    }

    /// Derives a harmonious two-stop OKLCH gradient deterministically from `name`.
    static Color[] derivedGradient(String name) {
        int hash = 0x811c9dc5;
        for (int i = 0; i < name.length(); i++) {
            hash ^= name.charAt(i);
            hash *= 0x01000193;
        }
        float hue = Math.floorMod(hash, 360);
        Color start = Color.oklch(0.62f, 0.16f, hue, 1f).toSRGB();
        Color end = Color.oklch(0.52f, 0.18f, (hue + 32f) % 360f, 1f).toSRGB();
        return new Color[]{
                Color.srgb(Math.clamp(start.c0(), 0f, 1f), Math.clamp(start.c1(), 0f, 1f), Math.clamp(start.c2(), 0f, 1f)),
                Color.srgb(Math.clamp(end.c0(), 0f, 1f), Math.clamp(end.c1(), 0f, 1f), Math.clamp(end.c2(), 0f, 1f))
        };
    }

    /// Watches bound signals for paint updates without rebuilding the tree.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            nameSource.get();
            if (initialsOverride != null) initialsOverride.get();
            if (startSource != null) startSource.get();
            if (endSource != null) endSource.get();
            if (ringColor != null) ringColor.get();
            if (statusRingColor != null) statusRingColor.get();
            statusSource.get();
        });
    }

    /// Avatars expose no moving hit-test subparts.
    @Override public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Exposes group semantics with the user's display name for assistive technologies.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Publishes the live display name when no explicit override was set.
    @Override public @Nullable String semanticName() {
        @Nullable String explicit = super.semanticName();
        return explicit != null && !explicit.isEmpty() ? explicit : nameSource.peek();
    }

    /// Computes outer rounded rectangle matching circle or rounded-square shape.
    private static RoundedRect outline(Rect box, float d, AvatarShape shape) {
        float x = box.centerX() - d * 0.5f;
        float y = box.centerY() - d * 0.5f;
        float radius = shape == AvatarShape.CIRCLE ? d * 0.5f : Math.max(4f, d * 0.22f);
        return RoundedRect.of(x, y, d, d, radius);
    }

    /// Draws the clipped background/image, centered monogram, optional outer ring, and presence dot.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<AvatarWidget> {
        /// Cached shaped monogram avoiding per-paint shaping.
        private @Nullable String cachedText;
        /// Cached font size for {@link #cachedLayout}.
        private float cachedSize;
        /// Cached monogram layout.
        private @Nullable org.glavo.oruto.text.TextLayoutResult cachedLayout;

        /// Reserves a square matching the requested diameter.
        @Override public LayoutMetrics measure(AvatarWidget c, LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(c.size, c.size));
            return LayoutMetrics.of(s.width(), s.height());
        }

        /// Paints avatar layers strictly with vector fills, images, and shaped monograms.
        @Override public void paint(AvatarWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float d = Math.min(box.width(), box.height());
            float inset = c.ringEnabled ? 1f : 0f;
            float innerD = Math.max(1f, d - inset * 2f);
            RoundedRect clipShape = outline(box, innerD, c.shape);

            // Background fill (solid, explicit gradient, or deterministic OKLCH gradient).
            Brush fill;
            if (c.solidFill && c.startSource != null) {
                fill = Brush.solid(c.startSource.peek());
            } else if (c.startSource != null && c.endSource != null) {
                var b = clipShape.bounds();
                fill = Gradient.linear(b.x(), b.y(), b.maxX(), b.maxY(),
                        c.startSource.peek(), c.endSource.peek());
            } else {
                Color[] pair = derivedGradient(c.nameSource.peek());
                var b = clipShape.bounds();
                fill = Gradient.linear(b.x(), b.y(), b.maxX(), b.maxY(), pair[0], pair[1]);
            }

            if (c.imageId != null) {
                ImageResourceId id = c.imageId;
                canvas.withClip(clipShape, clip -> clip.drawImage(id, clipShape.bounds(), null, ImageSampling.LINEAR, 1f));
            } else {
                canvas.fillRoundedRect(clipShape, fill);
                String text = c.monogram();
                float fontSize = Math.max(8f, innerD * 0.36f);
                if (!text.equals(cachedText) || fontSize != cachedSize) {
                    cachedLayout = c.shapeText(text, fontSize, 600f);
                    cachedText = text;
                    cachedSize = fontSize;
                }
                var label = cachedLayout;
                if (label != null) {
                    canvas.drawGlyphRuns(label.glyphRuns(),
                            box.centerX() - label.extent().width() * 0.5f,
                            box.centerY() - label.extent().height() * 0.5f,
                            Brush.solid(Color.WHITE));
                }
            }

            if (c.ringEnabled) {
                Color ring = c.ringColor != null ? c.ringColor.get() : p.surface();
                canvas.strokeRoundedRect(clipShape, 2f, Brush.solid(ring));
            }

            AvatarStatus status = c.statusSource.peek();
            if (status != AvatarStatus.NONE) {
                float dotR = Math.clamp(d * 0.135f, 2.5f, 5f);
                float ringPad = d <= 26f ? 1.2f : 1.75f;
                float r = innerD * 0.5f;
                float maxOffset = Math.max(0f, d * 0.5f - (dotR + ringPad) - 0.25f);
                float offset = c.shape == AvatarShape.CIRCLE
                        ? Math.min(r * 0.707f, maxOffset)
                        : Math.max(0f, r - dotR * 0.65f);
                boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float dx = rtl ? box.centerX() - offset : box.centerX() + offset;
                float dy = box.centerY() + offset;
                Color dotColor = switch (status) {
                    case ONLINE -> p.positive();
                    case AWAY -> p.notice();
                    case BUSY -> p.negative();
                    case OFFLINE, NONE -> p.textDisabled();
                };
                Color cutout = c.statusRingColor != null ? c.statusRingColor.get() : p.surface();
                canvas.fillCircle(dx, dy, dotR + ringPad, Brush.solid(cutout));
                canvas.fillCircle(dx, dy, dotR, Brush.solid(dotColor));
            }
        }
    }
}
