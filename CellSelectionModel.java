package hsupertable.model.selection;

import javax.swing.*;
import javax.swing.event.ListSelectionListener;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Sélection de cellules de HTable : une liste de plages rectangulaires
 * (indices VUE), comme dans un tableur. C'est la source de vérité.
 * <p>
 * Les deux ListSelectionModel natifs (lignes, colonnes) ne sont plus que la
 * PROJECTION de cette liste, maintenue pour la compatibilité avec Swing : ils
 * contiennent les lignes et colonnes couvertes, pas les cellules exactes. Si du
 * code externe les modifie directement, la liste est reconstruite à partir
 * d'eux (produit des séries de lignes par séries de colonnes).
 */
public class CellSelectionModel {

    private ListSelectionModel rowModel;
    private ListSelectionModel columnModel;
    private final List<CellRange> ranges = new ArrayList<>();
    private int anchorRow = -1;
    private int anchorCol = -1;
    private int leadRow = -1;
    private int leadCol = -1;
    private boolean syncing;

    private final ListSelectionListener axisListener = e -> {
        if (!syncing) {
            rebuildFromAxes();
            fireSelectionChanged(e.getValueIsAdjusting());
        }
    };
    private final List<CellSelectionListener> listeners = new ArrayList<>();

    public CellSelectionModel(ListSelectionModel rowModel, ListSelectionModel columnModel) {
        setRowModel(rowModel);
        setColumnModel(columnModel);
    }

    /** Reconnexion explicite — appelée par HTable.setSelectionModel(...). */
    public void setRowModel(ListSelectionModel newModel) {
        if (rowModel != null) {
            rowModel.removeListSelectionListener(axisListener);
        }
        rowModel = newModel;
        rowModel.addListSelectionListener(axisListener);
    }

    /** Reconnexion explicite — appelée par HTable.setColumnSelectionModel(...). */
    public void setColumnModel(ListSelectionModel newModel) {
        if (columnModel != null) {
            columnModel.removeListSelectionListener(axisListener);
        }
        columnModel = newModel;
        columnModel.addListSelectionListener(axisListener);
    }

