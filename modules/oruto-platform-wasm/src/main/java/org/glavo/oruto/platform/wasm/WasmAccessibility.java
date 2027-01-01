package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.a11y.A11yFlag;
import org.glavo.oruto.spi.a11y.A11yNodeSnapshot;
import org.glavo.oruto.spi.a11y.A11yRole;
import org.glavo.oruto.spi.a11y.AccessibilityBridgeHandler;
import org.glavo.oruto.spi.a11y.AccessibilityCapability;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/// Projects committed semantic patches into a nonvisual DOM tree beside the canvas.
@NotNullByDefault
final class WasmAccessibility implements AccessibilityCapability {
    /// One DOM projection retained across renderer changes.
    private final JSObject tree;
    /// Active source, absent before mounting and after disposal.
    private @Nullable AccessibilityBridgeHandler handler;

    /// Routes accessible actions back to the UI thread.
    WasmAccessibility(JSObject canvas) {
        tree = create(canvas, this::dispatch);
        for (var flag : A11yFlag.values()) defineFlag(tree, flag.name(), flag.mask());
    }

    /// The semantic identity belongs to the window, independent of the graphics context.
    void replaceCanvas(JSObject canvas) {
        replace(tree, canvas);
    }

    /// Subscribes only while a session is attached.
    @Override public void setHandler(@Nullable AccessibilityBridgeHandler next) {
        if (handler == next) return;
        if (handler != null) handler.onClientDetached();
        handler = next;
        clear(tree);
        if (next != null) next.onClientAttached();
    }

    /// Uses decimal strings so 64-bit semantic identities survive the browser boundary.
    @Override public void notifyTreeUpdated(long version, @Unmodifiable List<Long> changes, @Nullable Long focus) {
        if (handler == null) return;
        @Nullable var root = handler.root();
        if (root == null) {
            clear(tree);
            return;
        }
        for (long id : changes) {
            @Nullable var node = handler.node(id);
            if (node == null) remove(tree, Long.toString(id));
            else publish(node);
        }
        commit(tree, Long.toString(root.id()), focus == null ? "" : focus.toString());
    }

