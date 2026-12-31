package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.InputMap;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.text.FontFallbackChain;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link TextEditorWidget}.
@NotNullByDefault
public final class TextEditor extends AbstractWidgetSpec<TextEditor> {
    /// Initial plain text content when no document or signal is provided.
    private final String initialText;
    /// Optional shared document model.
    private final @Nullable PieceTableDocument document;
    /// Optional formal editor controller.
    private final @Nullable TextEditorController controller;
    /// Optional authoritative text signal when controlled.
    private final @Nullable ReadableSignal<String> source;
    /// Optional change listener when controlled.
    private final @Nullable Consumer<String> onChange;
    /// Optional read-only override.
    private final @Nullable Boolean readOnly;
    /// Optional line numbers visibility override.
    private final @Nullable Boolean showLineNumbers;
    /// Optional chromeless surface flag.
    private final @Nullable Boolean chromeless;
    /// Optional UTF-16 length limit.
    private final @Nullable Integer maxLength;
    /// Optional syntax highlighter.
    private final @Nullable LineHighlighter highlighter;
    /// Optional background executor for syntax highlighting.
    private final @Nullable Executor highlighterExecutor;
    /// Optional placeholder text.
    private final @Nullable String placeholder;
    /// Optional explicit monospace font chain.
    private final @Nullable FontFallbackChain monospace;
    /// Optional submit-on-Enter toggle.
    private final @Nullable Boolean submitOnEnter;
    /// Optional submit callback.
    private final @Nullable Runnable onSubmit;
    /// Optional capturing key interceptor.
    private final @Nullable Consumer<RoutedEventContext<KeyEvent>> onKeyCapturing;
    /// Optional keymap preset override.
    private final @Nullable KeymapPreset keymapPreset;
    /// Optional highest-priority per-control input map override.
    private final @Nullable InputMap<TextEditorWidget> inputMapOverride;

    /// Full immutable constructor.
    private TextEditor(
            WidgetModifiers modifiers,
            String initialText,
            @Nullable PieceTableDocument document,
            @Nullable TextEditorController controller,
            @Nullable ReadableSignal<String> source,
            @Nullable Consumer<String> onChange,
            @Nullable Boolean readOnly,
            @Nullable Boolean showLineNumbers,
            @Nullable Boolean chromeless,
            @Nullable Integer maxLength,
            @Nullable LineHighlighter highlighter,
            @Nullable Executor highlighterExecutor,
            @Nullable String placeholder,
            @Nullable FontFallbackChain monospace,
            @Nullable Boolean submitOnEnter,
            @Nullable Runnable onSubmit,
            @Nullable Consumer<RoutedEventContext<KeyEvent>> onKeyCapturing,
            @Nullable KeymapPreset keymapPreset,
            @Nullable InputMap<TextEditorWidget> inputMapOverride
    ) {
        super(modifiers);
        this.initialText = Objects.requireNonNull(initialText, "initialText");
        this.document = document;
        this.controller = controller;
        this.source = source;
        this.onChange = onChange;
        this.readOnly = readOnly;
        this.showLineNumbers = showLineNumbers;
        this.chromeless = chromeless;
        this.maxLength = maxLength;
        this.highlighter = highlighter;
        this.highlighterExecutor = highlighterExecutor;
        this.placeholder = placeholder;
        this.monospace = monospace;
        this.submitOnEnter = submitOnEnter;
        this.onSubmit = onSubmit;
        this.onKeyCapturing = onKeyCapturing;
        this.keymapPreset = keymapPreset;
        this.inputMapOverride = inputMapOverride;
    }

    /// Creates an empty declarative text editor.
    public static TextEditor create() {
        return of("");
    }

