package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.*;
import java.util.function.*;
import org.glavo.oruto.scene.OpticalGlassSpec;

/// Searchable, keyboard-driven command launcher for a window's root stack.
@NotNullByDefault
public final class CommandPaletteWidget extends Component {
    /// Searchable source in default display order.
    private final ReadableSignal<List<CommandItem>> commands;
    /// Optional reactive action catalog (when present, {@link #commands} reads live action signals).
    private final @Nullable ReadableSignal<List<UIAction>> actions;
    /// Active shortcut platform synced dynamically from {@link Environment#SHORTCUT_PLATFORM}.
    private final Signal<ShortcutPlatform> activePlatform;
    /// Optional prefix-continuation snapshot displayed when opened via {@link #openForActiveSequence()}.
    private @Nullable ActiveKeySequence activeSequenceSnapshot;
    /// Owns the focus trap and restoration guard.
    private final ModalWidget modal;
    /// Optional window shortcut host.
    private @Nullable Widget shortcutHost;
    /// Hosts already wired with a weak forwarding listener so switching hosts never duplicates handlers.
    private final Set<Widget> wiredHosts = Collections.newSetFromMap(new WeakHashMap<>());
    /// Input prompt.
    private String placeholder = "Type a command or search...";
    /// Caption for an empty search.
    private String empty = "No matching commands";
    /// Navigation guidance.
    private String hint = "Up/Down Navigate · Enter Run · Esc Close";
    /// Preferred card width and result viewport height.
    private float width = 560, height = 340;
    /// Optional translucent material.
    private @Nullable OpticalGlassSpec glass;

    /// Binds an external command list and presentation state.
    private CommandPaletteWidget(ReadableSignal<List<CommandItem>> commands,
                                 @Nullable ReadableSignal<List<UIAction>> actions,
                                 Signal<ShortcutPlatform> activePlatform,
                                 ReadableBooleanSignal open, Consumer<Boolean> change) {
        this.commands = commands;
        this.actions = actions;
        this.activePlatform = activePlatform;
        modal = ModalWidget.controlled(open, next -> {
            if (!next) activeSequenceSnapshot = null;
            change.accept(next);
        }, Session::new).framed(false).topAnchor(.12f);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        attachMountEffect(scope -> scope.effect(() -> {
            var next = environment().get(Environment.SHORTCUT_PLATFORM);
            if (activePlatform.peek() != next) {
                if (runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) activePlatform.set(next);
                else runtime().scheduleAfterCommit(() -> activePlatform.set(next));
            }
        }));
        if (actions != null) {
            var source = actions;
            attachMountEffect(scope -> scope.effect(() -> {
                for (var action : source.get()) {
                    if (action.isFocusedValueAction()) {
                        action.bindFocusedValues(scope, runtime().focusManager().focusedValuesSignal(),
                                task -> {
                                    if (runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) task.run();
                                    else runtime().scheduleAfterCommit(task);
                                });
                    }
                }
            }));
        }
    }