    /// Only transfers redacted values from the public snapshot.
    private void publish(A11yNodeSnapshot node) {
        var children = new StringBuilder();
        for (long child : node.childIds()) {
            if (!children.isEmpty()) children.append(' ');
            children.append(child);
        }
        boolean secure = (node.flags() & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0;
        update(tree, Long.toString(node.id()), role(node.role()), node.name(), secure ? "" : Objects.toString(node.value(), ""),
                node.flags(), children.toString(), Objects.requireNonNullElse(node.valueMin(), Double.NaN),
                Objects.requireNonNullElse(node.valueMax(), Double.NaN),
                secure ? Double.NaN : Objects.requireNonNullElse(node.valueNow(), Double.NaN));
    }

    /// Maps semantic roles to their ARIA spelling or native text content.
    private static String role(A11yRole role) {
        return switch (role) {
            case WINDOW -> "group";
            case LINK -> "link";
            case TEXT -> "text";
            case TEXT_FIELD -> "textbox";
            case LIVE_REGION -> "status";
            default -> role.name().toLowerCase(Locale.ROOT).replace("_", "");
        };
    }

    /// The bridge rechecks node lifetime, action support and modal restrictions.
    private void dispatch(JSObject event) {
        if (handler == null) return;
        long id = Long.parseLong(event.get("id", String.class));
        switch (event.get("action", String.class)) {
            case "focus" -> handler.setFocus(id);
            case "invoke" -> handler.invokeDefaultAction(id);
            case "number" -> handler.setNumericValue(id, event.get("value", Double.class));
            case "text" -> handler.setTextValue(id, event.get("value", String.class));
        }
    }

    /// Keeps the visual canvas in charge of pointer input. Assistive actions use native DOM events.
    @JS(args = {"canvas", "send"}, value = """
            const host = document.createElement("div");
            host.dataset.orutoSemantics = canvas.id;
            host.style.cssText = "position:fixed;left:0;top:0;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);pointer-events:none";
            const tree = {canvas, host, flags:{}, nodes:new Map(), dirty:new Set()};
            const action = (e, kind, value) => {
                const el = e.target;
                if (tree.nodes.get(el.dataset.node) !== el || el.getAttribute("aria-disabled") === "true") return;
                send({id:el.dataset.node, action:kind, value});
            };
            host.addEventListener("focusin", e => action(e, "focus"));
            host.addEventListener("click", e => {
                if (e.target.tagName !== "INPUT") action(e, "invoke");
            });
            host.addEventListener("keydown", e => {
                if (e.target.tagName !== "INPUT" && (e.key === "Enter" || e.key === " ")) {
                    e.preventDefault();
                    if (!e.repeat) action(e, "invoke");
                }
            });
            host.addEventListener("change", e => {
                const el = e.target;
                if (el.tagName !== "INPUT" || el.readOnly || el.disabled) return;
                if (el.type === "range") action(e, "number", el.valueAsNumber);
                else {
                    const value = el.value;
                    if (el.type === "password") el.value = "";
                    action(e, "text", value);
                }
            });
            return tree;
            """)
    private static native JSObject create(JSObject canvas, Consumer<JSObject> send);

    /// Keeps flag masks in sync with the bridge contract.
    @JS.Coerce
    @JS(args = {"tree", "name", "mask"}, value = "tree.flags[name] = mask;")
    private static native void defineFlag(JSObject tree, String name, int mask);

    /// Updates only changed nodes, preserving focus and selection on unrelated commits.
    @JS.Coerce
    @JS(args = {"tree", "id", "role", "name", "value", "flags", "children", "min", "max", "now"}, value = """
            const f = tree.flags;
            const type = role === "textbox" ? (flags & (f.PASSWORD | f.SENSITIVE) ? "password" : "text") : role === "slider" ? "range" : "";
            let el = tree.nodes.get(id);
            if (!el || el.dataset.role !== role || (type && el.type !== type)) {
                const next = document.createElement(type ? "input" : "div");
                if (type) next.type = type;
                next.dataset.node = id;
                next.dataset.role = role;
                next.id = tree.canvas.id + "-a11y-" + id;
                if (role !== "text") next.setAttribute("role", role);
                el?.replaceWith(next);
                tree.nodes.set(id, el = next);
            }
            const attr = (key, val) => {
                if (val == null) el.removeAttribute("aria-" + key);
                else el.setAttribute("aria-" + key, String(val));
            };
            if (role === "text" || role === "status" || role === "alert" || role === "tooltip") {
                const content = role === "text" ? name || value : value || name;
                if (el.textContent !== content) el.textContent = content;
                if (role === "status") attr("live", "polite");
            } else attr("label", name || null);
            const enabled = !!(flags & f.ENABLED);
            attr("disabled", enabled ? null : true);
            if (type || flags & f.FOCUSABLE) el.tabIndex = enabled && (flags & f.FOCUSABLE) ? 0 : -1;
            else el.removeAttribute("tabindex");
            if (type) el.disabled = !enabled;
            if (role === "textbox") {
                el.readOnly = !!(flags & f.READ_ONLY);
                if (type !== "password" && el.value !== value) el.value = value;
            }
            if (role === "dialog") attr("modal", !!(flags & f.MODAL));
            if (["checkbox","radio","switch"].includes(role))
                attr("checked", role === "checkbox" && flags & f.MIXED ? "mixed" : !!(flags & f.CHECKED));
            if (["tab","row","gridcell","treeitem"].includes(role)) attr("selected", !!(flags & f.SELECTED));
            if (["treeitem","combobox"].includes(role)) attr("expanded", !!(flags & f.EXPANDED));
            if (role === "slider" || role === "progressbar" || role === "separator") {
                attr("valuemin", Number.isFinite(min) ? min : null);
                attr("valuemax", Number.isFinite(max) ? max : null);
                attr("valuenow", Number.isFinite(now) ? now : null);
                attr("valuetext", value || null);
                if (role === "slider") {
                    el.min = Number.isFinite(min) ? min : "";
                    el.max = Number.isFinite(max) ? max : "";
                    el.step = "any";
                    if (Number.isFinite(now)) el.value = now;
                }
            }
            el.orutoChildren = children ? children.split(" ") : [];
            tree.dirty.add(id);
            """)
    private static native void update(JSObject tree, String id, String role, String name, String value, int flags,
                                      String children, double min, double max, double now);

    /// Reconciles child order after all nodes in this revision exist.
    @JS.Coerce
    @JS(args = {"tree", "root", "focus"}, value = """
            const {host, canvas, nodes, dirty} = tree;
            if (!host.isConnected) canvas.after(host);
            const top = nodes.get(root);
            if (top && top.parentNode !== host) host.replaceChildren(top);
            for (const id of dirty) {
                const el = nodes.get(id);
                if (!el || el.tagName === "INPUT") continue;
                let cursor = el.firstElementChild;
                for (const key of el.orutoChildren) {
                    const child = nodes.get(key);
                    if (!child) continue;
                    if (cursor !== child) el.insertBefore(child, cursor);
                    cursor = child.nextElementSibling;
                }
                while (cursor) {
                    const next = cursor.nextElementSibling;
                    cursor.remove();
                    cursor = next;
                }
            }
            dirty.clear();
            if (top) canvas.setAttribute("aria-owns", top.id);
            const active = nodes.get(focus);
            if (active) canvas.setAttribute("aria-activedescendant", active.id);
            else canvas.removeAttribute("aria-activedescendant");
            """)
    private static native void commit(JSObject tree, String root, String focus);

    /// Removes a retired identity, including its action target.
    @JS.Coerce
    @JS(args = {"tree", "id"}, value = "tree.nodes.get(id)?.remove(); tree.nodes.delete(id);")
    private static native void remove(JSObject tree, String id);

    /// Canvas clones preserve ARIA attributes.
    @JS(args = {"tree", "canvas"}, value = "tree.canvas = canvas;")
    private static native void replace(JSObject tree, JSObject canvas);

    /// Clears all browser references to the detached semantic source.
    @JS(args = "tree", value = """
            tree.canvas.removeAttribute("aria-owns");
            tree.canvas.removeAttribute("aria-activedescendant");
            tree.host.remove();
            tree.host.replaceChildren();
            tree.nodes.clear();
            tree.dirty.clear();
            """)
    private static native void clear(JSObject tree);
}