    /// Creates a declarative text editor seeded with {@code initialText}.
    public static TextEditor of(String initialText) {
        return new TextEditor(WidgetModifiers.EMPTY, initialText, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a declarative text editor backed by {@code document}.
    public static TextEditor of(PieceTableDocument document) {
        return new TextEditor(WidgetModifiers.EMPTY, "", Objects.requireNonNull(document, "document"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled declarative text editor synchronized with {@code source}.
    public static TextEditor controlled(ReadableSignal<String> source, Consumer<String> onChange) {
        return new TextEditor(WidgetModifiers.EMPTY, "", null, null,
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected TextEditor withModifiers(WidgetModifiers next) {
        return new TextEditor(next, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy attaching a formal {@link TextEditorController}.
    public TextEditor controller(@Nullable TextEditorController controller) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy toggling read-only editing.
    public TextEditor readOnly(boolean enabled) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, enabled,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy toggling line numbers.
    public TextEditor showLineNumbers(boolean enabled) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                enabled, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy toggling chromeless embedded presentation.
    public TextEditor chromeless(boolean enabled) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, enabled, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting the maximum UTF-16 character length.
    public TextEditor maxLength(int limit) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, limit, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy configuring a synchronous syntax {@link LineHighlighter}.
    public TextEditor highlighter(@Nullable LineHighlighter highlighter) {
        return highlighter(highlighter, null);
    }

    /// Returns a copy configuring a syntax {@link LineHighlighter} with an optional background executor.
    public TextEditor highlighter(@Nullable LineHighlighter highlighter, @Nullable Executor executor) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, executor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy configuring placeholder text.
    public TextEditor placeholder(@Nullable String placeholder) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy setting a dedicated monospace font fallback chain.
    public TextEditor monospace(FontFallbackChain chain) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                Objects.requireNonNull(chain, "chain"), submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy reserving unmodified Enter for submission.
    public TextEditor submitOnEnter(boolean enabled) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, enabled, onSubmit, onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy registering the submission callback.
    public TextEditor onSubmit(Runnable action) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, Objects.requireNonNull(action, "action"), onKeyCapturing, keymapPreset, inputMapOverride);
    }

    /// Returns a copy registering a capturing key event listener on the editor.
    public TextEditor onKeyCapturing(@Nullable Consumer<RoutedEventContext<KeyEvent>> listener) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, listener, keymapPreset, inputMapOverride);
    }

    /// Returns a copy overriding the active {@link KeymapPreset}.
    public TextEditor keymapPreset(@Nullable KeymapPreset preset) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, preset, inputMapOverride);
    }

    /// Returns a copy installing a highest-priority {@link InputMap} override.
    public TextEditor inputMapOverride(@Nullable InputMap<TextEditorWidget> override) {
        return new TextEditor(modifiers, initialText, document, controller, source, onChange, readOnly,
                showLineNumbers, chromeless, maxLength, highlighter, highlighterExecutor, placeholder,
                monospace, submitOnEnter, onSubmit, onKeyCapturing, keymapPreset, override);
    }

    @Override
    protected Widget createWidget() {
        PieceTableDocument doc = document != null
                ? document
                : new PieceTableDocument(source != null ? source.peek() : initialText);
        var editor = new TextEditorWidget(doc);
        if (controller != null) {
            var ctrl = controller;
            editor.attachMountEffect(scope -> {
                var mountId = ctrl.attach(editor, editor);
                scope.onDispose(() -> ctrl.detach(editor, mountId));
            });
        }
        if (source != null) {
            var src = source;
            var sink = Objects.requireNonNull(onChange);
            long[] lastRev = { doc.snapshot().editRevision() };
            boolean[] syncing = { false };
            editor.attachMountEffect(scope -> {
                scope.onDispose(doc.onChange(() -> {
                    var snapshot = doc.snapshot();
                    if (lastRev[0] == snapshot.editRevision()) return;
                    lastRev[0] = snapshot.editRevision();
                    if (!syncing[0]) sink.accept(snapshot.fullText());
                }));
                scope.effect(() -> {
                    String value = src.get();
                    var snapshot = doc.snapshot();
                    if (value.equals(snapshot.fullText())) return;
                    var guard = editor.mountGuard();
                    editor.runtime().scheduleAfterCommit(() -> {
                        if (!guard.isAlive() || !value.equals(src.peek()) || doc.snapshot() != snapshot) return;
                        syncing[0] = true;
                        try { doc.resetContent(value); }
                        finally { syncing[0] = false; }
                    });
                });
            });
        }
        if (readOnly != null) editor.readOnly(readOnly);
        if (showLineNumbers != null) editor.showLineNumbers(showLineNumbers);
        if (chromeless != null) editor.chromeless(chromeless);
        if (maxLength != null) editor.maxLength(maxLength);
        if (highlighter != null) editor.highlighter(highlighter, highlighterExecutor);
        if (placeholder != null) editor.placeholder(placeholder);
        if (monospace != null) editor.monospace(monospace);
        if (submitOnEnter != null) editor.submitOnEnter(submitOnEnter);
        if (onSubmit != null) editor.onSubmit(onSubmit);
        if (onKeyCapturing != null) editor.onKey(EventPhase.CAPTURING, onKeyCapturing);
        if (keymapPreset != null) editor.keymapPreset(keymapPreset);
        if (inputMapOverride != null) editor.inputMapOverride(inputMapOverride);
        return editor;
    }
}
