package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.host.ItemActivationPolicy;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BreadcrumbItem;
import org.glavo.oruto.widgets.BreadcrumbWidget;
import org.glavo.oruto.widgets.ButtonBarItem;
import org.glavo.oruto.widgets.ButtonBarWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.collection.TableColumn;
import org.glavo.oruto.widgets.collection.VirtualTableWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Package-private view builders extracted from {@link FileChooserWidget} covering breadcrumbs,
/// path editing, new-folder creation, places sidebar, preview split, entry table, and footer bar.
@NotNullByDefault
final class FileChooserViews {
    /// Timestamp formatter used in the expanded table's Modified column.
    private static final DateTimeFormatter MODIFIED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.systemDefault());
    /// Maximum ancestor walk depth protecting breadcrumb construction against custom cyclic sources.
    private static final int MAX_BREADCRUMB_DEPTH = 64;

    private FileChooserViews() {}

    /// Builds the interactive breadcrumb bar derived from the active directory.
    static Widget buildBreadcrumbBar(FileChooserWidget owner) {
        return SwitchWidget.of(owner.currentDir, dir -> {
            var segments = new ArrayList<Path>();
            @Nullable Path cursor = dir;
            int guard = 0;
            while (cursor != null && guard++ < MAX_BREADCRUMB_DEPTH) {
                segments.add(cursor);
                @Nullable Path parent = owner.fileSystem.parentOf(cursor);
                if (parent == null || parent.equals(cursor)) break;
                cursor = parent;
            }
            Collections.reverse(segments);
            var items = new ArrayList<BreadcrumbItem>(segments.size());
            for (int i = 0; i < segments.size(); i++) {
                Path seg = segments.get(i);
                String label = FileChooserWidget.leafName(seg);
                if (i == segments.size() - 1) {
                    items.add(BreadcrumbItem.current(label));
                } else {
                    items.add(BreadcrumbItem.of(label, () -> owner.navigateTo(seg)));
                }
            }
            var breadcrumb = BreadcrumbWidget.of(items).maxVisible(5);
            breadcrumb.testTag("file-chooser-breadcrumb");
            return BoxWidget.create().child(breadcrumb).style(s -> s
                    .paddingInline(8).paddingBlock(4).borderWidth(1)
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(owner.theme().metrics().radiusSm()))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(owner.theme().palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> owner.theme().palette().borderSubtle()));
        });
    }

    /// Builds the editable text field replacing the breadcrumb bar.
    static Widget buildPathEditor(FileChooserWidget owner) {
        var field = TextFieldWidget.controlled(owner.pathDraft, owner.pathDraft::set)
                .placeholder("Enter directory path...")
                .size(ControlSize.S)
                .onSubmit(() -> submitPath(owner));
        field.testTag("file-chooser-path-input");
        owner.pathField = field;

        var goBtn = ActionButtonWidget.of("Go", () -> submitPath(owner))
                .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
        var doneBtn = ActionButtonWidget.of("Cancel", () -> owner.editingPath.set(false))
                .size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        return FlexWidget.create(FlexDirection.INLINE).gap(6)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1f).applyTo(field), goBtn, doneBtn);
    }

    private static void submitPath(FileChooserWidget owner) {
        @Nullable Path resolved = owner.fileSystem.resolveInput(owner.currentDir.peek(), owner.pathDraft.peek());
        if (resolved == null) {
            owner.errorMessage.set("Invalid or restricted path: " + owner.pathDraft.peek());
            return;
        }
        owner.navigateTo(resolved);
    }

    /// Builds the inline directory-creation input strip.
    static Widget buildNewFolderStrip(FileChooserWidget owner) {
        var input = TextFieldWidget.controlled(owner.newDirectoryName, owner.newDirectoryName::set)
                .placeholder("New folder name")
                .size(ControlSize.S)
                .onSubmit(() -> owner.createDirectory(owner.newDirectoryName.peek()));
        input.testTag("file-chooser-new-folder-input");

        var createBtn = ActionButtonWidget.of("Create", () -> owner.createDirectory(owner.newDirectoryName.peek()))
                .size(ControlSize.S).variant(ControlVariant.ACCENT);
        var cancelBtn = ActionButtonWidget.of("Cancel", () -> {
            owner.creatingDirectory.set(false);
            owner.newDirectoryName.set("");
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);

        return FlexWidget.create(FlexDirection.INLINE).gap(6)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1f).applyTo(input), createBtn, cancelBtn);
    }

    /// Builds the compact single-column body (`< 600dp`, ideal for `320x240` DRM/KMS and TUI screens).
    static Widget buildCompactBody(FileChooserWidget owner) {
        var items = new ArrayList<Widget>();
        var places = owner.fileSystem.places();
        if (!places.isEmpty()) {
            FilePlace initial = FileChooserWidget.findActivePlace(places, owner.currentDir.peek());
            var selectedPlace = Signal.of(initial);
            var placePicker = ComboBoxWidget.controlled(places, FilePlace::label, selectedPlace, place -> {
                selectedPlace.set(place);
                owner.navigateTo(place.path());
            });
            placePicker.testTag("file-chooser-place-switcher");
            items.add(placePicker);
        }
        items.add(FlexLayoutData.grow(1f).applyTo(buildTable(owner, true)));
        return FlexWidget.create(FlexDirection.BLOCK).gap(6).children(items.toArray(Widget[]::new));
    }

    /// Builds the desktop split-pane body (`>= 600dp`), adding the optional preview pane when requested.
    static Widget buildExpandedBody(FileChooserWidget owner, boolean showPreview) {
        var places = owner.fileSystem.places();
        Widget tableArea = showPreview && owner.options.previewBuilder() != null
                ? buildTableWithPreview(owner)
                : buildTable(owner, false);
        if (places.isEmpty()) {
            return tableArea;
        }
        var sidebar = buildPlacesSidebar(owner, places);
        return SplitPaneWidget.horizontal(sidebar, tableArea).ratio(0.24f);
    }

    /// Pairs the desktop table with the caller-provided reactive preview pane.
    private static Widget buildTableWithPreview(FileChooserWidget owner) {
        var builder = Objects.requireNonNull(owner.options.previewBuilder());
        var previewPane = SwitchWidget.of(owner.previewEntry, entry -> {
            @Nullable var spec = builder.apply(entry);
            if (spec != null) {
                return spec.materialize();
            }
            var hint = TextWidget.of(entry == null ? "Select an item to preview" : entry.name());
            hint.style(s -> s.fontSize(12).bind(StyleKey.FOREGROUND, () -> owner.theme().palette().textSecondary()));
            return BoxWidget.create().child(hint).style(s -> s.paddingInline(12).paddingBlock(12));
        });
        var previewCard = BoxWidget.create().child(previewPane).style(s -> s
                .paddingInline(8).paddingBlock(8).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(owner.theme().metrics().radiusSm()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(owner.theme().palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> owner.theme().palette().borderSubtle()));
        previewCard.testTag("file-chooser-preview");
        return SplitPaneWidget.horizontal(buildTable(owner, false), previewCard).ratio(0.68f);
    }

    /// Builds the quick-access Places sidebar list.
    private static Widget buildPlacesSidebar(FileChooserWidget owner, @Unmodifiable List<FilePlace> places) {
        var buttons = new ArrayList<Widget>(places.size());
        for (FilePlace place : places) {
            var btn = ActionButtonWidget.of(place.label(), () -> owner.navigateTo(place.path()))
                    .size(ControlSize.S)
                    .controlStyle(ControlStyle.QUIET)
                    .variant(ControlVariant.SECONDARY);
            btn.testTag("file-chooser-place-" + place.id());
            Path placePath = place.path().toAbsolutePath().normalize();
            boolean initiallyActive = owner.currentDir.peek().equals(placePath);
            btn.variant(initiallyActive ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
            btn.controlStyle(initiallyActive ? ControlStyle.FILL : ControlStyle.OUTLINE);
            btn.attachMountEffect(scope -> scope.watch(
                    () -> owner.currentDir.get().equals(placePath),
                    (_, active) -> FileChooserWidget.applyUIUpdate(btn, () -> {
                        btn.variant(active ? ControlVariant.ACCENT : ControlVariant.SECONDARY);
                        btn.controlStyle(active ? ControlStyle.FILL : ControlStyle.OUTLINE);
                    })));
            buttons.add(btn);
        }
        var col = FlexWidget.create(FlexDirection.BLOCK).gap(2).children(buttons.toArray(Widget[]::new));
        var box = BoxWidget.create().child(col).style(s -> s
                .paddingInline(6).paddingBlock(6).borderWidth(1)
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(owner.theme().metrics().radiusSm()))
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(owner.theme().palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> owner.theme().palette().borderSubtle()));
        box.testTag("file-chooser-places");
        return box;
    }

    /// Builds the virtualized entry table for compact or expanded widths.
    private static Widget buildTable(FileChooserWidget owner, boolean compact) {
        var columns = new ArrayList<TableColumn<FileEntry>>();
        columns.add(new TableColumn<>(
                "name", "Name", compact ? 180f : 260f, 80f, 640f, true, null,
                (row, _) -> buildCell(owner, row, entry -> (entry.directory() ? "[DIR] " : "") + entry.name())));
        columns.add(new TableColumn<>(
                "size", "Size", compact ? 64f : 88f, 48f, 180f, true, null,
                (row, _) -> buildCell(owner, row, entry -> entry.directory() ? "--" : FileEntry.formatSize(entry.sizeBytes()))));
        if (!compact) {
            columns.add(new TableColumn<>(
                    "modified", "Modified", 140f, 88f, 260f, true, null,
                    (row, _) -> buildCell(owner, row, entry -> entry.lastModified() == null
                            ? "--" : MODIFIED_FORMAT.format(entry.lastModified()))));
        }
        var table = new VirtualTableWidget<>(owner.proxy, FileEntry::path, columns, compact ? 28f : 30f, owner.selection);
        table.testTag("file-chooser-table");
        return table;
    }

    /// Builds a single table cell handling double-click and platform single-click activation.
    private static Widget buildCell(
            FileChooserWidget owner,
            ReadableSignal<FileEntry> row,
            Function<FileEntry, String> textFn
    ) {
        var label = TextWidget.bind(() -> textFn.apply(row.get()))
                .maxLines(1)
                .overflow(TextOverflow.ELLIPSIS);
        label.style(s -> s.fontSize(12.5f)
                .bind(StyleKey.FOREGROUND, () -> owner.theme().palette().textPrimary()));
        var cell = BoxWidget.create().child(label).style(s -> s.paddingInline(6).paddingBlock(4));
        cell.onPointer(EventPhase.AT_TARGET, route -> {
            if (route.event().action() != PointerAction.DOWN || route.event().button() != 1) return;
            FileEntry entry = row.peek();
            boolean singleClick = owner.environment().get(Environment.PLATFORM_BEHAVIOR).itemActivationPolicy()
                    == ItemActivationPolicy.SINGLE_CLICK;
            int mods = route.event().modifiersMask();
            boolean plainMods = (mods & (KeyEvent.SHIFT | KeyEvent.CTRL | KeyEvent.META)) == 0;
            if (route.clickCount() >= 2
                    || (singleClick && plainMods && entry.directory())) {
                owner.activateEntry(entry);
            }
        });
        return cell;
    }

    /// Builds the footer with optional save filename, filter selector, custom accessory, and platform button bar.
    static Widget buildFooter(FileChooserWidget owner) {
        var rows = new ArrayList<Widget>();
        if (owner.options.mode() == FileDialogMode.SAVE_FILE) {
            var nameLabel = TextWidget.of("File name:");
            nameLabel.style(s -> s.fontSize(12.5f).bind(StyleKey.FOREGROUND, () -> owner.theme().palette().textSecondary()));
            var nameField = TextFieldWidget.controlled(owner.fileName, value -> {
                owner.fileName.set(value);
                if (owner.errorMessage.peek() != null) owner.errorMessage.set(null);
            }).placeholder("Enter file name...").size(ControlSize.S).onSubmit(owner::confirm);
            nameField.testTag("file-chooser-filename");
            owner.fileNameField = nameField;
            rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(nameLabel, FlexLayoutData.grow(1f).applyTo(nameField)));
        }

        var actionRow = new ArrayList<Widget>();
        if (!owner.filterChoices.isEmpty()) {
            var selectedChoice = Signal.of(owner.filterChoices.get(
                    Math.clamp(owner.activeFilterIndex.peek(), 0, owner.filterChoices.size() - 1)));
            var filterCombo = ComboBoxWidget.controlled(
                    owner.filterChoices, FileChooserWidget.FilterChoice::label, selectedChoice, choice -> {
                        selectedChoice.set(choice);
                        owner.setActiveFilterIndex(choice.index());
                    });
            filterCombo.testTag("file-chooser-filter");
            actionRow.add(filterCombo);
        }
        if (owner.options.accessoryBuilder() != null) {
            Widget accessory = owner.options.accessoryBuilder().get().materialize();
            accessory.testTag("file-chooser-accessory");
            actionRow.add(accessory);
        }
        actionRow.add(FlexLayoutData.grow(1f).applyTo(BoxWidget.create()));

        String confirmLabel = switch (owner.options.mode()) {
            case OPEN_FILE, OPEN_MULTIPLE -> "Open";
            case SAVE_FILE -> "Save";
            case SELECT_DIRECTORY -> "Select Folder";
        };
        var cantConfirm = Signal.computedBoolean(() -> !owner.canConfirmSignal.get());
        var buttons = ButtonBarWidget.of(
                ButtonBarItem.cancel("Cancel", owner::cancel).withId("cancel"),
                ButtonBarItem.primary(confirmLabel, owner::confirm).withId("confirm").withDisabled(cantConfirm)
        );
        buttons.testTag("file-chooser-buttons");
        actionRow.add(buttons);

        rows.add(FlexWidget.create(FlexDirection.INLINE).gap(8)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(actionRow.toArray(Widget[]::new)));

        return FlexWidget.create(FlexDirection.BLOCK).gap(6).children(rows.toArray(Widget[]::new));
    }
}
