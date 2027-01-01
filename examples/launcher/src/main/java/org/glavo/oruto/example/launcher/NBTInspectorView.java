package org.glavo.oruto.example.launcher;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTreeTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Virtual tree editor with file-local histories and ancestor-preserving search.
@NotNullByDefault
final class NBTInspectorView {
    /// Window controls.
    private final LauncherUI ui;
    /// Documents opened so far.
    private final Map<String, NBTDocument> files = new HashMap<>();
    /// Level chosen by a world shortcut.
    private final Signal<String> level = Signal.of("level.dat");
    /// Current document key.
    final Signal<String> file = Signal.of("level.dat");
    /// Retained filter.
    final Signal<String> search = Signal.of("");
    /// Stable tag selection.
    private final SelectionModel<Object> selection = new SelectionModel<>(SelectionMode.SINGLE);
    /// Currently mounted table for expansion changes.
    private @Nullable VirtualTreeTableWidget<NBTNode> table;
    /// Parent to disclose after its new child reaches the rebuilt tree.
    private int revealParent = -1;
    /// Previous click for the double-click editor.
    private long clickTime;
    /// Row key of the previous click.
    private int clicked = -1;

    /// Seeds the three standard documents.
    NBTInspectorView(LauncherUI ui) {
        this.ui = ui;
        for (String key : List.of("level.dat", "player_data.dat", "raids.dat")) {
            files.put(key, new NBTDocument(key, "North Basin", 874136515L));
        }
    }

    /// Opens a world's own level file, keeping previous unsaved changes.
    void open(WorldSaveEntry world) {
        files.computeIfAbsent(world.nbtFileId(), key -> new NBTDocument(key, world.name(), world.seed()));
        level.set(world.nbtFileId());
        choose(world.nbtFileId());
    }

    /// Clears selection when changing documents.
    private void choose(String key) {
        selection.clear();
        search.set("");
        table = null;
        file.set(key);
    }

    /// Active document including its undo stack.
    NBTDocument document() {
        return files.get(file.get());
    }

    /// Selected tag if it still exists.
    private Optional<NBTNode> selected() {
        return selection.selectedKeys().get().stream().findFirst().flatMap(key -> document().find((int) key));
    }

    /// File, history and mutation controls.
    WidgetSpec build() {
        var m = ui.m();
        return ui.card(bar(Box.of(Switch.of(level, key -> ComboBox.controlled(
                                List.of(key, "player_data.dat", "raids.dat"), name -> name, file, this::choose))).width(215),
                        Box.of(TextField.controlled(search, search::set).placeholder(m.search()).clearable(true)).width(180),
                        Badge.of(Signal.computed(() -> document().dirty() ? m.unsaved() : m.saved()))),
                bar(ActionButton.of(m.undo(), () -> document().undo()), ActionButton.of(m.redo(), () -> document().redo()),
                        ActionButton.of(m.edit(), this::editSelected).disabled(Signal.computedBoolean(() ->
                                selected().map(n -> n.type().container()).orElse(true))),
                        ActionButton.of(m.addTag(), () -> selected().ifPresent(n -> editor(n, true)))
                                .disabled(Signal.computedBoolean(() -> selected().map(n -> !n.type().container()).orElse(true))),
                        ActionButton.of(m.remove(), () -> selected().ifPresent(n -> document().delete(n.id())))
                                .disabled(Signal.computedBoolean(() -> selected().map(n -> n == document().root.get()).orElse(true))),
                        ActionButton.of(m.revert(), () -> document().revert()), primary(m.save(), () -> document().save())),
                Box.of(Switch.of(Signal.computed(() -> new View(document().root.get(), search.get().strip().toLowerCase(Locale.ROOT))),
                        view -> () -> buildTable(view))).height(445));
    }

    /// Snapshot controlling table replacement on structural changes.
    @NotNullByDefault
    private record View(NBTNode root, String query) {
        /// Case-insensitive matching on names and scalar content.
        boolean matches(NBTNode node) {
            return node.name().toLowerCase(Locale.ROOT).contains(query)
                    || node.scalarValue() != null && node.scalarValue().toLowerCase(Locale.ROOT).contains(query);
        }
    }

