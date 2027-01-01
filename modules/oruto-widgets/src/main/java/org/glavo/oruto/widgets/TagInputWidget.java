package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.WrapWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Free-form inline pill-tag input combining removable {@link TagWidget} chips inside a
/// {@link WrapWidget} alongside a chromeless inline {@link TextInput}, supporting delimiter
/// commits, paste splitting, Backspace removal, duplicate/count/validator checks, and optional
/// anchored autocomplete suggestions via {@link PopoverWidget} ({@link AnchoredOverlayLayout}).
@NotNullByDefault
public final class TagInputWidget extends Component {
    /// Minimum inline width reserved for the trailing editor buffer.
    private static final float MIN_EDITOR_WIDTH = 80f;

    /// Owned tag list signal when uncontrolled.
    private final @Nullable Signal<@Unmodifiable List<String>> localTags;
    /// Authoritative tag list signal (local or external).
    private final ReadableSignal<@Unmodifiable List<String>> tagsSignal;
    /// Change callback fired whenever tags are added or removed.
    private @Nullable Consumer<@Unmodifiable List<String>> onChange;
    /// Owned inline text buffer signal.
    private final Signal<String> draft = Signal.of("");
    /// Inline borderless text editor.
    private final TextInput input;
    /// Reactive validation error message displayed beneath the frame when non-null.
    private final Signal<@Nullable String> errorText = Signal.of(null);
    /// Reactive boolean flag mirroring whether {@link #errorText} is non-null.
    private final BooleanSignal hasError = Signal.ofBoolean(false);
    /// Whether the optional suggestion popover is currently open.
    private final BooleanSignal popupOpen = Signal.ofBoolean(false);
    /// Placeholder text displayed when no tags and empty draft.
    private @Nullable String placeholder;
    /// Characters triggering token commit and paste splitting.
    private String delimiters = ",";
    /// Whether blurring the inline editor commits non-empty draft text.
    private boolean commitOnBlur = true;
    /// Whether duplicate tag values are permitted.
    private boolean allowDuplicates;
    /// Maximum allowed tag count ({@code <= 0} means unlimited).
    private int maxTags;
    /// Optional token validator returning an error message string, or {@code null} when valid.
    private @Nullable Function<String, @Nullable String> validator;
    /// Optional suggestion provider populating the anchored dropdown popup.
    private @Nullable Function<String, @Unmodifiable List<String>> suggestions;
    /// Whether edits are blocked while tags remain visible.
    private boolean readOnly;
    /// Control sizing density.
    private ControlSize size = ControlSize.M;
    /// Guards programmatic draft clearing against recursive delimiter parsing.
    private boolean suppressInputParsing;
    /// Latest suggestion list snapshot for keyboard/click selection.
    private @Unmodifiable List<String> currentSuggestions = List.of();
    /// Retained wrap container holding removable tag chips followed by {@link #editorBox}.
    private final WrapWidget wrap = WrapWidget.create()
            .mainAxisGap(6f).crossAxisGap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    /// Retained wrapper around {@link #input} so focus survives tag additions and removals.
    private @Nullable Widget editorBox;
    /// Last tag snapshot rendered into {@link #wrap}.
    private @Nullable @Unmodifiable List<String> renderedTags;
    /// Cached root frame widget.
    private @Nullable Widget frame;

