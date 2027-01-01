package org.glavo.oruto.widgets.document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Computes structural edits to an existing table against one document snapshot.
@NotNullByDefault
record DocumentTableOps(RichDocument doc, DocumentSelection sel) {
    /// Table replacement and optional caret move to apply in the same undo step.
    @NotNullByDefault
    record Change(int[] path, DocumentBlock.TableBlock table, @Nullable DocumentPosition caret, String label) {}

    /// Inserts a table row above or below the row containing the caret.
    @Nullable Change insertRow(boolean above) {
        @Nullable var loc = activeTableCellLocation();
        if (loc == null) return null;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        int insertAt = above ? loc.row() : loc.row() + 1;
        var cells = new ArrayList<DocumentBlock.TableCellNode>(table.columnCount());
        for (int c = 0; c < table.columnCount(); c++) {
            cells.add(DocumentBlock.TableCellNode.empty());
        }
        var nextRows = new ArrayList<>(table.rows());
        nextRows.add(insertAt, new DocumentBlock.TableRowNode(DocumentNodeId.next(), false, cells));
        int nextRow = loc.row() + 1;
        int targetRow = Math.clamp(nextRow, 0, nextRows.size() - 1);
        var caret = new DocumentPosition(
                RichDocument.append(loc.tablePath(), targetRow, 0, 0), 0);
        return new Change(loc.tablePath(), table.withRows(nextRows), caret, "Insert Row");
    }

    /// Inserts a table column left or right of the column containing the caret.
    @Nullable Change insertColumn(boolean left) {
        @Nullable var loc = activeTableCellLocation();
        if (loc == null) return null;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        int insertCol = left ? loc.col() : loc.col() + 1;
        var nextWeights = new ArrayList<>(table.columnWeights());
        nextWeights.add(Math.clamp(insertCol, 0, nextWeights.size()), 1f);
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (var row : table.rows()) {
            var nextCells = new ArrayList<>(row.cells());
            int colPos = 0;
            int idx = nextCells.size();
            for (int i = 0; i < nextCells.size(); i++) {
                if (colPos >= insertCol) {
                    idx = i;
                    break;
                }
                colPos += nextCells.get(i).colSpan();
            }
            nextCells.add(idx, DocumentBlock.TableCellNode.empty());
            nextRows.add(row.withCells(nextCells));
        }
        var replacement = new DocumentBlock.TableBlock(
                table.id(), nextRows, nextWeights, table.repeatHeaderRow(), table.borderWidth(), table.borderColor());
        return new Change(loc.tablePath(), replacement, null, "Insert Column");
    }

    /// Deletes the row containing the caret (keeps at least 1 row in the table).
    @Nullable Change deleteRow() {
        @Nullable var loc = activeTableCellLocation();
        if (loc == null) return null;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        if (table.rows().size() <= 1) return null;
        var nextRows = new ArrayList<>(table.rows());
        nextRows.remove(loc.row());
        int nextRow = Math.min(loc.row(), nextRows.size() - 1);
        var caret = new DocumentPosition(
                RichDocument.append(loc.tablePath(), nextRow, 0, 0), 0);
        return new Change(loc.tablePath(), table.withRows(nextRows), caret, "Delete Row");
    }

