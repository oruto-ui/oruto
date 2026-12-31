package org.glavo.oruto.core.input;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Structured single- or multi-step (`1..4` chord) keyboard shortcut declaration supporting both
/// hardware-positional ({@link PhysicalKey}) and layout-dependent ({@link LogicalKey}) matching,
/// driving dispatch, tooltip hints, menu labels, and semantics.
@NotNullByDefault
public record KeyboardAccelerator(
        @Unmodifiable List<KeyChord> steps,
        AcceleratorScope scope) {
    /// Maximum supported chord count per sequence.
    public static final int MAX_SEQUENCE_LENGTH = 4;

    /// Validates step bounds and freezes the step list.
    public KeyboardAccelerator {
        steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        Objects.requireNonNull(scope, "scope");
        if (steps.isEmpty() || steps.size() > MAX_SEQUENCE_LENGTH) {
            throw new IllegalArgumentException(
                    "Accelerator step count must be in [1, " + MAX_SEQUENCE_LENGTH + "], got " + steps.size());
        }
    }

    /// Creates a window-scoped single-step shortcut using the platform primary modifier (`Ctrl` or `Cmd`).
    public static KeyboardAccelerator primary(PhysicalKey key) {
        return new KeyboardAccelerator(List.of(KeyChord.primary(key)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step layout-dependent shortcut using the platform primary modifier.
    public static KeyboardAccelerator primaryChar(char ch) {
        return character(ch, ModifierSpec.PRIMARY);
    }

    /// Creates a window-scoped single-step layout-dependent character shortcut.
    public static KeyboardAccelerator character(char ch, ModifierSpec modifierSpec) {
        return new KeyboardAccelerator(List.of(KeyChord.character(ch, modifierSpec)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step shortcut using `Primary+Shift`.
    public static KeyboardAccelerator primaryShift(PhysicalKey key) {
        return new KeyboardAccelerator(List.of(KeyChord.primaryShift(key)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step shortcut using `Primary+Alt`.
    public static KeyboardAccelerator primaryAlt(PhysicalKey key) {
        return new KeyboardAccelerator(List.of(KeyChord.primaryAlt(key)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step shortcut with explicit modifier flags.
    public static KeyboardAccelerator of(PhysicalKey key, int modifiersMask) {
        return new KeyboardAccelerator(List.of(KeyChord.of(key, modifiersMask)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step shortcut backed by a three-state {@link ModifierSpec}.
    public static KeyboardAccelerator of(PhysicalKey key, ModifierSpec modifierSpec) {
        return new KeyboardAccelerator(List.of(KeyChord.of(key, modifierSpec)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped single-step unmodified shortcut (for function or navigation keys).
    public static KeyboardAccelerator of(PhysicalKey key) {
        return new KeyboardAccelerator(List.of(KeyChord.of(key)), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped sequence from `1..4` {@link KeyChord} steps.
    public static KeyboardAccelerator sequence(KeyChord... steps) {
        Objects.requireNonNull(steps, "steps");
        return new KeyboardAccelerator(List.of(steps), AcceleratorScope.WINDOW);
    }

    /// Creates a window-scoped sequence from a non-empty list of `1..4` {@link KeyChord} steps.
    public static KeyboardAccelerator sequence(List<KeyChord> steps) {
        return new KeyboardAccelerator(steps, AcceleratorScope.WINDOW);
    }

    /// Returns the first step's target for single-step callers.
    public KeyTarget target() {
        return steps.getFirst().target();
    }

    /// Returns the first step's modifier spec for single-step callers.
    public ModifierSpec modifierSpec() {
        return steps.getFirst().modifierSpec();
    }

    /// Returns the leading chord of this shortcut.
    public KeyChord firstStep() {
        return steps.getFirst();
    }

    /// Returns the number of chords in this sequence (`1..4`).
    public int stepCount() {
        return steps.size();
    }

    /// Reports whether this accelerator requires multiple sequential chords.
    public boolean isMultiStep() {
        return steps.size() > 1;
    }

    /// Appends another chord step to produce a multi-step accelerator.
    public KeyboardAccelerator then(KeyChord nextStep) {
        Objects.requireNonNull(nextStep, "nextStep");
        if (steps.size() >= MAX_SEQUENCE_LENGTH) {
            throw new IllegalArgumentException("Cannot exceed " + MAX_SEQUENCE_LENGTH + " chords in a key sequence");
        }
        var combined = new ArrayList<KeyChord>(steps.size() + 1);
        combined.addAll(steps);
        combined.add(nextStep);
        return new KeyboardAccelerator(combined, scope);
    }

    /// Appends all steps from {@code next} to produce a multi-step accelerator.
    public KeyboardAccelerator then(KeyboardAccelerator next) {
        Objects.requireNonNull(next, "next");
        if (steps.size() + next.steps.size() > MAX_SEQUENCE_LENGTH) {
            throw new IllegalArgumentException("Cannot exceed " + MAX_SEQUENCE_LENGTH + " chords in a key sequence");
        }
        var combined = new ArrayList<KeyChord>(steps.size() + next.steps.size());
        combined.addAll(steps);
        combined.addAll(next.steps);
        return new KeyboardAccelerator(combined, scope);
    }

    /// Appends an unmodified physical key as the next step in this sequence.
    public KeyboardAccelerator then(PhysicalKey unmodifiedKey) {
        return then(KeyChord.of(unmodifiedKey));
    }

    /// Returns a copy targeting {@code scope}.
    public KeyboardAccelerator withScope(AcceleratorScope scope) {
        return this.scope == scope ? this : new KeyboardAccelerator(steps, scope);
    }

    /// Replaces the first step of this accelerator.
    private KeyboardAccelerator withFirstStep(KeyChord updated) {
        if (steps.size() == 1) return new KeyboardAccelerator(List.of(updated), scope);
        var copy = new ArrayList<>(steps);
        copy.set(0, updated);
        return new KeyboardAccelerator(copy, scope);
    }

    /// Returns a copy overriding the Shift modifier match state of the first step.
    public KeyboardAccelerator withShift(ModifierMatch match) {
        return withFirstStep(steps.getFirst().withShift(match));
    }

    /// Returns a copy overriding the Ctrl modifier match state of the first step.
    public KeyboardAccelerator withCtrl(ModifierMatch match) {
        return withFirstStep(steps.getFirst().withCtrl(match));
    }

    /// Returns a copy overriding the Alt modifier match state of the first step.
    public KeyboardAccelerator withAlt(ModifierMatch match) {
        return withFirstStep(steps.getFirst().withAlt(match));
    }

    /// Returns a copy overriding the Meta modifier match state of the first step.
    public KeyboardAccelerator withMeta(ModifierMatch match) {
        return withFirstStep(steps.getFirst().withMeta(match));
    }

    /// Resolves the exact required modifier bitmask for the first step under a host's primary modifier.
    public int effectiveModifiers(int primaryModifierMask) {
        return steps.getFirst().effectiveModifiers(primaryModifierMask);
    }

    /// Reports whether {@code event} directly activates a single-step accelerator under {@code primaryModifierMask}.
    public boolean matches(KeyEvent event, int primaryModifierMask) {
        return steps.size() == 1 && steps.getFirst().matches(event, primaryModifierMask);
    }

    /// Evaluates a prefix plus current key-down event against this accelerator's chord sequence.
    public SequenceMatch matchSequence(List<KeyEvent> prefixAndCurrent, int primaryModifierMask) {
        Objects.requireNonNull(prefixAndCurrent, "prefixAndCurrent");
        int count = prefixAndCurrent.size();
        if (count == 0 || count > steps.size()) return SequenceMatch.NO_MATCH;
        for (int i = 0; i < count; i++) {
            if (!steps.get(i).matches(prefixAndCurrent.get(i), primaryModifierMask)) {
                return SequenceMatch.NO_MATCH;
            }
        }
        return count == steps.size() ? SequenceMatch.EXACT_MATCH : SequenceMatch.PARTIAL_MATCH;
    }

    /// Formats a human-readable shortcut label (`Ctrl+K, Ctrl+C` on Windows/Linux or `⌘K ⌘C` on macOS).
    public String formatDisplay(int primaryModifierMask, boolean macSymbols) {
        if (steps.size() == 1) return steps.getFirst().formatDisplay(primaryModifierMask, macSymbols);
        String delimiter = macSymbols ? " " : ", ";
        var sb = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            if (i > 0) sb.append(delimiter);
            sb.append(steps.get(i).formatDisplay(primaryModifierMask, macSymbols));
        }
        return sb.toString();
    }

    /// Formats a standardized accessibility accelerator string (`Control+K, Control+C`).
    public String formatA11y(int primaryModifierMask) {
        if (steps.size() == 1) return steps.getFirst().formatA11y(primaryModifierMask);
        var sb = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(steps.get(i).formatA11y(primaryModifierMask));
        }
        return sb.toString();
    }

    /// Returns whether the first chord is a bare or Shift-only printable key that would collide with text entry.
    public boolean isBarePrintable(int primaryModifierMask) {
        return steps.getFirst().isBarePrintable(primaryModifierMask);
    }

    /// Formats a {@link PhysicalKey} into a concise display label.
    public static String formatKey(PhysicalKey key) {
        String name = key.name();
        if (name.startsWith("DIGIT_")) return name.substring(6);
        if (name.startsWith("NUMPAD_") && name.length() == 8 && Character.isDigit(name.charAt(7))) {
            return "Num" + name.charAt(7);
        }
        return switch (key) {
            case ENTER -> "Enter";
            case ESCAPE -> "Esc";
            case SPACE -> "Space";
            case TAB -> "Tab";
            case BACKSPACE -> "Backspace";
            case DELETE -> "Delete";
            case INSERT -> "Insert";
            case HOME -> "Home";
            case END -> "End";
            case LEFT -> "Left";
            case RIGHT -> "Right";
            case UP -> "Up";
            case DOWN -> "Down";
            case PAGE_UP -> "PageUp";
            case PAGE_DOWN -> "PageDown";
            case BACKQUOTE -> "`";
            case MINUS -> "-";
            case EQUAL -> "=";
            case BRACKET_LEFT -> "[";
            case BRACKET_RIGHT -> "]";
            case BACKSLASH -> "\\";
            case SEMICOLON -> ";";
            case QUOTE -> "'";
            case COMMA -> ",";
            case PERIOD -> ".";
            case SLASH -> "/";
            case NUMPAD_ADD -> "Num+";
            case NUMPAD_SUBTRACT -> "Num-";
            case NUMPAD_MULTIPLY -> "Num*";
            case NUMPAD_DIVIDE -> "Num/";
            case NUMPAD_DECIMAL -> "Num.";
            case NUMPAD_COMMA -> "Num,";
            case NUMPAD_ENTER -> "NumEnter";
            case NUMPAD_EQUAL -> "Num=";
            case PRINT_SCREEN -> "PrintScreen";
            case CAPS_LOCK -> "CapsLock";
            case NUM_LOCK -> "NumLock";
            case SCROLL_LOCK -> "ScrollLock";
            case PAUSE -> "Pause";
            case CONTEXT_MENU -> "Menu";
            case HELP -> "Help";
            case MEDIA_PLAY_PAUSE -> "Play/Pause";
            case MEDIA_STOP -> "Stop";
            case MEDIA_TRACK_NEXT -> "Next";
            case MEDIA_TRACK_PREVIOUS -> "Prev";
            case AUDIO_VOLUME_UP -> "Vol+";
            case AUDIO_VOLUME_DOWN -> "Vol-";
            case AUDIO_VOLUME_MUTE -> "Mute";
            case BROWSER_BACK -> "Back";
            case BROWSER_FORWARD -> "Forward";
            case BROWSER_REFRESH -> "Refresh";
            case BROWSER_STOP -> "BrowserStop";
            case BROWSER_SEARCH -> "Search";
            case BROWSER_FAVORITES -> "Favorites";
            case BROWSER_HOME -> "BrowserHome";
            default -> name;
        };
    }
}
