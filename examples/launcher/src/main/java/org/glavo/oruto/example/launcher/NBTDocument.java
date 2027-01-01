package org.glavo.oruto.example.launcher;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Independent save point and history for a virtual NBT file.
@NotNullByDefault
final class NBTDocument {
    /// Active tree.
    final Signal<NBTNode> root;
    /// Last saved version.
    private final Signal<NBTNode> saved;
    /// Older versions.
    private final ArrayDeque<NBTNode> past = new ArrayDeque<>();
    /// Undone versions.
    private final ArrayDeque<NBTNode> future = new ArrayDeque<>();
    /// New keys are never reused after undo.
    private int sequence;

    /// Creates a nested, deterministic level, player or raid document.
    NBTDocument(String file, String world, long seed) {
        boolean player = file.contains("player_data");
        boolean raids = file.contains("raids");
        var entries = new ArrayList<NBTNode>();
        for (int i = 0; i < 32; i++) {
            entries.add(new NBTNode(++sequence, "[" + i + "]", NBTValueType.COMPOUND, null, List.of(
                    scalar("Id", NBTValueType.STRING, InstanceLibrary.prefix(i)),
                    scalar("Count", NBTValueType.BYTE, "" + (i + 1)),
                    scalar("Pos", NBTValueType.INT_ARRAY, i + ", 64, " + i * 3),
                    scalar("Health", NBTValueType.FLOAT, "20.0"))));
        }
        var list = new NBTNode(++sequence, player ? "Inventory" : raids ? "Raids" : "Entities",
                NBTValueType.LIST, null, entries);
        var data = new NBTNode(++sequence, "Data", NBTValueType.COMPOUND, null, List.of(
                scalar("DataVersion", NBTValueType.INT, "4189"), scalar("LevelName", NBTValueType.STRING, world),
                scalar("Seed", NBTValueType.LONG, "" + seed), scalar("Time", NBTValueType.LONG, "14731"),
                scalar("SpawnY", NBTValueType.SHORT, "82"), scalar("BorderSize", NBTValueType.DOUBLE, "4000.5"), list));
        var initial = new NBTNode(++sequence, file, NBTValueType.COMPOUND, null, List.of(data));
        saved = Signal.of(initial);
        root = Signal.of(initial);
    }

    /// Creates a leaf node with an independent key.
    private NBTNode scalar(String name, NBTValueType type, String value) {
        return new NBTNode(++sequence, name, type, value, List.of());
    }

    /// Whether the current tree differs from the save point.
    boolean dirty() {
        return !saved.get().equals(root.get());
    }

    /// Finds the current version of a tag.
    Optional<NBTNode> find(int key) {
        return root.get().walk().filter(node -> node.id() == key).findFirst();
    }

    /// Rejects malformed scalars without recording an edit.
    boolean edit(int id, String value) {
        var tag = find(id).orElseThrow();
        if (tag.type().container() || !tag.type().accepts(value)) return false;
        commit(replace(root.peek(), id, new NBTNode(id, tag.name(), tag.type(), value, List.of())));
        return true;
    }

    /// Compound names are unique and lists are homogeneous.
    boolean canAdd(NBTNode parent, String name, NBTValueType type) {
        if (name.isBlank() || !parent.type().container()) return false;
        return parent.children().stream().noneMatch(child -> child.name().equals(name)
                || parent.type() == NBTValueType.LIST && type != child.type());
    }

    /// Appends a validated tag.
    void add(int id, String name, NBTValueType type, String value) {
        var parent = find(id).orElseThrow();
        if (!canAdd(parent, name, type) || !type.accepts(value)) throw new IllegalArgumentException(name);
        var children = new ArrayList<>(parent.children());
        children.add(new NBTNode(++sequence, name, type, type.container() ? null : value, List.of()));
        commit(replace(root.peek(), id, parent.withChildren(children)));
    }

    /// Protects the file root.
    void delete(int id) {
        var current = root.peek();
        if (current.id() != id) commit(replace(current, id, null));
    }

    /// Reuses untouched subtrees across history entries.
    private static NBTNode replace(NBTNode node, int id, @Nullable NBTNode replacement) {
        if (node.id() == id) return java.util.Objects.requireNonNull(replacement);
        if (node.children().isEmpty()) return node;
        var children = new ArrayList<NBTNode>();
        boolean changed = false;
        for (var child : node.children()) {
            @Nullable var next = child.id() == id ? replacement : replace(child, id, replacement);
            if (next != null) children.add(next);
            changed |= next != child;
        }
        return changed ? node.withChildren(children) : node;
    }

    /// Clears the redo branch after a fresh change.
    private void commit(NBTNode next) {
        if (next.equals(root.peek())) return;
        past.push(root.peek());
        future.clear();
        root.set(next);
    }

    /// Restores the preceding version.
    void undo() {
        if (past.isEmpty()) return;
        future.push(root.peek());
        root.set(past.pop());
    }

    /// Reapplies the next version.
    void redo() {
        if (future.isEmpty()) return;
        past.push(root.peek());
        root.set(future.pop());
    }

    /// Moves the in-memory save point.
    void save() { saved.set(root.peek()); }

    /// Reverts to the latest save and remains undoable.
    void revert() { commit(saved.peek()); }
}