    /// Deletes the column containing the caret (keeps at least 1 column in the table).
    @Nullable Change deleteColumn() {
        @Nullable var loc = activeTableCellLocation();
        if (loc == null) return null;
        var table = (DocumentBlock.TableBlock) doc.blockAt(loc.tablePath());
        if (table.columnCount() <= 1) return null;
        int removeCol = loc.col();
        var nextWeights = new ArrayList<>(table.columnWeights());
        if (removeCol < nextWeights.size()) nextWeights.remove(removeCol);
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (var row : table.rows()) {
            var nextCells = new ArrayList<>(row.cells());
            int colPos = 0;
            for (int i = 0; i < nextCells.size(); i++) {
                var cell = nextCells.get(i);
                if (removeCol >= colPos && removeCol < colPos + cell.colSpan()) {
                    if (cell.colSpan() > 1) {
                        nextCells.set(i, new DocumentBlock.TableCellNode(cell.id(), cell.colSpan() - 1,
                                cell.rowSpan(), cell.blocks(), cell.background(), cell.verticalAlign()));
                    } else if (nextCells.size() > 1) {
                        nextCells.remove(i);
                    }
                    break;
                }
                colPos += cell.colSpan();
            }
            nextRows.add(row.withCells(nextCells));
        }
        var replacement = new DocumentBlock.TableBlock(
                table.id(), nextRows, nextWeights, table.repeatHeaderRow(), table.borderWidth(), table.borderColor());
        int nextCol = Math.min(removeCol, nextWeights.size() - 1);
        var caret = new DocumentPosition(
                RichDocument.append(loc.tablePath(), loc.row(), nextCol, 0), 0);
        return new Change(loc.tablePath(), replacement, caret, "Delete Column");
    }

    /// Merges cells covered by {@code range} into one spanning cell combining their blocks.
    @Nullable Change mergeCells(TableCellRange range) {
        Objects.requireNonNull(range, "range");
        if (!range.isMultiCell()) return null;
        if (!(doc.blockAt(range.tablePath()) instanceof DocumentBlock.TableBlock table)) return null;
        int minR = Math.clamp(range.minRow(), 0, table.rows().size() - 1);
        int maxR = Math.clamp(range.maxRow(), minR, table.rows().size() - 1);
        int minC = Math.clamp(range.minCol(), 0, table.columnCount() - 1);
        int maxC = Math.clamp(range.maxCol(), minC, table.columnCount() - 1);
        int spanRows = maxR - minR + 1;
        int spanCols = maxC - minC + 1;
        var mergedBlocks = new ArrayList<DocumentBlock>();
        @Nullable Color bg = null;
        var align = DocumentBlock.CellVerticalAlign.TOP;
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (int r = 0; r < table.rows().size(); r++) {
            var row = table.rows().get(r);
            if (r < minR || r > maxR) {
                nextRows.add(row);
                continue;
            }
            var nextCells = new ArrayList<DocumentBlock.TableCellNode>();
            for (int c = 0; c < row.cells().size(); c++) {
                var cell = row.cells().get(c);
                if (c >= minC && c <= maxC) {
                    if (bg == null && cell.background() != null) bg = cell.background();
                    if (r == minR && c == minC) align = cell.verticalAlign();
                    for (var b : cell.blocks()) {
                        boolean blank = b instanceof DocumentBlock.ParagraphBlock p
                                && InlineNode.totalLength(p.inlines()) == 0;
                        if (!blank) mergedBlocks.add(b);
                    }
                    if (r == minR && c == minC) {
                        // Placeholder replaced immediately below after gathering content.
                        nextCells.add(cell);
                    }
                } else {
                    nextCells.add(cell);
                }
            }
            nextRows.add(row.withCells(nextCells));
        }
        var targetRow = nextRows.get(minR);
        var targetCells = new ArrayList<>(targetRow.cells());
        int insertIdx = Math.min(minC, targetCells.size() - 1);
        var merged = new DocumentBlock.TableCellNode(
                DocumentNodeId.next(), spanCols, spanRows,
                mergedBlocks.isEmpty() ? List.of(DocumentBlock.ParagraphBlock.empty()) : mergedBlocks,
                bg, align);
        targetCells.set(insertIdx, merged);
        nextRows.set(minR, targetRow.withCells(targetCells));
        var caret = new DocumentPosition(
                RichDocument.append(range.tablePath(), minR, insertIdx, 0), 0);
        return new Change(range.tablePath(), table.withRows(nextRows), caret, "Merge Cells");
    }

