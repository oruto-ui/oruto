package org.glavo.oruto.core.input;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Manages standalone-Alt KeyTip discovery mode, AltGr-safe activation, prefix filtering,
/// nested access-key scopes, and collision-avoiding badge layout.
@NotNullByDefault
public final class AccessKeyManager {
    /// Owning UI runtime.
    private final UIRuntime runtime;
    /// Registered mounted widgets carrying an explicit access-key sequence.
    private final IdentityHashMap<Widget, Boolean> registered = new IdentityHashMap<>();
    /// Reactive visibility state of KeyTip badges.
    private final BooleanSignal active = Signal.ofBoolean(false);
    /// Characters typed so far in the active scope.
    private final Signal<String> prefix = Signal.of("");
    /// Active scope stack (empty denotes the window root scope).
    private final ArrayDeque<Widget> scopeStack = new ArrayDeque<>();
    /// Current badge layout snapshot for overlay rendering.
    private @Unmodifiable List<KeyTipEntry> tips = List.of();
    /// True while a standalone Alt press has not been disqualified by another key or click.
    private boolean altCandidate;
    /// True while the Alt key is physically held down.
    private boolean altDown;

    /// Binds this manager to {@code runtime}.
    public AccessKeyManager(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /// Validates and normalizes an access-key mnemonic (`1..3` uppercase ASCII letters or digits).
    public static String normalizeSequence(String sequence) {
        Objects.requireNonNull(sequence, "sequence");
        String upper = sequence.strip().toUpperCase(Locale.ROOT);
        if (upper.isEmpty() || upper.length() > 3) {
            throw new IllegalArgumentException("Access key must be 1 to 3 ASCII alphanumeric characters: " + sequence);
        }
        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            boolean ok = (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9');
            if (!ok) {
                throw new IllegalArgumentException("Access key must be ASCII alphanumeric: " + sequence);
            }
        }
        return upper;
    }

    /// Reactive signal indicating whether KeyTip mode is active.
    public ReadableBooleanSignal isActiveSignal() {
        return active;
    }

    /// Reports whether KeyTip mode is currently active.
    public boolean isActive() {
        return active.peek();
    }

    /// Reactive signal holding the active prefix typed in the current scope.
    public ReadableSignal<String> prefixSignal() {
        return prefix;
    }

    /// Current collision-avoided KeyTip badge descriptors.
    public @Unmodifiable List<KeyTipEntry> activeTips() {
        return tips;
    }

    /// Synchronizes a widget's registration when its access key changes or mounts/unmounts.
    public void syncWidget(Widget widget) {
        if (widget.isMounted() && widget.accessKey() != null) {
            registered.put(widget, Boolean.TRUE);
        } else {
            registered.remove(widget);
        }
        if (active.peek()) refreshTips();
    }

    /// Removes a widget during teardown.
    public void onUnmount(Widget widget) {
        registered.remove(widget);
        scopeStack.removeIf(scope -> scope == widget || !scope.isMounted());
        if (active.peek()) refreshTips();
    }

    /// Cancels Alt candidacy and exits KeyTip mode on any pointer press.
    public void onPointerDown() {
        altCandidate = false;
        if (active.peek()) deactivate();
    }

    /// Activates KeyTip mode programmatically.
    public void activate() {
        if (registered.isEmpty()) return;
        scopeStack.clear();
        prefix.set("");
        active.set(true);
        refreshTips();
        runtime.requestCommit(DirtyDomain.PAINT);
    }

    /// Exits KeyTip mode and clears any active scope stack and prefix.
    public void deactivate() {
        altCandidate = false;
        scopeStack.clear();
        if (!prefix.peek().isEmpty()) prefix.set("");
        tips = List.of();
        if (active.peek()) {
            active.set(false);
            if (!runtime.isClosed()) runtime.requestCommit(DirtyDomain.PAINT);
        }
    }

    /// Processes a keyboard transition, returning {@code true} when consumed by KeyTip mode.
    public boolean onKeyEvent(KeyEvent event) {
        PhysicalKey key = event.physicalKey();
        if (key.isAlt()) {
            if (event.altGraph()) {
                altCandidate = false;
                return false;
            }
            if (event.action() == KeyAction.DOWN) {
                int otherMods = event.modifiersMask() & (KeyEvent.CTRL | KeyEvent.SHIFT | KeyEvent.META);
                // Strictly disqualify AltGr (Ctrl+Alt) and modified Alt presses.
                altCandidate = !altDown && otherMods == 0;
                altDown = true;
            } else if (event.action() == KeyAction.UP) {
                boolean toggle = altCandidate;
                altDown = false;
                altCandidate = false;
                if (toggle) {
                    if (active.peek()) deactivate();
                    else activate();
                    return true;
                }
            }
            return false;
        }
        // Any other key pressed while Alt is held disqualifies standalone Alt activation (e.g., Alt+Tab, AltGr+E).
        if (altDown || altCandidate) {
            altCandidate = false;
            return false;
        }
        if (!active.peek() || event.action() != KeyAction.DOWN) return false;
        if (key == PhysicalKey.ESCAPE) {
            if (!scopeStack.isEmpty()) {
                scopeStack.removeLast();
                prefix.set("");
                refreshTips();
                runtime.requestCommit(DirtyDomain.PAINT);
            } else {
                deactivate();
            }
            return true;
        }
        if (key == PhysicalKey.BACKSPACE) {
            String cur = prefix.peek();
            if (!cur.isEmpty()) {
                prefix.set(cur.substring(0, cur.length() - 1));
                refreshTips();
                runtime.requestCommit(DirtyDomain.PAINT);
            } else {
                deactivate();
            }
            return true;
        }
        @Nullable Character ch = toAlphanumeric(key, event.text());
        if (ch == null) return false;
        String nextPrefix = prefix.peek() + ch;
        var candidates = visibleTipsInScope();
        var exactMatches = new ArrayList<KeyTipEntry>();
        int prefixCount = 0;
        for (var entry : candidates) {
            if (entry.sequence().equals(nextPrefix)) {
                exactMatches.add(entry);
                prefixCount++;
            } else if (entry.sequence().startsWith(nextPrefix)) {
                prefixCount++;
            }
        }
        if (prefixCount == 0) {
            return true;
        }
        if (exactMatches.size() == 1 && prefixCount == 1) {
            Widget target = exactMatches.getFirst().target();
            boolean entersScope = target.isAccessKeyScope();
            if (entersScope) {
                scopeStack.addLast(target);
                prefix.set("");
                target.invokeAccessKey();
                runtime.scheduleAfterCommit(() -> {
                    if (active.peek()) {
                        refreshTips();
                        runtime.requestCommit(DirtyDomain.PAINT);
                    }
                });
            } else {
                deactivate();
                target.invokeAccessKey();
            }
            return true;
        }
        prefix.set(nextPrefix);
        refreshTips();
        runtime.requestCommit(DirtyDomain.PAINT);
        return true;
    }

    /// Computes collision-avoided badge rectangles clamped within the current viewport.
    public void refreshTips() {
        refreshTips(runtime.lastHitTestSnapshot(), runtime.visualPose());
    }

    /// Computes collision-avoided badge rectangles against the supplied snapshot and pose.
    public void refreshTips(@Nullable HitTestSnapshot hits, @Nullable EvaluatedPose pose) {
        @Nullable Size viewport = hits != null ? hits.viewportSize() : runtime.viewportSize();
        if (hits == null || viewport == null) {
            tips = List.of();
            return;
        }
        String curPrefix = prefix.peek();
        var raw = visibleTipsInScope(hits, pose);
        var placed = new ArrayList<Rect>(raw.size());
        var result = new ArrayList<KeyTipEntry>(raw.size());
        float textScale = runtime.root() == null ? 1f : runtime.root().environment().get(Environment.TEXT_SCALE);
        for (var entry : raw) {
            boolean matches = curPrefix.isEmpty() || entry.sequence().startsWith(curPrefix);
            if (!matches) continue;
            float bw = Math.max(18f * textScale, entry.sequence().length() * 8f * textScale + 10f);
            float bh = 18f * textScale;
            Rect anchor = entry.anchorWorldBounds();
            float x = Math.clamp(anchor.centerX() - bw * 0.5f, 0f, Math.max(0f, viewport.width() - bw));
            float y = Math.clamp(anchor.maxY() - bh * 0.5f, 0f, Math.max(0f, viewport.height() - bh));
            Rect candidate = resolveCollision(new Rect(x, y, bw, bh), placed, viewport);
            placed.add(candidate);
            result.add(new KeyTipEntry(entry.target(), entry.sequence(), anchor, candidate, true));
        }
        tips = List.copyOf(result);
    }

    /// Collects mounted, active, unblocked widgets carrying access keys using the latest snapshot.
    private List<KeyTipEntry> visibleTipsInScope() {
        @Nullable HitTestSnapshot hits = runtime.lastHitTestSnapshot();
        return hits == null ? List.of() : visibleTipsInScope(hits, runtime.visualPose());
    }

    /// Collects mounted, active, unblocked widgets carrying access keys inside the current scope.
    private List<KeyTipEntry> visibleTipsInScope(HitTestSnapshot hits, @Nullable EvaluatedPose pose) {
        @Nullable Widget scope = scopeStack.isEmpty() ? null : scopeStack.peekLast();
        var list = new ArrayList<KeyTipEntry>();
        for (var widget : registered.keySet()) {
            @Nullable String seq = widget.accessKey();
            if (seq == null || !widget.isMounted() || widget.isDisabled()) continue;
            if (scope != null && (!isDescendant(widget, scope) || widget == scope)) continue;
            if (scope == null && isInsideNestedScope(widget)) continue;
            @Nullable Rect visualBounds = hits.visualBounds(widget, null, pose);
            if (visualBounds == null || hits.isBlocked(widget, null, pose)) continue;
            list.add(new KeyTipEntry(widget, seq, visualBounds, Rect.EMPTY, true));
        }
        return list;
    }

    /// Nudges a badge rectangle away from already placed badges while staying inside viewport bounds.
    private static Rect resolveCollision(Rect initial, List<Rect> placed, Size viewport) {
        Rect r = initial;
        float maxX = Math.max(0f, viewport.width() - r.width());
        float maxY = Math.max(0f, viewport.height() - r.height());
        for (int attempt = 0; attempt < 16; attempt++) {
            @Nullable Rect blocker = null;
            for (var existing : placed) {
                if (r.intersects(existing)) {
                    blocker = existing;
                    break;
                }
            }
            if (blocker == null) return r;
            float rightX = blocker.maxX() + 2f;
            if (rightX <= maxX) {
                r = new Rect(rightX, r.y(), r.width(), r.height());
            } else {
                float downY = Math.min(maxY, blocker.maxY() + 2f);
                float nextX = Math.clamp(initial.x(), 0f, maxX);
                r = new Rect(nextX, downY, r.width(), r.height());
                if (downY == maxY && attempt > 4) return r;
            }
        }
        return r;
    }

    /// Reports whether {@code widget} sits strictly inside a nested {@code accessKeyScope} container.
    private static boolean isInsideNestedScope(Widget widget) {
        for (@Nullable Widget p = widget.parent(); p != null; p = p.parent()) {
            if (p.isAccessKeyScope()) return true;
        }
        return false;
    }

    /// Reports whether {@code widget} is a descendant of (or equal to) {@code ancestor}.
    private static boolean isDescendant(Widget widget, Widget ancestor) {
        for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }

    /// Converts a physical key event to an uppercase ASCII letter or digit, or {@code null} otherwise.
    private static @Nullable Character toAlphanumeric(PhysicalKey key, @Nullable String text) {
        String name = key.name();
        if (name.length() == 1) {
            char ch = name.charAt(0);
            if (ch >= 'A' && ch <= 'Z') return ch;
        }
        if (name.startsWith("DIGIT_") && name.length() == 7) {
            char ch = name.charAt(6);
            if (ch >= '0' && ch <= '9') return ch;
        }
        if (text != null && text.length() == 1) {
            char ch = Character.toUpperCase(text.charAt(0));
            if ((ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')) return ch;
        }
        return null;
    }
}