    /// Constructs a tag input widget.
    private TagInputWidget(@Nullable Signal<@Unmodifiable List<String>> localTags,
                           ReadableSignal<@Unmodifiable List<String>> tagsSignal,
                           @Nullable Consumer<@Unmodifiable List<String>> onChange) {
        this.localTags = localTags;
        this.tagsSignal = Objects.requireNonNull(tagsSignal, "tagsSignal");
        this.onChange = onChange;
        this.input = TextInput.controlled(draft, this::handleDraftChange).chromeless(true);
        this.input.onSubmit(this::commitDraft);
        this.input.onBlur(() -> {
            if (commitOnBlur && !draft.peek().isBlank() && canEdit()) {
                commitDraft();
            }
            popupOpen.set(false);
        });
        this.input.style(s -> s.bind(StyleKey.FONT_SIZE, () -> Theme.from(input.environment()).fontSize(size)));
        onKey(EventPhase.CAPTURING, this::handleKey);
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && canEdit()) {
                focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
            }
        });
    }

    /// Creates an uncontrolled tag input initialized with {@code initialTags}.
    public static TagInputWidget of(List<String> initialTags) {
        var local = Signal.<@Unmodifiable List<String>>of(List.copyOf(Objects.requireNonNull(initialTags, "initialTags")));
        return new TagInputWidget(local, local, null);
    }

    /// Creates a controlled tag input bound to {@code tags} and {@code onChange}.
    public static TagInputWidget controlled(ReadableSignal<@Unmodifiable List<String>> tags,
                                            Consumer<@Unmodifiable List<String>> onChange) {
        return new TagInputWidget(null, Objects.requireNonNull(tags, "tags"),
                Objects.requireNonNull(onChange, "onChange"));
    }

    /// Returns the underlying inline {@link TextInput}.
    public TextInput input() {
        return input;
    }

    /// Returns the current committed tag list snapshot.
    public @Unmodifiable List<String> tags() {
        return tagsSignal.peek();
    }

    /// Returns the current validation error message, or {@code null} when valid.
    public @Nullable String validationError() {
        return errorText.peek();
    }

    /// Sets placeholder text shown inside the inline input when empty.
    public TagInputWidget placeholder(@Nullable String value) {
        checkMutation();
        placeholder = value;
        syncPlaceholder();
        return this;
    }

    /// Sets delimiter characters committing tokens on typing or paste (default {@code ","}).
    public TagInputWidget delimiters(String chars) {
        checkMutation();
        delimiters = Objects.requireNonNull(chars, "chars");
        return this;
    }

    /// Controls whether blurring commits pending text (default {@code true}).
    public TagInputWidget commitOnBlur(boolean value) {
        checkMutation();
        commitOnBlur = value;
        return this;
    }

    /// Controls whether duplicate tags are allowed (default {@code false}).
    public TagInputWidget allowDuplicates(boolean value) {
        checkMutation();
        allowDuplicates = value;
        return this;
    }

    /// Limits maximum number of tags ({@code <= 0} means unlimited).
    public TagInputWidget maxTags(int value) {
        checkMutation();
        maxTags = value;
        return this;
    }

    /// Installs or clears a custom token validator returning {@code null} for valid tokens or an error string.
    public TagInputWidget validator(@Nullable Function<String, @Nullable String> value) {
        checkMutation();
        validator = value;
        return this;
    }

    /// Installs or clears an optional typeahead suggestion provider.
    public TagInputWidget suggestions(@Nullable Function<String, @Unmodifiable List<String>> value) {
        checkMutation();
        suggestions = value;
        if (value == null) popupOpen.set(false);
        return this;
    }

    /// Marks the control read-only while preserving tag visibility.
    public TagInputWidget readOnly(boolean value) {
        checkMutation();
        readOnly = value;
        input.readOnly(value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets control sizing density.
    public TagInputWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Replaces the tag change callback.
    public TagInputWidget onChange(@Nullable Consumer<@Unmodifiable List<String>> listener) {
        checkMutation();
        onChange = listener;
        return this;
    }

    /// Returns whether edits are currently permitted.
    private boolean canEdit() {
        return !readOnly && !SkinDrawing.isEffectivelyDisabled(this);
    }

    /// Updates the inline editor placeholder when empty.
    private void syncPlaceholder() {
        input.placeholder(tagsSignal.peek().isEmpty() && placeholder != null ? placeholder : "");
    }

    /// Handles text edits, splitting pasted or delimiter-terminated tokens cleanly in one batch.
    private void handleDraftChange(String next) {
        if (suppressInputParsing) {
            draft.set(next);
            return;
        }
        if (containsDelimiter(next)) {
            commitBatchFromText(next, false);
        } else {
            draft.set(next);
            errorText.set(null);
            hasError.set(false);
            updateSuggestions(next);
        }
    }

    /// Returns {@code true} if {@code text} contains any configured delimiter character.
    private boolean containsDelimiter(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (delimiters.indexOf(text.charAt(i)) >= 0) return true;
        }
        return false;
    }

    /// Splits {@code text} on configured delimiters and commits all valid tokens atomically.
    private void commitBatchFromText(String text, boolean commitTrailing) {
        var tokens = new ArrayList<String>();
        var current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (delimiters.indexOf(ch) >= 0) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }
        String remainder = "";
        if (!current.isEmpty()) {
            if (commitTrailing) {
                tokens.add(current.toString());
            } else {
                remainder = current.toString();
            }
        }
        var nextTags = new ArrayList<>(tagsSignal.peek());
        boolean changed = false;
        @Nullable String lastError = null;
        for (String rawToken : tokens) {
            String token = rawToken.trim();
            if (token.isEmpty()) continue;
            @Nullable String err = checkCandidate(token, nextTags);
            if (err != null) {
                lastError = err;
                if (commitTrailing && remainder.isEmpty()) remainder = token;
            } else {
                nextTags.add(token);
                changed = true;
            }
        }
        if (changed) {
            applyTags(List.copyOf(nextTags));
        }
        errorText.set(lastError);
        hasError.set(lastError != null);
        setDraftSilently(remainder);
        updateSuggestions(remainder);
    }

    /// Validates a single trimmed candidate token against {@code maxTags}, duplicates, and {@link #validator}.
    private @Nullable String checkCandidate(String token, List<String> existing) {
        if (maxTags > 0 && existing.size() >= maxTags) {
            return "Maximum of " + maxTags + " tags reached";
        }
        if (!allowDuplicates && existing.contains(token)) {
            return "Duplicate tag: " + token;
        }
        if (validator != null) {
            return validator.apply(token);
        }
        return null;
    }

    /// Commits the current draft text as a single tag (or batch if delimiters are present).
    public void commitDraft() {
        if (!canEdit()) return;
        String text = draft.peek();
        if (text.isBlank()) return;
        commitBatchFromText(text, true);
    }

    /// Removes the tag at {@code index} when valid and editable.
    public void removeTagAt(int index) {
        if (!canEdit()) return;
        var current = tagsSignal.peek();
        if (index < 0 || index >= current.size()) return;
        var next = new ArrayList<>(current);
        next.remove(index);
        errorText.set(null);
        hasError.set(false);
        applyTags(List.copyOf(next));
    }

    /// Updates local state (when uncontrolled), syncs chips immediately, and invokes {@link #onChange}.
    private void applyTags(@Unmodifiable List<String> next) {
        if (localTags != null) localTags.set(next);
        syncWrapChildren(next);
        if (onChange != null) onChange.accept(next);
        syncPlaceholder();
    }

    /// Sets draft text without re-entering delimiter parsing.
    private void setDraftSilently(String value) {
        suppressInputParsing = true;
        try {
            draft.set(value);
            input.requestText(value);
        } finally {
            suppressInputParsing = false;
        }
    }

    /// Recomputes typeahead suggestions and opens/closes the anchored suggestion popup.
    private void updateSuggestions(String query) {
        if (suggestions == null || !canEdit()) {
            currentSuggestions = List.of();
            popupOpen.set(false);
            return;
        }
        var found = List.copyOf(suggestions.apply(query));
        currentSuggestions = found;
        popupOpen.set(!found.isEmpty());
    }

    /// Accepts a clicked suggestion item, commits it, and clears the editor buffer.
    private void chooseSuggestion(String value) {
        if (!canEdit()) return;
        popupOpen.set(false);
        commitBatchFromText(value, true);
        if (isMounted()) {
            focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
        }
    }

    /// Handles Backspace deletion on empty buffer, Enter commit, and Escape suggestion dismissal.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        var e = cx.event();
        if (cx.target() != input || input.hasPreedit() || e.action() != KeyAction.DOWN) return;
        PhysicalKey key = e.physicalKey();
        if (key == PhysicalKey.ESCAPE && popupOpen.peek()) {
            popupOpen.set(false);
            cx.preventDefault();
            cx.stopPropagation();
        } else if (key == PhysicalKey.BACKSPACE && canEdit() && draft.peek().isEmpty()) {
            var current = tagsSignal.peek();
            if (!current.isEmpty()) {
                removeTagAt(current.size() - 1);
                cx.preventDefault();
                cx.stopPropagation();
            }
        } else if (key == PhysicalKey.ENTER && canEdit() && !draft.peek().isBlank()) {
            commitDraft();
            cx.preventDefault();
            cx.stopPropagation();
        }
    }

    /// Syncs tag chips inside retained {@link #wrap}, preserving {@link #editorBox} focus across updates.
    private void syncWrapChildren(@Unmodifiable List<String> currentTags) {
        var box = editorBox;
        if (box == null) return;
        renderedTags = currentTags;
        var nodes = new ArrayList<Widget>(currentTags.size() + 1);
        for (int i = 0; i < currentTags.size(); i++) {
            final int idx = i;
            var chip = TagWidget.of(currentTags.get(i)).size(ControlSize.S);
            if (canEdit()) {
                chip.removable(() -> removeTagAt(idx));
            }
            nodes.add(chip);
        }
        nodes.add(box);
        wrap.children(nodes.toArray(Widget[]::new));
    }

    @Override
    protected void onMount() {
        super.onMount();
        mountScope().effect(() -> {
            var next = tagsSignal.get();
            if (next.equals(renderedTags)) return;
            var copy = List.copyOf(next);
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) syncWrapChildren(copy);
            });
        });
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Builds the bordered wrap frame, inline tags + editor, optional suggestion popover, and error line.
    @Override
    protected Widget build(BuildContext cx) {
        syncPlaceholder();
        if (editorBox == null) {
            editorBox = BoxWidget.create().minWidth(MIN_EDITOR_WIDTH).child(input);
        }
        syncWrapChildren(tagsSignal.peek());

        var fieldFrame = BoxWidget.create().child(wrap);
        fieldFrame.hitTestPolicy(HitTestPolicy.OPAQUE);
        fieldFrame.style(s -> s
                .paddingInline(8f)
                .paddingBlock(5f)
                .borderWidth(1f)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(fieldFrame.environment()).metrics().fieldRadius()))
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(fieldFrame.environment()).palette();
                    return Brush.solid(readOnly || SkinDrawing.isEffectivelyDisabled(this)
                            ? p.surfaceSubtle() : p.surface());
                })
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var p = Theme.from(fieldFrame.environment()).palette();
                    return errorText.get() != null ? p.negative() : p.border();
                })
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BORDER_COLOR, () -> {
                    var p = Theme.from(fieldFrame.environment()).palette();
                    return errorText.get() != null ? p.negative() : p.borderStrong();
                }))
                .pseudo(PseudoState.FOCUS_WITHIN, f -> f.borderWidth(2f).bind(StyleKey.BORDER_COLOR, () -> {
                    var p = Theme.from(fieldFrame.environment()).palette();
                    return errorText.get() != null ? p.negative() : p.accent();
                })));
        fieldFrame.onPointer(EventPhase.AT_TARGET, pcx -> {
            if (pcx.event().action() == PointerAction.DOWN && canEdit()) {
                focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
            }
        });
        frame = fieldFrame;

        Widget mainField = suggestions == null
                ? fieldFrame
                : PopoverWidget.controlled(fieldFrame, popupOpen, popupOpen::set, () -> {
                    var list = FlexWidget.create(FlexDirection.COLUMN)
                            .gap(2f)
                            .crossAxisAlignment(CrossAxisAlignment.STRETCH);
                    var items = new ArrayList<Widget>(currentSuggestions.size());
                    for (String option : currentSuggestions) {
                        var btn = ActionButtonWidget.of(option, () -> chooseSuggestion(option))
                                .controlStyle(ControlStyle.QUIET)
                                .size(ControlSize.S);
                        items.add(btn);
                    }
                    list.children(items.toArray(Widget[]::new));
                    return BoxWidget.create().minWidth(160f).child(list);
                }).padding(4f, 4f).maxHeight(220f).autoFocus(false).restoreFocusOnClose(false).dismissOnEscape(false);

        var errorRow = ShowWidget.when(hasError, () -> {
            var msg = TextWidget.of(Objects.requireNonNullElse(errorText.get(), "")).maxLines(2);
            msg.style(s -> s.fontSize(11f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(msg.environment()).palette().negative()));
            return msg;
        });
        return FlexWidget.create(FlexDirection.COLUMN)
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(mainField, errorRow);
    }
}