    /// Splits a merged cell at {@code (row, cellIndex)} back into 1x1 cells.
    @Nullable Change splitCell(int[] tablePath, int rowIdx, int cellIdx) {
        if (!(doc.blockAt(tablePath) instanceof DocumentBlock.TableBlock table)) return null;
        var row = table.rows().get(rowIdx);
        var cell = row.cells().get(cellIdx);
        if (cell.colSpan() == 1 && cell.rowSpan() == 1) return null;
        var nextRows = new ArrayList<>(table.rows());
        var rowCells = new ArrayList<>(row.cells());
        rowCells.set(cellIdx, new DocumentBlock.TableCellNode(
                cell.id(), 1, 1, cell.blocks(), cell.background(), cell.verticalAlign()));
        for (int extra = 1; extra < cell.colSpan(); extra++) {
            rowCells.add(cellIdx + extra, DocumentBlock.TableCellNode.empty());
        }
        nextRows.set(rowIdx, row.withCells(rowCells));
        for (int dr = 1; dr < cell.rowSpan() && rowIdx + dr < nextRows.size(); dr++) {
            var below = nextRows.get(rowIdx + dr);
            var belowCells = new ArrayList<>(below.cells());
            int insertPos = Math.min(cellIdx, belowCells.size());
            for (int c = 0; c < cell.colSpan(); c++) {
                belowCells.add(insertPos + c, DocumentBlock.TableCellNode.empty());
            }
            nextRows.set(rowIdx + dr, below.withCells(belowCells));
        }
        return new Change(tablePath, table.withRows(nextRows), null, "Split Cell");
    }

    /// Replaces column weights of the table at {@code tablePath}.
    @Nullable Change setColumnWeights(int[] tablePath, List<Float> weights) {
        if (!(doc.blockAt(tablePath) instanceof DocumentBlock.TableBlock table)) return null;
        return new Change(tablePath, table.withColumnWeights(weights), null, "Resize Column");
    }

    /// Sets or clears background color on every cell covered by {@code range}.
    @Nullable Change setCellBackground(TableCellRange range, @Nullable Color background) {
        if (!(doc.blockAt(range.tablePath()) instanceof DocumentBlock.TableBlock table)) return null;
        var nextRows = new ArrayList<DocumentBlock.TableRowNode>(table.rows().size());
        for (int r = 0; r < table.rows().size(); r++) {
            var row = table.rows().get(r);
            if (r < range.minRow() || r > range.maxRow()) {
                nextRows.add(row);
                continue;
            }
            var nextCells = new ArrayList<DocumentBlock.TableCellNode>(row.cells().size());
            for (int c = 0; c < row.cells().size(); c++) {
                var cell = row.cells().get(c);
                nextCells.add(c >= range.minCol() && c <= range.maxCol() ? cell.withBackground(background) : cell);
            }
            nextRows.add(row.withCells(nextCells));
        }
        return new Change(range.tablePath(), table.withRows(nextRows), null, "Cell Background");
    }

    /// Checks whether {@code path} addresses an existing {@link DocumentBlock.TableBlock}.
    static boolean isTablePath(RichDocument doc, int[] path) {
        if (path.length == 0) return false;
        try {
            return doc.blockAt(path) instanceof DocumentBlock.TableBlock;
        } catch (IndexOutOfBoundsException | IllegalArgumentException _) {
            return false;
        }
    }

    /// Resolved table path + row + cell index enclosing the current caret.
    @NotNullByDefault
    private record TableCellLoc(int @Unmodifiable [] tablePath, int row, int col) {}

    /// Finds the innermost table cell enclosing the caret, or {@code null} if outside tables.
    private @Nullable TableCellLoc activeTableCellLocation() {
        int[] path = sel.focus().blockPath();
        for (int len = path.length - 3; len >= 1; len--) {
            int[] candidate = Arrays.copyOf(path, len);
            if (isTablePath(doc, candidate)) {
                return new TableCellLoc(candidate, path[len], path[len + 1]);
            }
        }
        return null;
    }
}