    /// Snapshots a fixed catalog.
    public static CommandPaletteWidget of(List<CommandItem> items) { return of(Signal.of(List.copyOf(items))); }
    /// Watches a changing catalog.
    public static CommandPaletteWidget of(ReadableSignal<List<CommandItem>> items) {
        var open = Signal.ofBoolean(false);
        return controlled(items, open, open::set);
    }
    /// Delegates presentation state to the caller.
    public static CommandPaletteWidget controlled(ReadableSignal<List<CommandItem>> items,
            ReadableBooleanSignal open, Consumer<Boolean> change) {
        return new CommandPaletteWidget(items, null, Signal.of(ShortcutPlatform.current()), open, change);
    }
    /// Creates a launcher observing a fixed list of live {@link UIAction}s.
    public static CommandPaletteWidget ofActions(List<UIAction> actions) {
        return ofActions(Signal.of(List.copyOf(Objects.requireNonNull(actions, "actions"))));
    }
    /// Creates a launcher observing a reactive list of live {@link UIAction}s.
    public static CommandPaletteWidget ofActions(ReadableSignal<List<UIAction>> actions) {
        var open = Signal.ofBoolean(false);
        return controlledActions(actions, open, open::set);
    }
    /// Creates a controlled launcher observing live {@link UIAction} signals resolved against {@link Environment#SHORTCUT_PLATFORM}.
    public static CommandPaletteWidget controlledActions(ReadableSignal<List<UIAction>> actions,
            ReadableBooleanSignal open, Consumer<Boolean> change) {
        Objects.requireNonNull(actions, "actions");
        var platformSignal = Signal.of(ShortcutPlatform.current());
        var items = Signal.computed(() -> {
            var list = actions.get();
            var platform = platformSignal.get();
            var out = new ArrayList<CommandItem>(list.size());
            for (var action : list) {
                action.standardShortcut().get();
                action.accelerators().get();
                action.accelerator().get();
                @Nullable var acc = action.primaryAccelerator(platform);
                String shortcut = acc == null ? null : acc.formatDisplay(
                        platform.primaryModifierMask(),
                        platform.usesMacSymbols());
                out.add(new CommandItem(
                        action.id(),
                        action.label().get(),
                        action.tooltip().get(),
                        null,
                        shortcut,
                        action.icon().get(),
                        List.of(),
                        !action.enabled().get(),
                        action::trigger));
            }
            return List.copyOf(out);
        });
        return new CommandPaletteWidget(items, actions, platformSignal, open, change);
    }
    /// Starts a fresh search.
    public void open() { activeSequenceSnapshot = null; modal.open(); }
    /// Opens the palette pre-filtered to the active multi-step key sequence's eligible continuations.
    public void openForActiveSequence() {
        if (!isMounted()) {
            open();
            return;
        }
        activeSequenceSnapshot = runtime().activeKeySequenceSignal().peek();
        modal.open();
    }
    /// Dismisses the launcher.
    public void close() { activeSequenceSnapshot = null; modal.close(); }
    /// Changes visibility.
    public void toggle() { if (isOpen()) close(); else open(); }
    /// Authoritative visibility.
    public boolean isOpen() { return modal.isOpen(); }
    /// Changes the search prompt.
    public CommandPaletteWidget placeholder(String value) { checkBeforeMount(); placeholder = value; return this; }
    /// Changes the empty result caption.
    public CommandPaletteWidget emptyText(String value) { checkBeforeMount(); empty = value; return this; }
    /// Changes the navigation hint.
    public CommandPaletteWidget footerHint(String value) { checkBeforeMount(); hint = value; return this; }
    /// Sets preferred card width.
    public CommandPaletteWidget width(float value) { checkBeforeMount(); width = Math.max(1, value); return this; }
    /// Sets the maximum result viewport height.
    public CommandPaletteWidget maxResultsHeight(float value) { checkBeforeMount(); height = Math.max(1, value); return this; }
    /// Substitutes an optical material for the opaque card.
    public CommandPaletteWidget opticalGlass(@Nullable OpticalGlassSpec value) { checkBeforeMount(); glass = value; return this; }

    /// Recognizes platform command shortcuts without intercepting ordinary typing.
    private boolean shortcut(KeyEvent event) {
        if (!isMounted() || shortcutHost == null || !shortcutHost.isMounted() || event.action() != KeyAction.DOWN)
            return false;
        int mods = event.modifiersMask();
        if ((mods & (KeyEvent.CTRL | KeyEvent.META)) == 0 || (mods & KeyEvent.ALT) != 0) return false;
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        if (event.physicalKey() != (shift ? PhysicalKey.P : PhysicalKey.K)) return false;
        toggle();
        return true;
    }

    /// Registers Ctrl/Command+K and Ctrl/Command+Shift+P on an enclosing host.
    public CommandPaletteWidget registerShortcut(Widget host) {
        Objects.requireNonNull(host, "host");
        shortcutHost = host;
        if (!wiredHosts.add(host)) return this;
        var self = new java.lang.ref.WeakReference<>(this);
        Consumer<RoutedEventContext<KeyEvent>> handler = cx -> {
            @Nullable CommandPaletteWidget palette = self.get();
            if (palette != null && host == palette.shortcutHost && !cx.isDefaultPrevented()
                    && palette.shortcut(cx.event())) {
                cx.preventDefault();
                cx.stopPropagation();
            }
        };
        host.onKey(EventPhase.CAPTURING, handler);
        host.onKey(EventPhase.AT_TARGET, handler);
        return this;
    }

    /// Covers the initial state before a control has focus.
    @Override protected Widget build(BuildContext cx) {
        cx.scope().onDispose(cx.runtime().inputDispatcher().onUnfocusedKey(this::shortcut));
        return modal;
    }

    /// One search session, discarded on every dismissal.
    @NotNullByDefault
    private final class Session extends Component {
        /// Current filter.
        private final Signal<String> query = Signal.of("");
        /// Search results for keyboard navigation.
        private @Nullable PickerResults<CommandItem> results;

        /// Tears down the barrier before invoking a command that may open a second overlay.
        private void run(CommandItem item) {
            close();
            runtime().scheduleAfterCommit(() -> {
                if (!isOpen()) item.action().run();
            });
        }