    // ── Lecture ──────────────────────────────────────────────────────────────
    public boolean isCellSelected(int row, int col) {
        for (CellRange r : ranges) {
            if (r.contains(row, col)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasSelection() {
        return !ranges.isEmpty();
    }

    /** Copie des plages sélectionnées, dans l'ordre où elles ont été ajoutées. */
    public List<CellRange> getRanges() {
        return Collections.unmodifiableList(new ArrayList<>(ranges));
    }

    public Point getAnchorCell() {
        return new Point(anchorRow, anchorCol);
    }

    public Point getLeadCell() {
        return new Point(leadRow, leadCol);
    }

    /**
     * Plage ENGLOBANTE {rowStart, colStart, rowEnd, colEnd}, ou null s'il n'y a
     * pas de sélection. Pour des cellules non contiguës, elle contient aussi
     * des cellules non sélectionnées : utiliser getRanges() ou isCellSelected().
     */
    public int[] getSelectedCellRange() {
        if (ranges.isEmpty()) {
            return null;
        }
        int r1 = Integer.MAX_VALUE;
        int c1 = Integer.MAX_VALUE;
        int r2 = -1;
        int c2 = -1;
        for (CellRange r : ranges) {
            r1 = Math.min(r1, r.rowStart);
            c1 = Math.min(c1, r.colStart);
            r2 = Math.max(r2, r.rowEnd);
            c2 = Math.max(c2, r.colEnd);
        }
        return new int[]{r1, c1, r2, c2};
    }

    /** Lignes touchées par la sélection, triées, sans doublon. */
    public int[] getSelectedRows() {
        TreeSet<Integer> rows = new TreeSet<>();
        for (CellRange r : ranges) {
            for (int i = r.rowStart; i <= r.rowEnd; i++) {
                rows.add(i);
            }
        }
        return rows.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Colonnes touchées par la sélection, triées, sans doublon. */
    public int[] getSelectedColumns() {
        TreeSet<Integer> cols = new TreeSet<>();
        for (CellRange r : ranges) {
            for (int i = r.colStart; i <= r.colEnd; i++) {
                cols.add(i);
            }
        }
        return cols.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Parcourt chaque cellule sélectionnée UNE seule fois, même si des plages se chevauchent. */
    public void forEachSelectedCell(BiConsumer<Integer, Integer> action) {
        List<CellRange> copy = new ArrayList<>(ranges);
        Set<Long> done = copy.size() > 1 ? new HashSet<>() : null;
        for (CellRange r : copy) {
            for (int row = r.rowStart; row <= r.rowEnd; row++) {
                for (int col = r.colStart; col <= r.colEnd; col++) {
                    if (done == null || done.add(((long) row << 32) | col)) {
                        action.accept(row, col);
                    }
                }
            }
        }
    }

    // ── Mutations (règles de sélection façon tableur) ────────────────────────
    /** Clic : remplace toute la sélection par une seule cellule. */
    public void select(int row, int col) {
        ranges.clear();
        ranges.add(new CellRange(row, col, row, col));
        anchorRow = leadRow = row;
        anchorCol = leadCol = col;
        commit();
    }

    /** Maj+clic ou glisser : remplace la dernière plage par ancre → cellule. */
    public void extendTo(int row, int col) {
        if (ranges.isEmpty()) {
            select(row, col);
            return;
        }
        if (anchorRow < 0) {
            return;
        }
        ranges.set(ranges.size() - 1, new CellRange(anchorRow, anchorCol, row, col));
        leadRow = row;
        leadCol = col;
        commit();
    }

    /**
     * Ctrl+clic : ajoute la cellule comme nouvelle plage. Si elle forme déjà une
     * plage à elle seule, la retire ; si elle est dans une plage plus grande,
     * ne fait rien (pas de « trou » dans un rectangle).
     */
    public void addCell(int row, int col) {
        for (int i = ranges.size() - 1; i >= 0; i--) {
            CellRange r = ranges.get(i);
            if (r.isSingleCell() && r.rowStart == row && r.colStart == col) {
                ranges.remove(i);
                anchorRow = anchorCol = leadRow = leadCol = -1;
                commit();
                return;
            }
        }
        if (isCellSelected(row, col)) {
            return;
        }
        ranges.add(new CellRange(row, col, row, col));
        anchorRow = leadRow = row;
        anchorCol = leadCol = col;
        commit();
    }

    /** Ctrl+Maj+clic : ajoute une plage ancre → cellule, sans toucher aux autres. */
    public void addRangeTo(int row, int col) {
        if (anchorRow < 0) {
            addCell(row, col);
            return;
        }
        ranges.add(new CellRange(anchorRow, anchorCol, row, col));
        leadRow = row;
        leadCol = col;
        commit();
    }

    /** Remplace toute la sélection par une seule plage. */
    public void setRange(CellRange range) {
        ranges.clear();
        ranges.add(range);
        anchorRow = range.rowStart;
        anchorCol = range.colStart;
        leadRow = range.rowEnd;
        leadCol = range.colEnd;
        commit();
    }

    /** Sélection totale. */
    public void selectAll(int rowCount, int colCount) {
        if (rowCount <= 0 || colCount <= 0) {
            return;
        }
        setRange(new CellRange(0, 0, rowCount - 1, colCount - 1));
    }

    public void clearSelection() {
        ranges.clear();
        anchorRow = anchorCol = leadRow = leadCol = -1;
        commit();
    }

    // ── Écouteurs ────────────────────────────────────────────────────────────
    public void addCellSelectionListener(CellSelectionListener l) {
        listeners.add(l);
    }

    public void removeCellSelectionListener(CellSelectionListener l) {
        listeners.remove(l);
    }

    private void fireSelectionChanged(boolean adjusting) {
        CellSelectionEvent event = new CellSelectionEvent(this, adjusting);
        for (CellSelectionListener l : new ArrayList<>(listeners)) {
            l.cellSelectionChanged(event);
        }
    }

    // ── Synchronisation avec les modèles natifs ──────────────────────────────
    private void commit() {
        syncAxes();
        fireSelectionChanged(false);
    }

    /** Projette la liste de plages dans les deux ListSelectionModel natifs. */
    private void syncAxes() {
        syncing = true;
        try {
            rowModel.setValueIsAdjusting(true);
            rowModel.clearSelection();
            for (CellRange r : ranges) {
                rowModel.addSelectionInterval(r.rowStart, r.rowEnd);
            }
            rowModel.setValueIsAdjusting(false);

            columnModel.setValueIsAdjusting(true);
            columnModel.clearSelection();
            for (CellRange r : ranges) {
                columnModel.addSelectionInterval(r.colStart, r.colEnd);
            }
            columnModel.setValueIsAdjusting(false);
        } finally {
            syncing = false;
        }
    }

    /** Modification externe des modèles natifs : reconstruit les plages (séries × séries). */
    private void rebuildFromAxes() {
        ranges.clear();
        List<int[]> rowRuns = runs(rowModel);
        List<int[]> colRuns = runs(columnModel);
        for (int[] rr : rowRuns) {
            for (int[] cr : colRuns) {
                ranges.add(new CellRange(rr[0], cr[0], rr[1], cr[1]));
            }
        }
        anchorRow = rowModel.getAnchorSelectionIndex();
        anchorCol = columnModel.getAnchorSelectionIndex();
        leadRow = rowModel.getLeadSelectionIndex();
        leadCol = columnModel.getLeadSelectionIndex();
    }

    private static List<int[]> runs(ListSelectionModel model) {
        List<int[]> out = new ArrayList<>();
        if (model.isSelectionEmpty()) {
            return out;
        }
        int start = -1;
        for (int i = model.getMinSelectionIndex(); i <= model.getMaxSelectionIndex(); i++) {
            if (model.isSelectedIndex(i)) {
                if (start < 0) {
                    start = i;
                }
            } else if (start >= 0) {
                out.add(new int[]{start, i - 1});
                start = -1;
            }
        }
        if (start >= 0) {
            out.add(new int[]{start, model.getMaxSelectionIndex()});
        }
        return out;
    }
}