    /// Restores expanded rows and exposes matching descendants during search.
    private VirtualTreeTableWidget<NBTNode> buildTable(View view) {
        var m = ui.m();
        var columns = List.of(
                new TableColumn<NBTNode>("name", m.tagName(), 265, 90, 600, true, null, (node, _) ->
                        Text.of(Signal.computed(() -> node.get().name())).color(Signal.computed(() ->
                                !view.query().isEmpty() && view.matches(node.get()) ? ui.palette().accent() : ui.palette().textPrimary()))),
                new TableColumn<NBTNode>("type", m.type(), 145, 75, 250, true, null, (node, _) ->
                        Switch.of(Signal.computed(() -> node.get().type()), type ->
                                Badge.of(type.name(), type.container() ? Tone.ACCENT : Tone.INFORMATIVE))),
                new TableColumn<NBTNode>("value", m.value(), 370, 90, 720, true, null, (node, _) ->
                        Text.of(Signal.computed(() -> node.get().type().container()
                                ? "[" + node.get().children().size() + "]" : String.valueOf(node.get().scalarValue())))));
        var root = view.root();
        var next = new VirtualTreeTableWidget<>(root, columns, 36, selection);
        if (!view.query().isEmpty()) {
            next.projection().setExpandedKeys(root.walk().filter(n -> n.type().container())
                    .map(n -> (Object) n.id()).collect(java.util.stream.Collectors.toSet()));
            next.filter(view::matches);
        } else {
            if (table != null) {
                var expanded = new java.util.HashSet<>(table.projection().expandedKeys().peek());
                if (revealParent >= 0) expanded.add(revealParent);
                next.projection().setExpandedKeys(expanded);
            } else if (root.children().isEmpty()) next.projection().setExpandedKeys(Set.of(root.id()));
            else next.projection().setExpandedKeys(Set.of(root.id(), root.children().getFirst().id()));
        }
        revealParent = -1;
        next.onKey(EventPhase.CAPTURING, e -> {
            if (e.event().action() == KeyAction.DOWN && e.event().physicalKey() == PhysicalKey.ENTER) {
                editSelected();
                e.preventDefault();
                e.stopPropagation();
            }
        });
        next.onPointerObserved(e -> {
            if (e.event().action() == PointerAction.UP) {
                long time = e.event().timestampNanos();
                int key = selected().map(NBTNode::id).orElse(-1);
                if (key == clicked && time - clickTime < 400_000_000) editSelected();
                clicked = key;
                clickTime = time;
            }
        });
        table = next;
        return next;
    }

    /// Current flattened row count.
    int visibleRows() {
        return table == null ? 0 : table.visibleRows().size();
    }

    /// Changes a disclosure without rebuilding the document.
    void expand(int id) {
        if (table != null) table.setExpanded(id, true);
    }

    /// Discloses the parent even when it had no children before the edit.
    void add(int parent, String name, NBTValueType type, String value) {
        document().add(parent, name, type, value);
        revealParent = parent;
    }

    /// Edits scalar values only.
    private void editSelected() {
        selected().filter(node -> !node.type().container()).ifPresent(node -> editor(node, false));
    }

    /// Validates the prospective edit before enabling Save.
    private void editor(NBTNode node, boolean add) {
        var m = ui.m();
        var doc = document();
        var name = Signal.of(add ? "" : node.name());
        var type = Signal.of(add ? NBTValueType.STRING : node.type());
        var value = Signal.of(add ? "" : String.valueOf(node.scalarValue()));
        var valid = Signal.computedBoolean(() -> (!add || doc.canAdd(node, name.get(), type.get()))
                && type.get().accepts(value.get()));
        ui.show(add ? m.addTag() : m.edit() + " · " + node.name(), column(
                add ? TextField.controlled(name, name::set).placeholder(m.tagName()) : ui.note(node.type().name()),
                add ? ComboBox.controlled(List.of(NBTValueType.values()), NBTValueType::name, type, t -> {
                    type.set(t);
                    value.set("");
                }) : Box.empty(),
                TextField.controlled(value, value::set).placeholder(m.value())
                        .disabled(Signal.computedBoolean(() -> type.get().container())),
                Text.of(Signal.computed(() -> valid.get() ? "" : m.invalid())),
                ui.actions(m.save(), () -> {
                    if (add) {
                        add(node.id(), name.peek(), type.peek(), value.peek());
                    } else doc.edit(node.id(), value.peek());
                    ui.close();
                }, valid::get)));
    }
}