        /// Ranks enabled and disabled entries together without reordering ties.
        private @Unmodifiable List<PickerResults.Row<CommandItem>> matches() {
            var q = query.get();
            @Nullable var active = activeSequenceSnapshot;
            if (active != null) {
                var platform = activePlatform.get();
                int primaryMask = platform.primaryModifierMask();
                boolean macSymbols = platform.usesMacSymbols();
                var seqItems = new ArrayList<CommandItem>(active.continuations().size());
                for (var cont : active.continuations()) {
                    String remaining = KeyboardAccelerator.sequence(cont.remainingSteps())
                            .formatDisplay(primaryMask, macSymbols);
                    String label = cont.label() != null ? cont.label()
                            : cont.owner().semanticName() != null ? cont.owner().semanticName() : remaining;
                    var matchingBindings = cont.owner().acceleratorBindings();
                    Runnable action = () -> {
                        for (var b : matchingBindings) {
                            if (b.accelerator().equals(cont.accelerator())) {
                                b.action().run();
                                break;
                            }
                        }
                    };
                    seqItems.add(new CommandItem(
                            "seq:" + label + ":" + remaining,
                            label,
                            null,
                            null,
                            remaining,
                            null,
                            List.of(),
                            SkinDrawing.isEffectivelyDisabled(cont.owner()),
                            action));
                }
                return PickerResults.rank(seqItems, item -> {
                    @Nullable var match = FuzzyMatcher.matchCommand(item, q);
                    return match == null ? null : new PickerResults.Row<>(item, item.label(), item.description(),
                            item.group(), item.icon(), item.shortcut(), item.disabled(), false, match);
                }, !q.isBlank());
            }
            return PickerResults.rank(commands.get(), item -> {
                @Nullable var match = FuzzyMatcher.matchCommand(item, q);
                return match == null ? null : new PickerResults.Row<>(item, item.label(), item.description(),
                        item.group(), item.icon(), item.shortcut(), item.disabled(), false, match);
            }, !q.isBlank());
        }

        /// Intercepts Escape before the search field clears its draft.
        Session() {
            onKey(EventPhase.CAPTURING, cxKey -> {
                var event = cxKey.event();
                if (event.action() == KeyAction.UP || cxKey.target() instanceof org.glavo.oruto.core.control.TextInput editor && editor.hasPreedit()) return;
                if (event.physicalKey() == PhysicalKey.ESCAPE) close();
                else if (results == null || !results.key(event.physicalKey())) return;
                cxKey.preventDefault();
                cxKey.stopPropagation();
            });
            onNavigation(EventPhase.CAPTURING, cxNav -> {
                if (!cxNav.event().isPressedOrRepeat()) return;
                switch (cxNav.event().action()) {
                    case UP -> { if (results != null) results.move(-1); }
                    case DOWN -> { if (results != null) results.move(1); }
                    case PAGE_PREV -> { if (results != null) results.move(-5); }
                    case PAGE_NEXT -> { if (results != null) results.move(5); }
                    case CONFIRM -> { if (results != null) results.accept(); }
                    case CANCEL -> close();
                    default -> { return; }
                }
                cxNav.preventDefault();
                cxNav.stopPropagation();
            });
        }

        /// Keeps the input mounted above a bounded scroll region.
        @Override protected Widget build(BuildContext cx) {
            @Nullable var active = activeSequenceSnapshot;
            var platform = activePlatform.get();
            String prefixPrompt = active == null ? placeholder
                    : KeyboardAccelerator.sequence(active.enteredPrefix())
                            .formatDisplay(platform.primaryModifierMask(), platform.usesMacSymbols()) + " …";
            var search = SearchFieldWidget.controlled(query, query::set).placeholder(prefixPrompt);
            search.input().focusScope(org.glavo.oruto.core.focus.FocusScopeConfig.autoFocusScope());
            search.style(s -> s.borderWidth(0));
            var list = SwitchWidget.of(Signal.computed(this::matches), rows -> {
                results = new PickerResults<>(rows, this::run, environment(), empty, height, null);
                return results.view;
            });
            var footer = FormFieldWidget.caption(environment(), () -> hint);
            footer.style(s -> s.fontSize(11).bind(StyleKey.FOREGROUND,
                    () -> Theme.from(environment()).palette().textSecondary()));
            var column = FlexWidget.create(FlexDirection.COLUMN).gap(6).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(search, DividerWidget.horizontal(), list, DividerWidget.horizontal(), footer);
            return BoxWidget.create().width(width).style(s -> {
                s.rounded(12).paddingInline(10).paddingBlock(10).borderWidth(1)
                        .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationLg())
                        .bind(StyleKey.BORDER_COLOR, () -> {
                            var theme = Theme.from(environment());
                            return theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                                    ? theme.palette().border() : theme.palette().borderSubtle();
                        });
                if (glass == null) s.bind(StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()));
                else s.set(StyleKey.OPTICAL_GLASS, Optional.of(glass));
            }).child(column);
        }
    }
}
