package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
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
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.controller.ConfirmButtonPolicy;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-vector Lookless badge displaying a physical gamepad button, analog axis, or semantic navigation action,
/// adapting live to {@link Environment#CONTROLLER_GLYPH_STYLE} and {@link Environment#CONFIRM_BUTTON_POLICY}.
@NotNullByDefault
public final class ControllerGlyphWidget extends ThemedControl<ControllerGlyphWidget> {
    /// Shared no-op interaction behavior for non-interactive glyphs.
    private static final ControlBehavior<ControllerGlyphWidget> BEHAVIOR = new ControlBehavior<>() {};
    /// Shared stateless vector skin.
    private static final ControlSkin<ControllerGlyphWidget> SKIN = new Skin();

    /// Semantic action target when created from a {@link UINavigationAction}.
    private final @Nullable UINavigationAction action;
    /// Physical button target when created from a {@link GamepadButton}.
    private final @Nullable GamepadButton button;
    /// Analog axis target when created from a {@link GamepadAxis}.
    private final @Nullable GamepadAxis axis;
    /// Logical badge height in dp.
    private float size = 20f;
    /// Optional explicit glyph style override.
    private @Nullable ControllerGlyphStyle styleOverride;
    /// Optional explicit confirm-button policy override.
    private @Nullable ConfirmButtonPolicy policyOverride;

