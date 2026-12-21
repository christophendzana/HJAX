package hsupertable.geometry;

import hsupertable.HTable;
import hsupertable.model.MergeRegion;
import hsupertable.model.SubCellPath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Garantit que les fusions restent cohérentes avec l'ordre VISUEL des lignes
 * (tri) et des colonnes (drag & drop d'en-tête). Une fusion exige des cellules
 * adjacentes : si un tri ou un déplacement rompt cette adjacence, la fusion est
 * défaite, et la subdivision de sa cellule principale avec elle.
 *
 * Ne connaît que HTable et sa structure : jamais le TableModel directement.
 * Toute restauration de valeurs passe par HTable.unmergeRegion(), l'unique
 * pont entre le modèle de structure et le modèle de données.
 */
public class TableStructureIntegrity {

    private TableStructureIntegrity() {
    }

    /**
     * Défait TOUTES les fusions du tableau, sans exception, après un tri.
     */
    public static void invalidateAllMergesOnSort(HTable t) {
        // getMergeRegions() est un instantané : on peut défusionner pendant le parcours
        for (MergeRegion region : t.getStructureModel().getMergeRegions()) {
            breakMerge(t, region);
        }
    }

    /**
     * Défait les fusions dont les colonnes ne sont plus adjacentes à l'écran
     * (appelé après un drag & drop).
     */
    public static void enforceColumnAdjacency(HTable t) {
        for (MergeRegion region : t.getStructureModel().getMergeRegions()) {
            if (region.colSpan <= 1) {
                continue; // fusion purement verticale : sa colonne bouge comme un bloc
            }
            int[] viewCols = new int[region.colSpan];
            for (int i = 0; i < region.colSpan; i++) {
                viewCols[i] = t.convertColumnIndexToView(region.originCol + i);
            }
            if (!isContiguous(viewCols)) {
                breakMerge(t, region);
            }
        }
    }

    /**
     * Retourne les index [début, fin] (à l'écran) de toutes les colonnes liées
     * à {@code viewCol} par des fusions horizontales.
     *
     * Si la colonne n'est pas fusionnée horizontalement, retourne simplement [viewCol, viewCol].
     * Ce bloc doit être déplacé d'un seul coup lors d'un glisser-déposer pour ne pas casser les fusions.
     */
    public static int[] getColumnBlockRange(HTable t, int viewCol) {
        List<int[]> viewSpans = new ArrayList<>();
        for (MergeRegion region : t.getStructureModel().getMergeRegions()) {
            if (region.colSpan <= 1) {
                continue; // fusion purement verticale : elle ne lie aucune autre colonne
            }
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            for (int i = 0; i < region.colSpan; i++) {
                int viewIndex = t.convertColumnIndexToView(region.originCol + i);
                if (viewIndex >= 0) {
                    min = Math.min(min, viewIndex);
                    max = Math.max(max, viewIndex);
                }
            }
            if (min <= max) {
                viewSpans.add(new int[]{min, max});
            }
        }
        return growRange(viewSpans, viewCol);
    }

    /**
     * Étend l'intervalle de départ [viewCol, viewCol] pour englober toutes les
     * fusions qui le chevauchent, de proche en proche.
     *
     * Méthode isolée pour faciliter les tests sans avoir besoin d'une instance de tableau.
     */
    static int[] growRange(List<int[]> viewSpans, int viewCol) {
        int start = viewCol;
        int end = viewCol;
        boolean grown = true;
        while (grown) {
            grown = false;
            for (int[] span : viewSpans) {
                boolean overlaps = span[1] >= start && span[0] <= end;
                if (overlaps && (span[0] < start || span[1] > end)) {
                    start = Math.min(start, span[0]);
                    end = Math.max(end, span[1]);
                    grown = true;
                }
            }
        }
        return new int[]{start, end};
    }

    /**
     * Vrai si la sélection (indices VUE) forme un rectangle contigu dans les
     * données (indices MODÈLE).
     */
    public static boolean isMergeableViewRange(HTable t,
            int viewRowStart, int viewRowEnd, int viewColStart, int viewColEnd) {
        int[] modelRows = new int[viewRowEnd - viewRowStart + 1];
        for (int i = 0; i < modelRows.length; i++) {
            modelRows[i] = t.toModelRow(viewRowStart + i);
        }
        int[] modelCols = new int[viewColEnd - viewColStart + 1];
        for (int i = 0; i < modelCols.length; i++) {
            modelCols[i] = t.toModelColumn(viewColStart + i);
        }
        return isContiguous(modelRows) && isContiguous(modelCols);
    }

    /**
     * Plage [début, fin] (inclusive) du bloc de lignes solidaires qui contient
     * row : les lignes reliées entre elles par des fusions de plus d'une ligne,
     * par transitivité. Une ligne sans fusion verticale forme un bloc de taille
     * 1. Indices MODÈLE, qui sont aussi les indices vue tant qu'aucun tri n'est
     * actif (le déplacement de lignes n'est autorisé que dans ce cas).
     */
    public static int[] getRowBlockRange(HTable t, int row) {
        List<int[]> spans = new ArrayList<>();
        for (MergeRegion region : t.getStructureModel().getMergeRegions()) {
            if (region.rowSpan > 1) {
                spans.add(new int[]{region.originRow, region.lastRow()});
            }
        }
        return growRange(spans, row);
    }

    /**
     * Défusionne, puis supprime la subdivision de la cellule principale si elle
     * en avait une.
     */
    private static void breakMerge(HTable t, MergeRegion region) {
        t.unmergeRegion(region);
        if (!t.getStructureModel().getCellNode(region.originRow, region.originCol).isLeaf()) {
            t.removeSubdivision(region.originRow, region.originCol, SubCellPath.ROOT);
        }
    }

    /**
     * Vrai si les positions triées forment une suite consécutive sans trou.
     */
    private static boolean isContiguous(int[] positions) {
        int[] sorted = positions.clone();
        Arrays.sort(sorted);
        for (int i = 1; i < sorted.length; i++) {
            if (sorted[i] != sorted[i - 1] + 1) {
                return false;
            }
        }
        return true;
    }
}