    /// Creates a glyph widget bound to a semantic action, physical button, or analog axis.
    private ControllerGlyphWidget(@Nullable UINavigationAction action,
                                  @Nullable GamepadButton button,
                                  @Nullable GamepadAxis axis) {
        super(BEHAVIOR, SKIN);
        this.action = action;
        this.button = button;
        this.axis = axis;
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a glyph resolving {@code action} against the active glyph style and confirm policy.
    public static ControllerGlyphWidget of(UINavigationAction action) {
        return new ControllerGlyphWidget(Objects.requireNonNull(action, "action"), null, null);
    }

    /// Creates a glyph displaying physical {@code button} for the active glyph style.
    public static ControllerGlyphWidget of(GamepadButton button) {
        return new ControllerGlyphWidget(null, Objects.requireNonNull(button, "button"), null);
    }

    /// Creates a glyph displaying analog {@code axis} (such as triggers or sticks) for the active glyph style.
    public static ControllerGlyphWidget of(GamepadAxis axis) {
        return new ControllerGlyphWidget(null, null, Objects.requireNonNull(axis, "axis"));
    }

    /// Sets the logical badge height in dp (clamped to positive finite values).
    public ControllerGlyphWidget size(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException("Glyph size must be finite and positive: " + value);
        }
        if (Float.compare(this.size, value) != 0) {
            this.size = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Returns the logical badge height in dp.
    public float size() {
        return size;
    }

    /// Overrides {@link Environment#CONTROLLER_GLYPH_STYLE} for this glyph, or clears when {@code null}.
    public ControllerGlyphWidget styleOverride(@Nullable ControllerGlyphStyle style) {
        checkMutation();
        if (this.styleOverride != style) {
            this.styleOverride = style;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Overrides {@link Environment#CONFIRM_BUTTON_POLICY} for this glyph, or clears when {@code null}.
    public ControllerGlyphWidget policyOverride(@Nullable ConfirmButtonPolicy policy) {
        checkMutation();
        if (this.policyOverride != policy) {
            this.policyOverride = policy;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
        }
        return this;
    }

    /// Subscribes to environment glyph style and confirm policy updates while mounted.
    @Override
    protected void onMount() {
        super.onMount();
        watchLayout(() -> {
            if (styleOverride == null) environment().get(Environment.CONTROLLER_GLYPH_STYLE);
            if (policyOverride == null) environment().get(Environment.CONFIRM_BUTTON_POLICY);
        });
    }

    /// Exposes this glyph as a decorative/informational image node.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.IMAGE;
    }

    /// Exposes the dynamically resolved button legend without mutating tree state during layout.
    @Override
    public String semanticName() {
        return resolvedLabel();
    }

    /// Resolves the effective glyph style from override or inherited environment.
    public ControllerGlyphStyle resolvedGlyphStyle() {
        if (styleOverride != null) return styleOverride;
        return environment().get(Environment.CONTROLLER_GLYPH_STYLE);
    }

    /// Resolves the effective confirm-button policy from override or inherited environment.
    public ConfirmButtonPolicy resolvedConfirmPolicy() {
        if (policyOverride != null) return policyOverride;
        return environment().get(Environment.CONFIRM_BUTTON_POLICY);
    }

    /// Resolves the physical button represented by this glyph, or {@code null} for axis/step actions.
    public @Nullable GamepadButton resolvedButton() {
        if (button != null) return button;
        if (axis != null) return null;
        assert action != null;
        var style = resolvedGlyphStyle();
        boolean eastConfirm = resolvedConfirmPolicy().resolve(style) == ConfirmButtonPolicy.EAST_CONFIRM;
        return switch (action) {
            case CONFIRM -> eastConfirm ? GamepadButton.EAST : GamepadButton.SOUTH;
            case CANCEL -> eastConfirm ? GamepadButton.SOUTH : GamepadButton.EAST;
            case SECONDARY -> GamepadButton.WEST;
            case TERTIARY -> GamepadButton.NORTH;
            case PAGE_PREV -> GamepadButton.LEFT_SHOULDER;
            case PAGE_NEXT -> GamepadButton.RIGHT_SHOULDER;
            case MENU -> GamepadButton.START;
            case VIEW -> GamepadButton.BACK;
            case UP -> GamepadButton.DPAD_UP;
            case DOWN -> GamepadButton.DPAD_DOWN;
            case LEFT -> GamepadButton.DPAD_LEFT;
            case RIGHT -> GamepadButton.DPAD_RIGHT;
            case STEP_PREV, STEP_NEXT -> null;
        };
    }

    /// Returns the human-readable button label for the resolved style and confirm policy.
    public String resolvedLabel() {
        var style = resolvedGlyphStyle();
        if (axis != null) {
            return labelForAxis(axis, style);
        }
        @Nullable var btn = resolvedButton();
        if (btn == null) {
            return action == UINavigationAction.STEP_PREV ? "<" : ">";
        }
        return labelFor(btn, style);
    }

    /// Maps one analog axis and controller family to its canonical printed legend.
    static String labelForAxis(GamepadAxis axis, ControllerGlyphStyle style) {
        return switch (axis) {
            case LEFT_TRIGGER -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "L2";
                case NINTENDO -> "ZL";
                case XBOX, GENERIC -> "LT";
            };
            case RIGHT_TRIGGER -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "R2";
                case NINTENDO -> "ZR";
                case XBOX, GENERIC -> "RT";
            };
            case LEFT_X, LEFT_Y -> "L";
            case RIGHT_X, RIGHT_Y -> "R";
        };
    }

    /// Maps one physical button and controller family to its canonical printed legend.
    static String labelFor(GamepadButton button, ControllerGlyphStyle style) {
        return switch (button) {
            case DPAD_UP -> "\u2191";
            case DPAD_DOWN -> "\u2193";
            case DPAD_LEFT -> "\u2190";
            case DPAD_RIGHT -> "\u2192";
            case SOUTH -> switch (style) {
                case PLAYSTATION -> "\u00d7";
                case NINTENDO -> "B";
                case XBOX, STEAM_DECK, GENERIC -> "A";
            };
            case EAST -> switch (style) {
                case PLAYSTATION -> "\u25cb";
                case NINTENDO -> "A";
                case XBOX, STEAM_DECK, GENERIC -> "B";
            };
            case WEST -> switch (style) {
                case PLAYSTATION -> "\u25a1";
                case NINTENDO -> "Y";
                case XBOX, STEAM_DECK, GENERIC -> "X";
            };
            case NORTH -> switch (style) {
                case PLAYSTATION -> "\u25b3";
                case NINTENDO -> "X";
                case XBOX, STEAM_DECK, GENERIC -> "Y";
            };
            case LEFT_SHOULDER -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "L1";
                case NINTENDO -> "L";
                case XBOX, GENERIC -> "LB";
            };
            case RIGHT_SHOULDER -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "R1";
                case NINTENDO -> "R";
                case XBOX, GENERIC -> "RB";
            };
            case START -> switch (style) {
                case PLAYSTATION -> "OPT";
                case NINTENDO -> "+";
                case XBOX, STEAM_DECK, GENERIC -> "\u2630";
            };
            case BACK -> switch (style) {
                case PLAYSTATION -> "CRT";
                case NINTENDO -> "-";
                case XBOX, STEAM_DECK, GENERIC -> "\u29c9";
            };
            case GUIDE -> switch (style) {
                case PLAYSTATION -> "PS";
                case NINTENDO -> "H";
                case STEAM_DECK -> "STM";
                case XBOX, GENERIC -> "G";
            };
            case LEFT_STICK -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "L3";
                case NINTENDO, XBOX, GENERIC -> "LS";
            };
            case RIGHT_STICK -> switch (style) {
                case PLAYSTATION, STEAM_DECK -> "R3";
                case NINTENDO, XBOX, GENERIC -> "RS";
            };
            case MISC1 -> "M";
            case PADDLE1 -> "P1";
            case PADDLE2 -> "P2";
            case PADDLE3 -> "P3";
            case PADDLE4 -> "P4";
        };
    }

    /// Returns whether {@code button} is rendered as a circular face badge.
    private static boolean isFaceButton(@Nullable GamepadButton button) {
        return button == GamepadButton.SOUTH || button == GamepadButton.EAST
                || button == GamepadButton.WEST || button == GamepadButton.NORTH;
    }

    /// Returns whether {@code button} is rendered as a directional D-pad cross.
    private static boolean isDpad(@Nullable GamepadButton button) {
        return button == GamepadButton.DPAD_UP || button == GamepadButton.DPAD_DOWN
                || button == GamepadButton.DPAD_LEFT || button == GamepadButton.DPAD_RIGHT;
    }

    /// Returns whether {@code axis} is a shoulder trigger rendered with a curved trigger outline.
    private static boolean isTrigger(@Nullable GamepadAxis axis) {
        return axis == GamepadAxis.LEFT_TRIGGER || axis == GamepadAxis.RIGHT_TRIGGER;
    }

    /// Stateless vector skin drawing crisp badges across Xbox, PlayStation, Nintendo, Steam Deck, and Generic styles.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ControllerGlyphWidget> {
        /// Precompiled normalized 16x16 vector symbols so badges stay sharp even without symbol glyphs in fonts.
        private static final Path CROSS_PATH = crossPath();
        private static final Path SQUARE_PATH = squarePath();
        private static final Path TRIANGLE_PATH = trianglePath();
        private static final Path MENU_PATH = menuPath();
        private static final Path VIEW_PATH = viewPath();
        private static final Path PLUS_PATH = plusPath();
        private static final Path MINUS_PATH = minusPath();
        private static final Path PREV_PATH = chevronPath(true);
        private static final Path NEXT_PATH = chevronPath(false);

        /// Sizes face buttons and D-pad badges as squares and multi-character pills proportionally wider.
        @Override
        public LayoutMetrics measure(ControllerGlyphWidget c, LayoutContext cx, BoxConstraints limits) {
            @Nullable var btn = c.resolvedButton();
            String label = c.resolvedLabel();
            float h = c.size;
            float w;
            if (c.axis != null) {
                w = label.length() >= 2 ? h * 1.4f : h;
            } else if (isFaceButton(btn) || isDpad(btn) || btn == GamepadButton.START || btn == GamepadButton.BACK
                    || btn == null) {
                w = (btn == GamepadButton.START || btn == GamepadButton.BACK)
                        && c.resolvedGlyphStyle() == ControllerGlyphStyle.PLAYSTATION ? h * 1.65f : h;
            } else {
                w = label.length() >= 3 ? h * 1.75f : label.length() == 2 ? h * 1.4f : h;
            }
            var constrained = limits.constrain(new Size(w, h));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Paints the badge surface, border, and crisp symbol/label.
        @Override
        public void paint(ControllerGlyphWidget c, Canvas canvas, Rect bounds, float scale) {
            if (bounds.isEmpty()) return;
            var style = c.resolvedGlyphStyle();
            @Nullable var btn = c.resolvedButton();
            var palette = c.theme().palette();
            boolean ePaper = c.environment().get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER;
            boolean highContrast = c.environment().get(Environment.HIGH_CONTRAST);
            boolean plain = ePaper || highContrast;

            Color bg = plain ? palette.surface() : palette.surfaceElevated();
            Color border = plain ? palette.borderStrong() : palette.border();
            Color ink = palette.textPrimary();

            if (!plain && isFaceButton(btn) && btn != null) {
                Color accent = faceAccent(btn, style);
                if (accent != Color.TRANSPARENT) {
                    border = accent;
                    ink = accent;
                }
            }

            float stroke = Math.max(1f, Math.min(bounds.width(), bounds.height()) * 0.085f);
            if (isDpad(btn) && btn != null) {
                paintDpad(canvas, bounds, btn, bg, border, palette.accent(), stroke, plain);
                return;
            }

            if (isFaceButton(btn)) {
                float r = Math.min(bounds.width(), bounds.height()) * 0.5f - stroke * 0.5f;
                canvas.fillCircle(bounds.centerX(), bounds.centerY(), r, Brush.solid(bg));
                canvas.strokeCircle(bounds.centerX(), bounds.centerY(), r, stroke, Brush.solid(border));
            } else if (isTrigger(c.axis)) {
                float topRadius = bounds.height() * 0.42f;
                float botRadius = bounds.height() * 0.16f;
                var rr = RoundedRect.of(bounds.inset(stroke * 0.5f, stroke * 0.5f),
                        new CornerRadii(topRadius, topRadius, botRadius, botRadius));
                canvas.fillRoundedRect(rr, Brush.solid(bg));
                canvas.strokeRoundedRect(rr, stroke, Brush.solid(border));
            } else {
                var rr = SkinDrawing.rounded(bounds.inset(stroke * 0.5f, stroke * 0.5f),
                        bounds.height() * 0.28f);
                canvas.fillRoundedRect(rr, Brush.solid(bg));
                canvas.strokeRoundedRect(rr, stroke, Brush.solid(border));
            }

            if (style == ControllerGlyphStyle.PLAYSTATION && isFaceButton(btn) && btn != null) {
                switch (btn) {
                    case SOUTH -> paintNormalized(canvas, bounds, CROSS_PATH, ink, stroke * 1.15f, 0.52f);
                    case EAST -> canvas.strokeCircle(bounds.centerX(), bounds.centerY(),
                            Math.min(bounds.width(), bounds.height()) * 0.24f, stroke * 1.15f, Brush.solid(ink));
                    case WEST -> paintNormalized(canvas, bounds, SQUARE_PATH, ink, stroke * 1.1f, 0.52f);
                    case NORTH -> paintNormalized(canvas, bounds, TRIANGLE_PATH, ink, stroke * 1.1f, 0.54f);
                    default -> {}
                }
                return;
            }
            if (btn == GamepadButton.START && style != ControllerGlyphStyle.PLAYSTATION) {
                paintNormalized(canvas, bounds, style == ControllerGlyphStyle.NINTENDO ? PLUS_PATH : MENU_PATH,
                        ink, stroke * 1.1f, 0.55f);
                return;
            }
            if (btn == GamepadButton.BACK && style != ControllerGlyphStyle.PLAYSTATION) {
                paintNormalized(canvas, bounds, style == ControllerGlyphStyle.NINTENDO ? MINUS_PATH : VIEW_PATH,
                        ink, stroke * 1.05f, 0.56f);
                return;
            }
            if (btn == null && c.axis == null) {
                paintNormalized(canvas, bounds, c.action == UINavigationAction.STEP_PREV ? PREV_PATH : NEXT_PATH,
                        ink, stroke * 1.15f, 0.52f);
                return;
            }

            String label = c.resolvedLabel();
            float fontSize = Math.max(8f, bounds.height() * (label.length() >= 3 ? 0.38f : label.length() == 2 ? 0.44f : 0.54f));
            var shaped = c.shapeText(label, 700, WritingMode.HORIZONTAL_TB, fontSize);
            SkinDrawing.centered(canvas, bounds, shaped, ink);
        }

        /// Paints a compact vector D-pad cross highlighting the active cardinal arm.
        private static void paintDpad(Canvas canvas, Rect b, GamepadButton dir, Color bg, Color border,
                                      Color active, float stroke, boolean plain) {
            float arm = Math.min(b.width(), b.height()) * 0.30f;
            float cx = b.centerX();
            float cy = b.centerY();
            var vert = RoundedRect.of(new Rect(cx - arm * 0.5f, b.y() + stroke, arm, b.height() - stroke * 2f),
                    CornerRadii.all(arm * 0.22f));
            var horiz = RoundedRect.of(new Rect(b.x() + stroke, cy - arm * 0.5f, b.width() - stroke * 2f, arm),
                    CornerRadii.all(arm * 0.22f));
            canvas.fillRoundedRect(vert, Brush.solid(bg));
            canvas.fillRoundedRect(horiz, Brush.solid(bg));
            canvas.strokeRoundedRect(vert, stroke, Brush.solid(border));
            canvas.strokeRoundedRect(horiz, stroke, Brush.solid(border));
            Color hi = plain ? border : active;
            float seg = b.height() * 0.26f;
            var highlight = switch (dir) {
                case DPAD_UP -> new Rect(cx - arm * 0.32f, b.y() + stroke * 1.5f, arm * 0.64f, seg);
                case DPAD_DOWN -> new Rect(cx - arm * 0.32f, b.maxY() - stroke * 1.5f - seg, arm * 0.64f, seg);
                case DPAD_LEFT -> new Rect(b.x() + stroke * 1.5f, cy - arm * 0.32f, seg, arm * 0.64f);
                default -> new Rect(b.maxX() - stroke * 1.5f - seg, cy - arm * 0.32f, seg, arm * 0.64f);
            };
            canvas.fillRoundedRect(RoundedRect.of(highlight, CornerRadii.all(arm * 0.14f)), Brush.solid(hi));
        }

        /// Returns subtle iconic colors for Xbox and PlayStation face buttons on standard displays.
        private static Color faceAccent(GamepadButton btn, ControllerGlyphStyle style) {
            return switch (style) {
                case XBOX -> switch (btn) {
                    case SOUTH -> Color.argb8(0xff2e9e44);
                    case EAST -> Color.argb8(0xffd64545);
                    case WEST -> Color.argb8(0xff2b7de9);
                    case NORTH -> Color.argb8(0xffd19d17);
                    default -> Color.TRANSPARENT;
                };
                case PLAYSTATION -> switch (btn) {
                    case SOUTH -> Color.argb8(0xff4c7be8);
                    case EAST -> Color.argb8(0xffe05252);
                    case WEST -> Color.argb8(0xffd66bb8);
                    case NORTH -> Color.argb8(0xff38b087);
                    default -> Color.TRANSPARENT;
                };
                default -> Color.TRANSPARENT;
            };
        }

        /// Strokes a normalized 16x16 path scaled into the inner badge fraction.
        private static void paintNormalized(Canvas canvas, Rect bounds, Path path, Color color,
                                            float strokeWidth, float fillFraction) {
            float target = Math.min(bounds.width(), bounds.height()) * fillFraction;
            float scale = target / 16f;
            var matrix = new Affine(scale, 0, bounds.centerX() - 8f * scale,
                    0, scale, bounds.centerY() - 8f * scale);
            canvas.withTransform(matrix, cv -> cv.strokePath(path,
                    Stroke.width(strokeWidth / scale).capRound().joinRound(), Brush.solid(color)));
        }

        private static Path crossPath() {
            var p = Path.builder();
            p.moveTo(3, 3);
            p.lineTo(13, 13);
            p.moveTo(13, 3);
            p.lineTo(3, 13);
            return p.build();
        }

        private static Path squarePath() {
            var p = Path.builder();
            p.moveTo(3, 3);
            p.lineTo(13, 3);
            p.lineTo(13, 13);
            p.lineTo(3, 13);
            p.closePath();
            return p.build();
        }

        private static Path trianglePath() {
            var p = Path.builder();
            p.moveTo(8, 2.5f);
            p.lineTo(14, 13.5f);
            p.lineTo(2, 13.5f);
            p.closePath();
            return p.build();
        }

        private static Path menuPath() {
            var p = Path.builder();
            p.moveTo(2.5f, 4);
            p.lineTo(13.5f, 4);
            p.moveTo(2.5f, 8);
            p.lineTo(13.5f, 8);
            p.moveTo(2.5f, 12);
            p.lineTo(13.5f, 12);
            return p.build();
        }

        private static Path viewPath() {
            var p = Path.builder();
            p.moveTo(2, 2.5f);
            p.lineTo(10.5f, 2.5f);
            p.lineTo(10.5f, 10.5f);
            p.lineTo(2, 10.5f);
            p.closePath();
            p.moveTo(5.5f, 13.5f);
            p.lineTo(14, 13.5f);
            p.lineTo(14, 5.5f);
            return p.build();
        }

        private static Path plusPath() {
            var p = Path.builder();
            p.moveTo(8, 3);
            p.lineTo(8, 13);
            p.moveTo(3, 8);
            p.lineTo(13, 8);
            return p.build();
        }

        private static Path minusPath() {
            var p = Path.builder();
            p.moveTo(3, 8);
            p.lineTo(13, 8);
            return p.build();
        }

        private static Path chevronPath(boolean left) {
            var p = Path.builder();
            if (left) {
                p.moveTo(10.5f, 3);
                p.lineTo(5, 8);
                p.lineTo(10.5f, 13);
            } else {
                p.moveTo(5.5f, 3);
                p.lineTo(11, 8);
                p.lineTo(5.5f, 13);
            }
            return p.build();
        }
    }
}
