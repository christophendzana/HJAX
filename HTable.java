package hsupertable;

import hsupertable.completion.AutoComplete;
import hsupertable.filter.TableFilterModel;
import hsupertable.formula.FormulaEngine;
import hsupertable.formula.FormulaRecalculator;
import hsupertable.formula.TableModelContext;
import hsupertable.geometry.TableGeometry;
import hsupertable.geometry.TableGeometry.InternalCellHit;
import hsupertable.geometry.TableStructureIntegrity;
import hsupertable.menu.*;
import hsupertable.model.data.HDefaultTableModel;
import hsupertable.model.selection.CellRange;
import hsupertable.model.selection.CellSelectionModel;
import hsupertable.model.structure.*;
import hsupertable.sorting.ColumnComparators;
import hsupertable.style.CellStyle;
import hsupertable.style.HTableStyle;
import hsupertable.style.HTableStyle.HeaderStyle;
import hsupertable.view.FilterPopup;
import hsupertable.view.HBasicTableUI;
import hsupertable.view.HCheckBoxEditor;
import hsupertable.view.HCursors;

import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * HTable — Tableau Swing avancé inspiré des outils tableau de Microsoft Word.

 * Point d'entrée unique de toutes les fonctionnalités. L'utilisateur n'a besoin
 * que de cette classe pour tout faire.
 *
 * @author FIDELE
 * @version 1.0
 */
public class HTable extends JTable {

    // SOMMAIRE (chercher le numéro suivi du titre)
    //   1. CONSTANTES ET TYPES INTERNES
    //   2. ÉTAT TRANSVERSAL
    //   3. CONSTRUCTEURS ET INITIALISATION
    //   4. MODÈLE, STRUCTURE ET SYNCHRONISATION
    //   5. SÉLECTION ET FOCUS
    //   6. STYLES DE CELLULES
    //   7. STYLE DU TABLEAU ET DES EN-TÊTES
    //   8. LIGNES ET COLONNES
    //   9. RÉORDONNANCEMENT
    //  10. FUSION ET FRACTIONNEMENT
    //  11. SUBDIVISION ET CELLULES INTERNES
    //  12. ÉDITION ET COMPLÉTION AUTOMATIQUE
    //  13. TRI ET FILTRES
    //  14. FORMULES
    //  15. RENDU, INTERACTION ET MISE EN PAGE
    //  16. MENUS, ACTIONS ET DIALOGUES
    //  17. UTILITAIRES


    // ═══════════════════════════════════════════════════════════════════════════
    // 1. CONSTANTES ET TYPES INTERNES
    //    Contrat public (valeurs acceptées par l'API) et types propres à HTable.
    // ═══════════════════════════════════════════════════════════════════════════

    // -- Direction du texte --
    public static final int TEXT_HORIZONTAL = 0;

    public static final int TEXT_VERTICAL_UP = 1;

    public static final int TEXT_VERTICAL_DOWN = 2;

    // -- Styles de bordure --
    public static final int BORDER_SOLID = 0;

    public static final int BORDER_DASHED = 1;

    public static final int BORDER_DOTTED = 2;

    public static final int BORDER_DOUBLE = 3;

    // -- Côtés de bordure (utilisables en combinaison avec l'opérateur | ) --
    // Source unique : CellStyle (c'est lui qui interprète ces bits).
    public static final int SIDE_TOP = CellStyle.SIDE_TOP;

    public static final int SIDE_BOTTOM = CellStyle.SIDE_BOTTOM;

    public static final int SIDE_LEFT = CellStyle.SIDE_LEFT;

    public static final int SIDE_RIGHT = CellStyle.SIDE_RIGHT;

    public static final int SIDE_ALL = SIDE_TOP | SIDE_BOTTOM | SIDE_LEFT | SIDE_RIGHT;

    public static final int SIDE_OUTER = 0b1111;   // alias sémantique de ALL

    public static final int SIDE_INNER = 0b10000;  // bit réservé, traité dans les méthodes

    // -- Modes d'ajustement automatique --
    public static final int AUTOFIT_CONTENT = 0;  // ajuste au contenu des cellules

    public static final int AUTOFIT_WINDOW = 1;  // ajuste à la largeur du parent

    // -- Modes d'interaction --
    public static final int MODE_NORMAL = 0;

    public static final int MODE_DRAW = 1;

    public static final int MODE_ERASE = 2;

    /**
     * Largeur de la zone cliquable de l'icône de tri, Constante utilisée par le
     * rendu (HBasicTableUI dessine l'icône dans cette zone) et la détection de
     * clic (HeaderHandler teste si le clic tombe dedans)
     */
    public static final int SORT_ICON_ZONE_WIDTH = 20;

    public static final int FILTER_ICON_ZONE_WIDTH = 18;

    /** Référence d'un tri par couleur : colonne MODÈLE et couleur de fond de la cellule cliquée. */
    private record ColorSortReference(int modelColumn, Color color) {
    }

    /**
     * Représente une zone rectangulaire sélectionnée. Toujours normalisée :
     * rowStart <= rowEnd, colStart <= colEnd.
     */


    /** Provenance des suggestions : même colonne, même ligne, ou les deux. */
    public enum SuggestionScope { COLUMN, ROW, BOTH }


    // ═══════════════════════════════════════════════════════════════════════════
    // 2. ÉTAT TRANSVERSAL
    //    Les deux modèles manipulés par presque tous les blocs, et le drapeau de réentrance.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Structure de la table : fusions, subdivisions et styles par cellule, en
     * coordonnées MODÈLE. Les VALEURS des cellules restent dans le TableModel
     * (n'importe quelle implémentation) : HTable est le seul à connaître les
     * deux et à les garder cohérents.
     */
    private CellStructureModel structureModel;

    private CellSelectionModel cellSelectionModel;

    /**
     * Vrai pendant que HTable modifie elle-même le TableModel : les événements
     * produits alors ne doivent pas être interprétés comme des changements
     * externes.
     */
    private boolean adjustingStructure = false;


    // ═══════════════════════════════════════════════════════════════════════════
    // 3. CONSTRUCTEURS ET INITIALISATION
    // ═══════════════════════════════════════════════════════════════════════════

    // CONSTRUCTEURS
    public HTable() {
        this(new HDefaultTableModel());
    }

    /**
     * Table au-dessus d'un TableModel quelconque, utilisé tel quel : HTable ne
     * lui demande rien de plus que l'interface standard (les fusions et
     * subdivisions vivent dans le modèle de structure, pas dans les données).
     */
    public HTable(TableModel model) {
        this(model, new DefaultCellStructureModel());
    }

    /**
     * Point d'injection du modèle de structure : permet de fournir une autre
     * implémentation (persistante, observée, de test...).
     */
    public HTable(TableModel model, CellStructureModel structureModel) {
        super(model);
        this.structureModel = Objects.requireNonNull(structureModel, "structureModel");
        this.structureModel.addCellStructureListener(structureListener);
        this.cellSelectionModel = new CellSelectionModel(getSelectionModel(), getColumnModel().getSelectionModel());
        this.menuController = new MenuHandler(this);
        setLayout(null);
        internalEditor.setVisible(false);
        add(internalEditor);
        setDefaultEditor(Boolean.class, new HCheckBoxEditor());
        // Éditeur d'en-tête — invisible par défaut
        headerEditor.setVisible(false);
        headerEditor.setBorder(BorderFactory.createLineBorder(new Color(13, 110, 253), 2));
        headerEditor.setFont(new Font("Segoe UI", Font.BOLD, 13));

        setCursor(getRoleCursor(HCursors.Role.POINTER));

// Validation à Enter
        headerEditor.addActionListener(e -> stopHeaderEdit());

// Validation à la perte de focus
        headerEditor.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                stopHeaderEdit();
            }
        });

// L'éditeur est ajouté sur le JTableHeader, pas sur le tableau lui-même
// On le fera dans installUI via le header — on l'ajoute après setUI()
        internalEditor.addActionListener(e -> stopInternalEdit());
        internalEditor.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                stopInternalEdit();
            }
        });
        setUI(new HBasicTableUI());
        initDefaults();
    }

    public HTable(Object[][] data, Object[] columnNames) {
        this(new HDefaultTableModel(data, columnNames));
    }

    public HTable(Vector<Vector<Object>> data, Vector<String> columnNames) {
        this(new HDefaultTableModel(data, columnNames));
    }

    public HTable(int rowCount, int columnCount) {
        this(new HDefaultTableModel(rowCount, columnCount));
    }

    /**
     * Configuration initiale commune à tous les constructeurs.
     */
    private void initDefaults() {
        setRowHeight(36);
        setShowHorizontalLines(false);
        setShowVerticalLines(false);
        setGridColor(new Color(222, 226, 230));
        setSelectionBackground(new Color(13, 110, 253, 30));
        setSelectionForeground(Color.BLACK);
        setFillsViewportHeight(false);
        setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        setSelectionModel(new DefaultListSelectionModel());
        setColumnSelectionModel(new DefaultListSelectionModel());

        //Déclencheur du Drag and Drop
        getColumnModel().addColumnModelListener(new TableColumnModelListener() {
            @Override
            public void columnMoved(TableColumnModelEvent e) {
                if (e.getFromIndex() != e.getToIndex() && !columnReorderInProgress) {
                    runColumnReorder(() -> { });
                }
            }

            @Override
            public void columnAdded(TableColumnModelEvent e) {
                cellSelectionModel.clearSelection();
            }

            @Override
            public void columnRemoved(TableColumnModelEvent e) {
                cellSelectionModel.clearSelection();
            }

            @Override
            public void columnMarginChanged(ChangeEvent e) {
            }

            @Override
            public void columnSelectionChanged(ListSelectionEvent e) {
            }
        });

    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 4. MODÈLE, STRUCTURE ET SYNCHRONISATION
    //    Garde TableModel et CellStructureModel cohérents ; types des colonnes.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Si vrai (défaut), un changement de structure signalé par le TableModel
     * (fireTableStructureChanged, nouveau modèle...) efface la structure : des
     * fusions et styles posés sur d'anciennes colonnes n'ont plus de sens.
     */
    private boolean autoCreateStructureFromModel = true;

    private final CellStructureListener structureListener = this::structureChanged;

    /**
     * Types de colonne déclarés explicitement (indice MODÈLE), prioritaires sur
     * l'inférence. Voir setColumnClass().
     */
    private final Map<Integer, Class<?>> declaredColumnClasses = new HashMap<>();

    /**
     * Déclare explicitement le type d'une colonne, prioritaire sur l'inférence
     * automatique. Nécessaire pour qu'un renderer/editor personnalisé
     * enregistré via setDefaultRenderer/setDefaultEditor reste résolu même si
     * la colonne est vide (aucune valeur non nulle à inférer).
     *
     * @param columnIndex indice de colonne MODÈLE
     * @param columnClass le type, ou null pour revenir à l'inférence
     */
    public void setColumnClass(int columnIndex, Class<?> columnClass) {
        if (columnClass == null) {
            declaredColumnClasses.remove(columnIndex);
        } else {
            declaredColumnClasses.put(columnIndex, columnClass);
        }
    }

    /**
     * Fusions, subdivisions et styles, en coordonnées MODÈLE. Lecture libre ;
     * pour défusionner, préférer unmergeRegion()/unmergeCell() qui restituent
     * aussi les valeurs au TableModel.
     */
    public CellStructureModel getStructureModel() {
        return structureModel;
    }

    /**
     * Remplace le modèle de structure (propriété liée « structureModel »). Les
     * sous-cellules focusées/éditées sont abandonnées.
     */
    public void setStructureModel(CellStructureModel newModel) {
        Objects.requireNonNull(newModel, "structureModel");
        CellStructureModel old = structureModel;
        if (old == newModel) {
            return;
        }
        if (old != null) {
            old.removeCellStructureListener(structureListener);
        }
        structureModel = newModel;
        structureModel.addCellStructureListener(structureListener);
        mayHaveFormulas = true; // le nouveau modèle peut déjà porter des formules
        clearInternalCellStates();
        firePropertyChange("structureModel", old, newModel);
        refreshUI();
    }

    /**
     * Vrai (défaut) : un changement de STRUCTURE du TableModel (nouvelles
     * colonnes, setDataVector...) ou un « toutes les données ont changé »
     * efface fusions, subdivisions et styles. Mettre à faux si l'on gère
     * soi-même le modèle de structure.
     */
    public boolean isAutoCreateStructureFromModel() {
        return autoCreateStructureFromModel;
    }

    public void setAutoCreateStructureFromModel(boolean autoCreate) {
        boolean old = this.autoCreateStructureFromModel;
        this.autoCreateStructureFromModel = autoCreate;
        firePropertyChange("autoCreateStructureFromModel", old, autoCreate);
    }

    @Override
    public void setModel(TableModel dataModel) {
        TableModel previous = getModel();
        if (structureModel != null && dataModel != previous) {
            // Le sorter et les filtres visaient l'ancien modèle
            setRowSorter(null);
            filterModel.clear();
        }
        super.setModel(dataModel);
        if (structureModel == null) {
            return; // appel depuis le constructeur de JTable
        }
        if (dataModel != previous) {
            // Fusions, subdivisions et styles décrivaient l'ancien modèle
            declaredColumnClasses.clear();
            headerStyles.clear();
            structureModel.clear();
        }
        if (getAutoCreateRowSorter()) {
            setRowSorter(newNonClickableSorter(dataModel));
        }
    }

    /**
     * Point d'entrée des changements du modèle de données : la structure est
     * d'abord alignée sur le modèle (les formules suivent leurs lignes), PUIS
     * les formules sont recalculées si le recalcul automatique est actif.
     */
    @Override
    public void tableChanged(TableModelEvent e) {
        syncStructureWithModel(e);
        recalculateAfterChange();
    }

    /**
     * Type de la colonne VUE : déclaré (setColumnClass), sinon celui du modèle,
     * sinon inféré de la première valeur non nulle — pour que renderers,
     * éditeurs et tri numérique fonctionnent même sur un modèle qui ne
     * renseigne pas getColumnClass (DefaultTableModel renvoie toujours Object).
     */
    @Override
    public Class<?> getColumnClass(int column) {
        if (structureModel == null) {
            return super.getColumnClass(column); // construction de JTable
        }
        return modelColumnClass(convertColumnIndexToModel(column));
    }

    /**
     * Recalcul automatique après un changement de données. Ignoré quand le
     * changement vient du tableau lui-même (résultats de formules, ajustement
     * de structure en cours), pour ne pas se relancer en boucle.
     *
     * <p>
     * Écrire une valeur dans une cellule de formule n'enlève pas la formule : le
     * résultat est simplement recalculé (la cellule est calculée, on change
     * sa formule par la boîte de dialogue).
     */
    private void recalculateAfterChange() {
        if (autoRecalculate && mayHaveFormulas && !recalculating
                && !adjustingStructure && structureModel != null) {
            recalculateAllFormulas();
        }
    }

    /**
     * Garde la structure alignée sur le TableModel, quelle que soit l'origine
     * de la modification : lignes insérées/supprimées → la structure se décale
     * ; structure du modèle changée → elle est réinitialisée (voir
     * setAutoCreateStructureFromModel). Les modifications que HTable fait
     * elle-même (adjustingStructure) sont déjà répercutées.
     */
    private void syncStructureWithModel(TableModelEvent e) {
        // AVANT super : c'est là que le sorter interroge le filtre sur les nouveaux indices
        if (filterModel != null && e != null && e.getFirstRow() != TableModelEvent.HEADER_ROW) {
            if (e.getType() == TableModelEvent.INSERT) {
                filterModel.rowsInserted(e.getFirstRow(), e.getLastRow());
            } else if (e.getType() == TableModelEvent.DELETE) {
                filterModel.rowsDeleted(e.getFirstRow(), e.getLastRow());
            }
        }
        super.tableChanged(e);

        /**
         *
         * effacer la sélection quand la structure change
         */
        if (cellSelectionModel != null
                && (e == null
                || e.getType() != TableModelEvent.UPDATE
                || e.getFirstRow() == TableModelEvent.HEADER_ROW
                || e.getLastRow() == Integer.MAX_VALUE)) {
            cellSelectionModel.clearSelection();
        }

        if (structureModel == null || adjustingStructure) {
            return;
        }

        if (e == null || e.getFirstRow() == TableModelEvent.HEADER_ROW) {
            if (autoCreateStructureFromModel) {
                structureModel.clear();
                filterModel.clear();
            }
            return;
        }

        switch (e.getType()) {
            case TableModelEvent.INSERT ->
                    structureModel.rowsInserted(e.getFirstRow(), e.getLastRow());
            case TableModelEvent.DELETE -> {
                adjustingStructure = true;
                try {
                    List<MergeRegion> dissolved = structureModel.rowsRemoved(e.getFirstRow(), e.getLastRow());
                    restoreSurvivingValues(dissolved, true, e.getFirstRow(), e.getLastRow());
                } finally {
                    adjustingStructure = false;
                }
            }
            default -> {
                // fireTableDataChanged() : « tout a changé, y compris le nombre de lignes »
                if (e.getFirstRow() == 0 && e.getLastRow() == Integer.MAX_VALUE
                        && autoCreateStructureFromModel) {
                    structureModel.clear();
                }
                // Toutes les données ont changé : l'instantané est périmé
                if (e.getLastRow() == Integer.MAX_VALUE && filterModel.isActive()) {
                    applyFilters();
                }
            }
        }
    }

    /**
     * Réaction aux changements de la structure (quelle qu'en soit l'origine :
     * HTable, code externe, modèle de structure de test...).
     */
    private void structureChanged(CellStructureEvent e) {
        switch (e.getType()) {
            case MERGED -> {
                clearInternalCellStates();
                moveFocusToMergeOrigin(e);
            }
            case RESET, SHIFTED, UNMERGED ->
                    clearInternalCellStates();
            default ->
                    pruneStaleInternalCells();
        }
        refreshUI();
    }

    /**
     * Invariant : le focus ne repose jamais sur une cellule absorbée. Si la
     * cellule focusée vient d'être englobée par une fusion, le focus passe à la
     * cellule principale de la fusion (celle qui est peinte et éditée). Réagir
     * ici, plutôt que chez chaque appelant, couvre le menu, l'API publique et
     * les fusions faites directement sur le modèle de structure.
     */
    private void moveFocusToMergeOrigin(CellStructureEvent e) {
        if (focusedRow < 0 || focusedColumn < 0) {
            return;
        }
        int modelRow = toModelRow(focusedRow);
        int modelCol = toModelColumn(focusedColumn);
        boolean insideMerge = modelRow >= e.getFirstRow() && modelRow <= e.getLastRow()
                && modelCol >= e.getFirstCol() && modelCol <= e.getLastCol();
        if (!insideMerge) {
            return;
        }
        int originRow = convertRowIndexToView(e.getFirstRow());
        int originCol = convertColumnIndexToView(e.getFirstCol());
        if (originRow >= 0 && originCol >= 0) {
            focusedRow = originRow;
            focusedColumn = originCol;
        }
    }

    private Class<?> modelColumnClass(int modelColumn) {
        Class<?> declared = declaredColumnClasses.get(modelColumn);
        if (declared != null) {
            return declared;
        }
        Class<?> fromModel = getModel().getColumnClass(modelColumn);
        if (fromModel != null && fromModel != Object.class) {
            return fromModel;
        }
        TableModel m = getModel();
        for (int row = 0; row < m.getRowCount(); row++) {
            Object value = m.getValueAt(row, modelColumn);
            if (value != null) {
                return value.getClass();
            }
        }
        return Object.class;
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 5. SÉLECTION ET FOCUS
    //    Zone sélectionnée, cellule focalisée. Indices VUE.
    // ═══════════════════════════════════════════════════════════════════════════

    private int focusedRow = -1;

    private int focusedColumn = -1;

    public void setColumnSelectionModel(ListSelectionModel model) {
        getColumnModel().setSelectionModel(model);
        if (cellSelectionModel != null) {
            cellSelectionModel.setColumnModel(model);
        }
    }

    @Override
    public void setSelectionModel(ListSelectionModel newModel) {
        super.setSelectionModel(newModel);
        if (cellSelectionModel != null) {
            cellSelectionModel.setRowModel(newModel);
        }
    }

    /**
     * Colonnes VUE touchées par la sélection, triées et sans doublon.
     * <p>
     * Ce sont les colonnes qui contiennent au moins une cellule sélectionnée, pas
     * les cellules elles-mêmes. Voir l'avertissement de
     * {@link #getSelectedRowsArray()} avant de croiser lignes et colonnes.
     */
    public CellSelectionModel getCellSelectionModel() {
        return cellSelectionModel;
    }

    @Override
    public void changeSelection(int rowIndex, int columnIndex, boolean toggle, boolean extend) {
        if (cellSelectionModel == null) {
            super.changeSelection(rowIndex, columnIndex, toggle, extend);
            return;
        }
        if (rowIndex < 0 || rowIndex >= getRowCount()
                || columnIndex < 0 || columnIndex >= getColumnCount()) {
            return;
        }
        if (toggle && extend) {
            cellSelectionModel.addRangeTo(rowIndex, columnIndex);
        } else if (toggle) {
            cellSelectionModel.addCell(rowIndex, columnIndex);
        } else if (extend) {
            cellSelectionModel.extendTo(rowIndex, columnIndex);
        } else {
            cellSelectionModel.select(rowIndex, columnIndex);
        }
        if (getAutoscrolls()) {
            Rectangle cellRect = getCellRect(rowIndex, columnIndex, false);
            if (cellRect != null) {
                scrollRectToVisible(cellRect);
            }
        }

        if (colorSortEnabled && !extend) {
            CellStyle style = getCellStyle(rowIndex, columnIndex);
            colorSortReference = new ColorSortReference(
                    toModelColumn(columnIndex), style == null ? null : style.getBackground());
        }

        repaint();
    }

    /**
     * Modèle de sélection de cellules : source de vérité de la sélection. Il
     * conserve une liste de plages rectangulaires, ce qui permet de représenter
     * exactement des cellules non contiguës. Les modèles de sélection natifs de
     * Swing n'en sont que la projection (lignes et colonnes couvertes).
     * <p>
     * Pour connaître les cellules sélectionnées, utiliser
     * {@code getRanges()}, {@code isCellSelected} ou {@code forEachSelectedCell}.
     */
    @Override
    public boolean isCellSelected(int row, int column) {
        return cellSelectionModel != null
                ? cellSelectionModel.isCellSelected(row, column)
                : super.isCellSelected(row, column);
    }

    /**
     * Définit la sélection courante. Appelé par HTableController. Passer null
     * pour effacer la sélection.
     */
    public void setSelection(CellRange range) {
        if (range == null) {
            cellSelectionModel.clearSelection();
            refreshUI();
            return;
        }
        cellSelectionModel.setRange(range);
        refreshUI();
    }

    /**
     * Retourne la sélection courante, ou null si aucune.
     *
     * @return
     */
    public CellRange getSelection() {
        int[] r = cellSelectionModel.getSelectedCellRange();
        return (r == null) ? null : new CellRange(r[0], r[1], r[2], r[3]);
    }

    /**
     * Vrai si une sélection de zone est active.
     *
     * @return
     */
    public boolean hasSelection() {
        return cellSelectionModel.hasSelection();
    }

    /**
     * Sélectionne une cellule précise et met le focus dessus.
     */
    public void selectCell(int row, int col) {
        changeSelection(row, col, false, false);
        setFocusedCell(row, col);
    }

    /**
     * Sélectionne toute une ligne.
     */
    public void selectRow(int row) {
        if (row < 0 || row >= getRowCount() || getColumnCount() == 0) {
            return;
        }
        getSelectionModel().setSelectionInterval(row, row);
        getColumnModel().getSelectionModel().setSelectionInterval(0, getColumnCount() - 1);
        setFocusedCell(row, 0);
    }

    /**
     * Sélectionne toute une colonne — délègue à selectColumns() pour une
     * colonne unique.
     */
    public void selectColumn(int col) {
        selectColumns(col, col);
    }

    /**
     * Sélectionne une plage de colonnes, de colStart à colEnd (ordre
     * indifférent — CellRange normalise). Base de la sélection façon Word
     * depuis le header : clic = une colonne, clic-glisser = plusieurs.
     */
    public void selectColumns(int colStart, int colEnd) {
        if (getRowCount() == 0
                || colStart < 0 || colEnd < 0
                || colStart >= getColumnCount() || colEnd >= getColumnCount()) {
            return;
        }
        clearSelection(); // efface toute sélection de lignes précédente
        int lastRow = getRowCount() - 1;
        setSelection(new CellRange(0, colStart, lastRow, colEnd));
        setFocusedCell(0, Math.min(colStart, colEnd));
    }

    /**
     * Étend la sélection de colonnes depuis son ancre jusqu'à la colonne col
     * (Maj+clic sur un en-tête). L'ancre est celle de la dernière sélection de
     * colonnes ; s'il n'y en a pas (aucune sélection, ou sélection de cellules
     * qui ne couvre pas toute la hauteur), équivaut à selectColumn(col).
     */
    public void extendColumnSelectionTo(int col) {
        if (getRowCount() == 0 || col < 0 || col >= getColumnCount()) {
            return;
        }
        int lastRow = getRowCount() - 1;
        CellRange sel = getSelection();
        Point anchor = cellSelectionModel.getAnchorCell(); // x = ligne, y = colonne
        boolean isColumnSelection = cellSelectionModel.getRanges().size() == 1
                && sel != null && sel.rowStart == 0 && sel.rowEnd == lastRow
                && anchor.x == 0 && anchor.y >= 0 && anchor.y < getColumnCount();
        if (!isColumnSelection) {
            selectColumn(col);
            return;
        }
        cellSelectionModel.extendTo(lastRow, col);
        setFocusedCell(0, Math.min(anchor.y, col));
    }

    /**
     * Sélectionne tout le tableau.
     */
    public void selectAll() {
        ((HBasicTableUI) getUI()).getSelectionHandler().selectAll();
    }

    /**
     * Plage ENGLOBANTE de la sélection : le plus petit rectangle qui contient
     * toutes les cellules sélectionnées, ou null s'il n'y a pas de sélection.
     * <p>
     * Attention : avec des cellules non contiguës (Ctrl+clic), ce rectangle
     * contient aussi des cellules NON sélectionnées. Pour agir sur les cellules
     * sélectionnées, ne pas parcourir cette plage : utiliser
     * {@link #isCellSelected(int, int)}, {@link #forEachSelectedCell} ou
     * {@code getCellSelectionModel().getRanges()}.
     * <p>
     * Convient pour savoir si plusieurs cellules sont sélectionnées, ou pour une
     * action réservée à une plage unique (par exemple la fusion, après avoir
     * vérifié qu'il n'y a qu'une seule plage).
     */
    public int[] getSelectedRowsArray() {
        int[] rows = cellSelectionModel.getSelectedRows();
        int[] sorted = rows.clone();
        Arrays.sort(sorted);
        return sorted;
    }

    /**
     * Lignes VUE touchées par la sélection, triées et sans doublon.
     * <p>
     * Ce sont les lignes qui contiennent au moins une cellule sélectionnée, pas
     * les cellules elles-mêmes. Ne pas la croiser avec {@link #getSelectedColumns()}
     * pour parcourir des cellules : avec des cellules non contiguës, par exemple
     * (1,1) et (3,3), ce croisement donnerait 4 cellules au lieu de 2. Même
     * remarque pour {@link #getSelectedRows()}, hérité de JTable.
     * <p>
     * Adapté à une action qui porte sur des lignes entières, comme la suppression.
     */
    public int[] getSelectedColumns() {
        return cellSelectionModel.getSelectedColumns();
    }

    public void setFocusedCell(int row, int col) {
        this.focusedRow = row;
        this.focusedColumn = col;
        refreshUI();
    }

    public int getFocusedRow() {
        return focusedRow;
    }

    public int getFocusedColumn() {
        return focusedColumn;
    }

    @Override
    public void clearSelection() {
        if (cellSelectionModel != null) {
            cellSelectionModel.clearSelection();
        } else {
            getSelectionModel().clearSelection();
            getColumnModel().getSelectionModel().clearSelection();
        }
        refreshUI();
    }

    public Set<Integer> getRowsSelected() {
        int[] rows = cellSelectionModel.getSelectedRows();
        Set<Integer> result = new HashSet<>();
        for (int r : rows) {
            result.add(r);
        }
        return result;
    }

    /**
     * Parcourt les cellules réellement sélectionnées (indices VUE) : les lignes
     * sélectionnées × les colonnes sélectionnées, comme le modèle de sélection.
     * Ne fait rien s'il n'y a pas de sélection.
     */
    private void forEachSelectedCell(BiConsumer<Integer, Integer> action) {
        cellSelectionModel.forEachSelectedCell(action);
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 6. STYLES DE CELLULES
    //    Fond, texte, bordures, alignement, direction, marges, application à la sélection.
    // ═══════════════════════════════════════════════════════════════════════════

    // MARGES PAR DÉFAUT DES CELLULES
    /**
     * Marges internes appliquées à toutes les cellules sans marge custom.
     */
    private Insets defaultCellMargins = new Insets(6, 12, 6, 12);

    // Les indices (row, col) de toute cette API sont des indices VUE, comme
    // partout dans JTable : ils sont convertis en indices MODÈLE avant d'écrire
    // dans la structure, pour que le style suive sa cellule lors d'un tri ou
    // d'un déplacement de colonne.
    /**
     * Définit la couleur de fond d'une cellule précise. Priorité maximale —
     * écrase tout le reste (style, bandes, hover, etc.).
     *
     * @param row ligne (0-indexée)
     * @param col colonne (0-indexée)
     * @param color couleur souhaitée, ou null pour retirer la couleur custom
     */
    public void setCellBackground(int row, int col, Color color) {
        withStyle(row, col, s -> s.setBackground(color));
        refreshUI();
    }

    public Color getCellBackground(int row, int col) {
        CellStyle s = getCellStyle(row, col);
        return s == null ? null : s.getBackground();
    }

    /**
     * Applique une couleur de fond à toutes les cellules existantes de la ligne
     * (indice VUE), via leur style : la couleur suit les données lors d'un tri
     * ou d'un déplacement. Une colonne ajoutée ensuite n'aura pas cette couleur.
     *
     * @param color couleur souhaitée, ou null pour retirer la couleur custom
     */
    public void setRowBackground(int row, Color color) {
        for (int c = 0; c < getColumnCount(); c++) {
            withStyle(row, c, s -> s.setBackground(color));
        }
        refreshUI();
    }

    /**
     * Couleur de fond commune à toutes les cellules de la ligne, ou null si
     * aucune n'est définie ou si les cellules n'ont pas toutes la même.
     */
    public Color getRowBackground(int row) {
        return commonRowColor(row, CellStyle::getBackground);
    }

    /**
     * Applique une couleur de fond à toute une colonne.
     */
    public void setColumnBackground(int col, Color color) {
        withColumnStyle(col, s -> s.setBackground(color));
        refreshUI();
    }

    /**
     * Applique une couleur de fond à la sélection courante.
     */
    public void setSelectionCellBackground(Color color) {
        forEachSelectedCell((r, c) -> withStyle(r, c, s -> s.setBackground(color)));
        refreshUI();
    }

    public void setCellForeground(int row, int col, Color color) {
        withStyle(row, col, s -> s.setForeground(color));
        refreshUI();
    }

    /** Même principe que {@link #setRowBackground}, pour la couleur du texte. */
    public void setRowForeground(int row, Color color) {
        for (int c = 0; c < getColumnCount(); c++) {
            withStyle(row, c, s -> s.setForeground(color));
        }
        refreshUI();
    }

    /** Couleur de texte commune à toutes les cellules de la ligne, ou null. */
    public Color getRowForeground(int row) {
        return commonRowColor(row, CellStyle::getForeground);
    }

    public void setColumnForeground(int col, Color color) {
        withColumnStyle(col, s -> s.setForeground(color));
        refreshUI();
    }

    /**
     * Définit une bordure sur un ou plusieurs côtés d'une cellule.Exemple :
     * <pre>
     * // Bordure rouge épaisse en bas et à droite de la cellule (1,2)
     * table.setCellBorderSide(1, 2,
     * HTable.SIDE_BOTTOM | HTable.SIDE_RIGHT,
     * Color.RED, 2f, HTable.BORDER_SOLID);
     * </pre>
     *
     * @param row ligne de la cellule
     * @param col colonne de la cellule
     * @param sides combinaison de SIDE_TOP, SIDE_BOTTOM, SIDE_LEFT, SIDE_RIGHT
     * @param color couleur de la bordure
     * @param thickness épaisseur en pixels
     * @param style BORDER_SOLID, BORDER_DASHED, BORDER_DOTTED ou BORDER_DOUBLE
     */
    public void setCellBorderSide(int row, int col, int sides,
                                  Color color, float thickness, int style) {
        withStyle(row, col, s -> s.setBorderSides(sides, color, thickness, style));
        refreshUI();
    }

    /**
     * Bordure identique sur les quatre côtés d'une cellule.
     *
     * @param row
     * @param col
     * @param color
     * @param thickness
     * @param style
     */
    public void setCellBorderAll(int row, int col,
                                 Color color, float thickness, int style) {
        setCellBorderSide(row, col, SIDE_ALL, color, thickness, style);
    }

    /**
     * Applique la même bordure sur toutes les cellules du tableau.
     *
     * @param color: Couleur de la bordure
     * @param thickness: Épaisseur de la bordure
     * @param style: Style de la cellule
     */
    public void setBorderAll(Color color, float thickness, int style) {
        for (int c = 0; c < getColumnCount(); c++) {
            withColumnStyle(c, s -> s.setBorderSides(SIDE_ALL, color, thickness, style));
        }
        refreshUI();
    }

    /**
     * Applique une bordure uniquement sur les bords extérieurs du tableau (haut
     * de la première ligne, bas de la dernière, gauche de la première colonne,
     * droite de la dernière colonne).
     *
     * @param color
     * @param thickness
     * @param style
     */
    public void setBorderOuter(Color color, float thickness, int style) {
        int lastRow = getRowCount() - 1;
        int lastCol = getColumnCount() - 1;
        if (lastRow < 0 || lastCol < 0) {
            return;
        }
        for (int c = 0; c <= lastCol; c++) {
            withStyle(0, c, s -> s.setBorderSides(SIDE_TOP, color, thickness, style));
            withStyle(lastRow, c, s -> s.setBorderSides(SIDE_BOTTOM, color, thickness, style));
        }
        for (int r = 0; r <= lastRow; r++) {
            withStyle(r, 0, s -> s.setBorderSides(SIDE_LEFT, color, thickness, style));
            withStyle(r, lastCol, s -> s.setBorderSides(SIDE_RIGHT, color, thickness, style));
        }
        refreshUI();
    }

    /**
     * Applique une bordure sur toutes les séparations internes du tableau
     * (entre les lignes et entre les colonnes, mais pas sur les bords
     * externes).
     */
    public void setBorderInner(Color color, float thickness, int style) {
        int rows = getRowCount();
        int cols = getColumnCount();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (c < cols - 1) {
                    withStyle(r, c, s -> s.setBorderSides(SIDE_RIGHT, color, thickness, style));
                }
                if (r < rows - 1) {
                    withStyle(r, c, s -> s.setBorderSides(SIDE_BOTTOM, color, thickness, style));
                }
            }
        }
        refreshUI();
    }

    /**
     * Applique une bordure sur toute la sélection courante.
     */
    public void setSelectionBorder(int sides, Color color, float thickness, int style) {
        forEachSelectedCell((r, c) -> withStyle(r, c, s -> s.setBorderSides(sides, color, thickness, style)));
        refreshUI();
    }

    /**
     * Supprime toutes les bordures custom d'une cellule.
     */
    public void removeCellBorder(int row, int col) {
        withStyle(row, col, CellStyle::clearAllBorders);
        refreshUI();
    }

    /**
     * Supprime un côté spécifique de la bordure d'une cellule.
     */
    public void removeCellBorderSide(int row, int col, int sides) {
        // On supprime en passant thickness=0 et color=null
        withStyle(row, col, s -> s.setBorderSides(sides, null, 0f, BORDER_SOLID));
        refreshUI();
    }

    /**
     * Supprime toutes les bordures custom du tableau entier.
     */
    public void removeAllBorders() {
        for (int c = 0; c < getColumnCount(); c++) {
            withColumnStyle(c, CellStyle::clearAllBorders);
        }
        refreshUI();
    }

    /**
     * Applique une couleur de fond à toute la zone sélectionnée.Ne fait rien si
     * aucune sélection n'est active.
     *
     * @param color
     */
    public void applyBackgroundToSelection(Color color) {
        applyToSelection(s -> s.setBackground(color));
    }

    /**
     * Applique une couleur de texte à la sélection.
     */
    public void applyForegroundToSelection(Color color) {
        applyToSelection(s -> s.setForeground(color));
    }

    /**
     * Applique des bordures à la sélection.
     *
     * @param sides combinaison de SIDE_TOP, SIDE_BOTTOM, SIDE_LEFT, SIDE_RIGHT
     * @param color couleur de la bordure
     * @param thickness épaisseur en pixels
     * @param style BORDER_SOLID, BORDER_DASHED, BORDER_DOTTED ou BORDER_DOUBLE
     */
    public void applyBorderToSelection(int sides, Color color,
                                       float thickness, int style) {
        applyToSelection(s -> s.setBorderSides(sides, color, thickness, style));
    }

    /**
     * Applique un alignement à la sélection.
     */
    public void applyAlignmentToSelection(int hAlign, int vAlign) {
        applyToSelection(s -> s.setAlignment(hAlign, vAlign));
    }

    /**
     * Applique une direction de texte à la sélection.
     */
    public void applyTextDirectionToSelection(int direction) {
        applyToSelection(s -> s.setTextDirection(direction));
    }

    /**
     * Applique des marges internes à la sélection.
     */
    public void applyMarginsToSelection(Insets margins) {
        applyToSelection(s -> s.setMargins(margins));
    }

    /**
     * Remet le formatage par défaut sur toute la sélection.
     */
    public void resetFormattingOnSelection() {
        applyToSelection(CellStyle::reset);
    }

    /**
     * Applique un style prédéfini uniquement sur la sélection.
     */
    public void applyStyleToSelection(HTableStyle style) {
        if (!hasSelection() || style == null) {
            return;
        }
        forEachSelectedCell((r, c) -> {
            Color background = (r % 2 == 0)
                    ? style.getCellBackground()
                    : style.getCellAlternateBackground();
            withStyle(r, c, s -> {
                s.setBackground(background);
                s.setForeground(style.getCellForeground());
            });
        });
        refreshUI();
    }

    /**
     * Définit l'alignement d'une cellule précise.
     *
     * @param row ligne
     * @param col colonne
     * @param hAlign SwingConstants.LEFT / CENTER / RIGHT
     * @param vAlign SwingConstants.TOP / CENTER / BOTTOM
     */
    public void setCellAlignment(int row, int col, int hAlign, int vAlign) {
        withStyle(row, col, s -> s.setAlignment(hAlign, vAlign));
        refreshUI();
    }

    /**
     * Aligne toutes les cellules d'une ligne.
     */
    public void setRowAlignment(int row, int hAlign, int vAlign) {
        for (int c = 0; c < getColumnCount(); c++) {
            withStyle(row, c, s -> s.setAlignment(hAlign, vAlign));
        }
        refreshUI();
    }

    /**
     * Aligne toutes les cellules d'une colonne.
     */
    public void setColumnAlignment(int col, int hAlign, int vAlign) {
        withColumnStyle(col, s -> s.setAlignment(hAlign, vAlign));
        refreshUI();
    }

    /**
     * Aligne toutes les cellules de la sélection courante.
     */
    public void setSelectionAlignment(int hAlign, int vAlign) {
        forEachSelectedCell((r, c) -> withStyle(r, c, s -> s.setAlignment(hAlign, vAlign)));
        refreshUI();
    }

    /**
     * Aligne tout le tableau d'un coup.
     */
    public void setTableAlignment(int hAlign, int vAlign) {
        for (int c = 0; c < getColumnCount(); c++) {
            withColumnStyle(c, s -> s.setAlignment(hAlign, vAlign));
        }
        refreshUI();
    }

    /**
     * Définit la direction du texte dans une cellule.
     *
     * @param row ligne
     * @param col colonne
     * @param direction HTable.TEXT_HORIZONTAL, TEXT_VERTICAL_UP ou
     * TEXT_VERTICAL_DOWN
     */
    public void setCellTextDirection(int row, int col, int direction) {
        withStyle(row, col, s -> s.setTextDirection(direction));
        refreshUI();
    }

    /**
     * Applique la direction à toute une colonne.
     */
    public void setColumnTextDirection(int col, int direction) {
        withColumnStyle(col, s -> s.setTextDirection(direction));
        refreshUI();
    }

    /**
     * Applique la direction à toute une ligne.
     */
    public void setRowTextDirection(int row, int direction) {
        for (int c = 0; c < getColumnCount(); c++) {
            withStyle(row, c, s -> s.setTextDirection(direction));
        }
        refreshUI();
    }

    /**
     * Définit les marges internes d'une cellule précise. Passer null retire les
     * marges custom et revient aux marges globales.
     *
     * @param row ligne
     * @param col colonne
     * @param margins Insets(top, left, bottom, right) en pixels
     */
    public void setCellMargins(int row, int col, Insets margins) {
        withStyle(row, col, s -> s.setMargins(margins));
        refreshUI();
    }

    /**
     * Marges globales appliquées à toutes les cellules sans marge custom.
     */
    public void setDefaultCellMargins(Insets margins) {
        this.defaultCellMargins = margins;
        refreshUI();
    }

    public Insets getDefaultCellMargins() {
        return defaultCellMargins;
    }

    /**
     * Réinitialise le formatage d'une cellule (couleurs, bordures, alignement,
     * marges, direction) sans toucher à son contenu.
     */
    public void resetCellFormatting(int row, int col) {
        withStyle(row, col, CellStyle::reset);
        refreshUI();
    }

    /**
     * Style de la cellule entière (indices VUE), ou null si hors bornes.
     * Instance vivante du modèle de structure : la modifier modifie le style
     * stocké (préférer les setters de HTable, qui rafraîchissent l'affichage).
     */
    public CellStyle getCellStyle(int viewRow, int viewCol) {
        int modelRow = toModelRow(viewRow);
        int modelCol = toModelColumn(viewCol);
        if (modelRow < 0 || modelCol < 0) {
            return null;
        }
        return structureModel.getCellStyle(modelRow, modelCol, SubCellPath.ROOT);
    }

    private Color commonRowColor(int row, Function<CellStyle, Color> getter) {
        Color common = null;
        for (int c = 0; c < getColumnCount(); c++) {
            CellStyle style = getCellStyle(row, c);
            Color color = (style == null) ? null : getter.apply(style);
            if (c == 0) {
                common = color;
            } else if (!Objects.equals(common, color)) {
                return null;
            }
        }
        return common;
    }

    /**
     * Applique une modification de style à la cible courante : la sous-cellule
     * focusée s'il y en a une, sinon toutes les cellules de la zone
     * sélectionnée. Factorise ce que faisaient séparément chaque méthode
     * apply...ToSelection (même routage, seule la modification change).
     */
    private void applyToSelection(Consumer<CellStyle> change) {
        if (hasInternalFocus()) {
            CellStyle s = styleOf(focusedInternalCell);
            if (s != null) {
                change.accept(s);
            }
            repaint();
            return;
        }
        if (!hasSelection()) {
            return;
        }
        forEachSelectedCell((r, c) -> withStyle(r, c, change));
        refreshUI();
    }

    /**
     * Applique une modification au style de la cellule (indices VUE) ; sans
     * effet si hors bornes.
     */
    private void withStyle(int viewRow, int viewCol, Consumer<CellStyle> change) {
        CellStyle style = getCellStyle(viewRow, viewCol);
        if (style != null) {
            change.accept(style);
        }
    }

    /** Applique un style à toute une colonne VUE, lignes masquées par un filtre comprises. */
    private void withColumnStyle(int viewCol, Consumer<CellStyle> change) {
        int modelCol = toModelColumn(viewCol);
        if (modelCol < 0) {
            return;
        }
        for (int r = 0; r < getModel().getRowCount(); r++) {
            CellStyle style = structureModel.getCellStyle(r, modelCol, SubCellPath.ROOT);
            if (style != null) {
                change.accept(style);
            }
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 7. STYLE DU TABLEAU ET DES EN-TÊTES
    //    Thème, options (bandes, totaux...), quadrillage, styles d'en-têtes.
    // ═══════════════════════════════════════════════════════════════════════════

    private boolean gridVisible = true;

    /** Styles d'en-tête, indexés par colonne MODÈLE : ils suivent leur colonne. */
    private final Map<Integer, HeaderStyle> headerStyles = new HashMap<>();

    private boolean headerRowEnabled = true;

    private boolean totalRowEnabled = false;

    private boolean bandedRows = true;

    private boolean bandedColumns = false;

    private boolean firstColumnHighlighted = false;

    private boolean lastColumnHighlighted = false;

    // STYLE VISUEL
    private HTableStyle tableStyle = HTableStyle.PRIMARY;

    //  Options de style
    /**
     * Active ou désactive la mise en forme spéciale de la ligne d'en-tête.Quand
     * elle est active, la première ligne reçoit le fond headerBackground du
     * style courant.
     *
     * @param enabled
     */
    public void setHeaderRowEnabled(boolean enabled) {
        this.headerRowEnabled = enabled;
        refreshUI();
    }

    public boolean isHeaderRowEnabled() {
        return headerRowEnabled;
    }

    /**
     * Active la ligne totale : la dernière ligne reçoit une mise en forme
     * distincte (fond totalRowBackground du style).
     *
     * @param enabled
     */
    public void setTotalRowEnabled(boolean enabled) {
        this.totalRowEnabled = enabled;
        refreshUI();
    }

    public boolean isTotalRowEnabled() {
        return totalRowEnabled;
    }

    /**
     * Active ou désactive l'alternance de couleurs sur les lignes
     *
     * @param enabled
     */
    public void setBandedRows(boolean enabled) {
        this.bandedRows = enabled;
        refreshUI();
    }

    public boolean isBandedRows() {
        return bandedRows;
    }

    /**
     * Active ou désactive l'alternance de couleurs sur les colonnes.
     *
     * @param enabled
     */
    public void setBandedColumns(boolean enabled) {
        this.bandedColumns = enabled;
        refreshUI();
    }

    public boolean isBandedColumns() {
        return bandedColumns;
    }

    /**
     * Met en valeur la première colonne (fond firstColumnBackground du style).
     */
    public void setFirstColumnHighlighted(boolean enabled) {
        this.firstColumnHighlighted = enabled;
        refreshUI();
    }

    public boolean isFirstColumnHighlighted() {
        return firstColumnHighlighted;
    }

    /**
     * Met en valeur la dernière colonne (fond lastColumnBackground du style).
     */
    public void setLastColumnHighlighted(boolean enabled) {
        this.lastColumnHighlighted = enabled;
        refreshUI();
    }

    public boolean isLastColumnHighlighted() {
        return lastColumnHighlighted;
    }

    public HTableStyle getTableStyle() {
        return tableStyle;
    }

    /**
     * Applique un style prédéfini au tableau. Met à jour les couleurs de
     * grille, sélection et en-tête immédiatement.
     */
    public void setTableStyle(HTableStyle style) {
        this.tableStyle = style;
        if (style == null) {
            return;
        }
        setGridColor(style.getGridColor());
        setSelectionBackground(style.getSelectionBackground());
        setSelectionForeground(style.getCellForeground());
        if (getTableHeader() != null) {
            getTableHeader().setBackground(style.getHeaderBackground());
            getTableHeader().setForeground(style.getHeaderForeground());
            getTableHeader().setFont(style.getHeaderFont());
        }
        refreshUI();
    }

    /**
     * Remet le style par défaut (PRIMARY) sans aucune personnalisation.
     */
    public void resetStyle() {
        setTableStyle(HTableStyle.PRIMARY);
        clearAllVisualStates();
    }

    /**
     * Affiche ou masque le quadrillage léger entre les cellules. Ce quadrillage
     * est purement visuel — il ne crée pas de bordures réelles.
     */
    public void setGridVisible(boolean visible) {
        this.gridVisible = visible;
        refreshUI();
    }

    public boolean isGridVisible() {
        return gridVisible;
    }

    /**
     * Active la répétition de la ligne d'en-tête à l'impression (multi-pages).
     * Utilise l'API d'impression de JTable via le PrintMode. Cette option n'a
     * d'effet qu'au moment de l'impression.
     *
     * @param repeat true pour répéter l'en-tête sur chaque page imprimée
     */
    public void setHeaderRowRepeated(boolean repeat) {
        // JTable gère cela via getPrintable() — on stocke le flag pour l'utiliser
        // au moment de l'impression dans une méthode print() dédiée.
        putClientProperty("HSuperTable.repeatHeader", repeat);
    }

    public boolean isHeaderRowRepeated() {
        Object val = getClientProperty("HSuperTable.repeatHeader");
        return Boolean.TRUE.equals(val);
    }

    /**
     * Définit l'alignement horizontal du texte d'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param align SwingConstants.LEFT / CENTER / RIGHT
     */
    public void setColumnHeaderAlignment(int col, int align) {
        getHeaderStyle(col).setHorizontalAlignment(align);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Retourne l'alignement horizontal de l'en-tête d'une colonne. LEFT par
     * défaut si non défini.
     *
     * @param col index de la colonne
     * @return SwingConstants.LEFT / CENTER / RIGHT
     */
    public int getColumnHeaderAlignment(int col) {
        return findHeaderStyle(col)
                .map(HeaderStyle::getHorizontalAlignment)
                .orElse(SwingConstants.LEFT);
    }

    /**
     * Style de l'en-tête de la colonne (indice VUE), créé au besoin. Il est rangé
     * par colonne modèle et suit donc la colonne lors d'un déplacement. Pour un
     * indice invalide, renvoie un style détaché : les modifications sont ignorées.
     */
    public HeaderStyle getHeaderStyle(int col) {
        int modelCol = toModelColumn(col);
        if (modelCol < 0) {
            return new HeaderStyle();
        }
        return headerStyles.computeIfAbsent(modelCol, k -> new HeaderStyle());
    }

    /** Style existant de l'en-tête (indice VUE), sans jamais en créer. */
    public Optional<HeaderStyle> findHeaderStyle(int col) {
        int modelCol = toModelColumn(col);
        return modelCol < 0 ? Optional.empty() : Optional.ofNullable(headerStyles.get(modelCol));
    }

    /**
     * Définit la couleur de fond de l'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param color couleur souhaitée, null pour revenir au style global
     */
    public void setHeaderBackground(int col, Color color) {
        getHeaderStyle(col).setBackground(color);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Définit la couleur du texte de l'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param color couleur souhaitée, null pour revenir au style global
     */
    public void setHeaderForeground(int col, Color color) {
        getHeaderStyle(col).setForeground(color);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Définit l'alignement horizontal du texte d'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param align SwingConstants.LEFT / CENTER / RIGHT
     */
    public void setHeaderAlignment(int col, int align) {
        getHeaderStyle(col).setHorizontalAlignment(align);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Active ou désactive le gras sur l'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param bold true = gras
     */
    public void setHeaderBold(int col, boolean bold) {
        getHeaderStyle(col).setBold(bold);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Active ou désactive l'italique sur l'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param italic true = italique
     */
    public void setHeaderItalic(int col, boolean italic) {
        getHeaderStyle(col).setItalic(italic);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Définit la taille du texte de l'en-tête d'une colonne.
     *
     * @param col index de la colonne
     * @param fontSize taille en points, -1 pour revenir à la taille globale
     */
    public void setHeaderFontSize(int col, float fontSize) {
        getHeaderStyle(col).setFontSize(fontSize);
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Remet le style de l'en-tête d'une colonne aux valeurs par défaut.
     *
     * @param col index de la colonne
     */
    public void resetHeaderStyle(int col) {
        int modelCol = toModelColumn(col);
        if (modelCol >= 0) {
            headerStyles.remove(modelCol);
        }
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }

    /**
     * Remet tous les en-têtes aux valeurs par défaut du style global.
     */
    public void resetAllHeaderStyles() {
        headerStyles.clear();
        if (getTableHeader() != null) {
            getTableHeader().repaint();
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 8. LIGNES ET COLONNES
    //    Insertion, suppression, dimensions. Les méthodes *InModel sont des points d'extension.
    // ═══════════════════════════════════════════════════════════════════════════

    // Les indices de cette API sont des indices VUE. HTable les convertit en
    // indices MODÈLE, appelle le point d'extension protégé correspondant
    // (insertRowInModel, removeColumnFromModel...) puis laisse la structure
    // suivre : les lignes via tableChanged (qui voit aussi les modifications
    // faites directement sur le TableModel), les colonnes ici.
    /**
     * Insère une ligne vide au-dessus de la ligne donnée.
     */
    public void insertRowAbove(int row) {
        if (row < 0 || row > getRowCount()) {
            return;
        }
        insertRowInModel(viewToModelRowInsertIndex(row));
        refreshUI();
    }

    /**
     * Insère une ligne vide en-dessous de la ligne donnée.
     */
    public void insertRowBelow(int row) {
        insertRowAbove(row + 1);
    }

    /**
     * Insère une colonne vide à gauche de la colonne donnée.
     */
    public void insertColumnLeft(int col) {
        insertColumnLeft(col, null);
    }

    public void insertColumnLeft(int col, String nameColumn) {
        if (col < 0 || col > getColumnCount()) {
            return;
        }
        String name = (nameColumn == null) ? "Colonne " + (col + 1) : nameColumn + " " + (col + 1);
        int oldColCount = getColumnCount();
        int widthSource = (col < oldColCount)
                ? toModelColumn(col)
                : (oldColCount > 0 ? toModelColumn(oldColCount - 1) : -1);
        insertColumnWithLayout(viewToModelColumnInsertIndex(col), name, widthSource);
    }

    public void insertColumnRight(int col) {
        insertColumnRight(col, null);
    }

    /**
     * Insère une colonne vide à droite de la colonne donnée.
     */
    public void insertColumnRight(int col, String nameColumn) {
        if (col < 0 || col >= getColumnCount()) {
            return;
        }
        int insertAt = col + 1;
        String name = (nameColumn == null)
                ? "Colonne " + (insertAt + 1)
                : nameColumn + " " + (insertAt + 1);
        insertColumnWithLayout(viewToModelColumnInsertIndex(insertAt), name, toModelColumn(col));
    }

    /**
     * Supprime la ligne à l'index donné.
     */
    public void deleteRow(int row) {
        if (row < 0 || row >= getRowCount()) {
            return;
        }
        removeRowFromModel(toModelRow(row));
        refreshUI();
    }

    /**
     * Supprime plusieurs lignes en une fois. Les indices VUE sont convertis en
     * indices MODÈLE AVANT toute suppression, puis supprimés de la fin vers le
     * début pour éviter le décalage d'index.
     *
     * @param rows tableau des index à supprimer (non trié, c'est géré ici)
     */
    public void deleteRows(int[] rows) {
        Set<Integer> modelRows = new TreeSet<>(Collections.reverseOrder());
        for (int r : rows) {
            int modelRow = toModelRow(r);
            if (modelRow >= 0) {
                modelRows.add(modelRow);
            }
        }
        for (int modelRow : modelRows) {
            removeRowFromModel(modelRow);
        }
        refreshUI();
    }

    /**
     * Supprime toutes les lignes de la sélection courante.
     */
    public void deleteSelectedRows() {
        deleteRows(getSelectedRowsArray());
        clearSelection();
    }

    /**
     * Supprime la colonne à l'index donné.
     */
    public void deleteColumn(int col) {
        if (col < 0 || col >= getColumnCount()) {
            return;
        }
        removeModelColumn(toModelColumn(col));
        refreshUI();
    }

    /**
     * Supprime plusieurs colonnes en une fois. Même principe que deleteRows() :
     * de droite à gauche.
     */
    public void deleteColumns(int[] cols) {
        Set<Integer> modelCols = new TreeSet<>(Collections.reverseOrder());
        for (int c : cols) {
            int modelCol = toModelColumn(c);
            if (modelCol >= 0) {
                modelCols.add(modelCol);
            }
        }
        for (int modelCol : modelCols) {
            removeModelColumn(modelCol);
        }
        refreshUI();
    }

    /**
     * Vide le tableau (supprime toutes les lignes, conserve les colonnes) ainsi
     * que toute la structure (fusions, subdivisions, styles).
     */
    public void clearTable() {
        for (int r = getModel().getRowCount() - 1; r >= 0; r--) {
            removeRowFromModel(r);
        }
        structureModel.clear();
        refreshUI();
    }

    /**
     * Définit la hauteur d'une ligne précise. JTable gère déjà
     * setRowHeight(int) globalement — on ajoute la version par ligne.
     */
    public void setRowHeight(int row, int height) {
        if (row >= 0 && row < getRowCount() && height > 0) {
            super.setRowHeight(row, height);
        }
    }

    /**
     * Applique la même hauteur à toutes les lignes.
     */
    public void setAllRowsHeight(int height) {
        if (height > 0) {
            super.setRowHeight(height);
        }
    }

    /**
     * Définit la largeur d'une colonne précise.
     */
    public void setColumnWidth(int col, int width) {
        if (col >= 0 && col < getColumnCount() && width > 0) {
            getColumnModel().getColumn(col).setPreferredWidth(width);
        }
    }

    /**
     * Applique la même largeur à toutes les colonnes.
     */
    public void setAllColumnsWidth(int width) {
        for (int c = 0; c < getColumnCount(); c++) {
            getColumnModel().getColumn(c).setPreferredWidth(width);
        }
    }

    /**
     * Répartit la hauteur de toutes les lignes de façon uniforme. La hauteur
     * cible est la moyenne des hauteurs actuelles.
     */
    public void distributeRowsEvenly() {
        if (getRowCount() == 0) {
            return;
        }
        int total = 0;
        for (int r = 0; r < getRowCount(); r++) {
            total += getRowHeight(r);
        }
        int avg = total / getRowCount();
        setAllRowsHeight(Math.max(avg, 20));
    }

    /**
     * Répartit la largeur de toutes les colonnes de façon uniforme. Utilise la
     * largeur totale actuelle du tableau divisée par le nombre de colonnes.
     */
    public void distributeColumnsEvenly() {
        if (getColumnCount() == 0) {
            return;
        }
        int totalW = 0;
        for (int c = 0; c < getColumnCount(); c++) {
            totalW += getColumnModel().getColumn(c).getWidth();
        }
        int avg = totalW / getColumnCount();
        setAllColumnsWidth(Math.max(avg, 20));
    }

    /**
     * Ajustement automatique selon le mode choisi.AUTOFIT_CONTENT : chaque
     * colonne s'adapte au contenu le plus large (en-tête inclus) + une marge de
     * 20px.

     * AUTOFIT_WINDOW : toutes les colonnes se partagent équitablement la
     * largeur du composant parent visible.
     *
     * @param mode HTable.AUTOFIT_CONTENT ou HTable.AUTOFIT_WINDOW
     */
    public void autoFit(int mode) {
        if (mode == AUTOFIT_WINDOW) {
            // Largeur totale disponible = largeur du parent ou du viewport
            int availableWidth = getParent() != null ? getParent().getWidth() : getWidth();
            if (availableWidth <= 0 || getColumnCount() == 0) {
                return;
            }
            int colW = availableWidth / getColumnCount();
            setAllColumnsWidth(Math.max(colW, 20));
        } else {
            // AUTOFIT_CONTENT : on mesure le contenu de chaque colonne
            for (int col = 0; col < getColumnCount(); col++) {
                int maxW = 0;
                // En-tête
                var headerRenderer = getTableHeader().getDefaultRenderer();
                var headerComp = headerRenderer.getTableCellRendererComponent(
                        this, getColumnName(col), false, false, 0, col);
                maxW = Math.max(maxW, headerComp.getPreferredSize().width);
                // Cellules
                for (int row = 0; row < getRowCount(); row++) {
                    var renderer = getCellRenderer(row, col);
                    var comp = prepareRenderer(renderer, row, col);
                    maxW = Math.max(maxW, comp.getPreferredSize().width);
                }
                getColumnModel().getColumn(col).setPreferredWidth(maxW + 20);
            }
        }
        revalidate();
        repaint();
    }

    // Le TableModel de Swing n'a pas d'API standard pour ajouter/supprimer une
    // ligne ou une colonne. Ces méthodes savent le faire pour DefaultTableModel
    // (et ses sous-classes). Pour un autre modèle, les surcharger.
    /**
     * Insère une ligne vide à l'indice MODÈLE donné.
     */
    protected void insertRowInModel(int modelIndex) {
        if (getModel() instanceof DefaultTableModel dm) {
            dm.insertRow(modelIndex, new Object[dm.getColumnCount()]);
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez insertRowInModel().");
    }

    /**
     * Supprime la ligne d'indice MODÈLE donné.
     */
    protected void removeRowFromModel(int modelIndex) {
        if (getModel() instanceof DefaultTableModel dm) {
            dm.removeRow(modelIndex);
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez removeRowFromModel().");
    }

    /**
     * Insère une colonne vide à l'indice MODÈLE donné. Doit signaler le
     * changement par un événement de structure (comme DefaultTableModel).
     */
    @SuppressWarnings("unchecked")
    protected void insertColumnInModel(int modelIndex, String name) {
        if (getModel() instanceof DefaultTableModel dm) {
            Vector<Object> identifiers = new Vector<>();
            for (int c = 0; c < dm.getColumnCount(); c++) {
                identifiers.add(dm.getColumnName(c));
            }
            identifiers.add(modelIndex, name);
            for (Object row : dm.getDataVector()) {
                ((Vector<Object>) row).add(modelIndex, null);
            }
            dm.setColumnIdentifiers(identifiers);
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez insertColumnInModel().");
    }

    /**
     * Supprime la colonne d'indice MODÈLE donné. Doit signaler le changement
     * par un événement de structure (comme DefaultTableModel).
     */
    @SuppressWarnings("unchecked")
    protected void removeColumnFromModel(int modelIndex) {
        if (getModel() instanceof DefaultTableModel dm) {
            Vector<Object> identifiers = new Vector<>();
            for (int c = 0; c < dm.getColumnCount(); c++) {
                if (c != modelIndex) {
                    identifiers.add(dm.getColumnName(c));
                }
            }
            for (Object row : dm.getDataVector()) {
                ((Vector<Object>) row).remove(modelIndex);
            }
            dm.setColumnIdentifiers(identifiers);
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez removeColumnFromModel().");
    }

    /**
     * Insère une colonne à l'indice MODÈLE insertAt, en préservant les largeurs
     * des colonnes existantes et les hauteurs de lignes. widthSourceCol
     * désigne, dans l'ANCIENNE numérotation MODÈLE, la colonne dont la largeur
     * doit être reprise pour la nouvelle colonne. -1 ou hors bornes → largeur
     * de la dernière colonne existante, ou 100 si le tableau n'a aucune
     * colonne.
     */
    private void insertColumnWithLayout(int insertAt, String columnName, int widthSourceCol) {
        int oldColCount = getModel().getColumnCount();
        int[] savedWidths = new int[oldColCount];
        for (int m = 0; m < oldColCount; m++) {
            int v = convertColumnIndexToView(m);
            savedWidths[m] = v >= 0 ? getColumnModel().getColumn(v).getWidth() : 100;
        }

        int rowCount = getRowCount();
        int[] savedHeights = new int[rowCount];
        for (int r = 0; r < rowCount; r++) {
            savedHeights[r] = getRowHeight(r);
        }

        adjustingStructure = true;
        try {
            insertColumnInModel(insertAt, columnName);
            structureModel.columnsInserted(insertAt, insertAt);
            filterModel.columnInserted(insertAt);
            shiftColumnKeys(declaredColumnClasses, insertAt, 1);
            shiftColumnKeys(headerStyles, insertAt, 1);
        } finally {
            adjustingStructure = false;
        }

        int newColCount = getColumnCount();
        int defaultNewWidth;
        if (widthSourceCol >= 0 && widthSourceCol < oldColCount) {
            defaultNewWidth = savedWidths[widthSourceCol];
        } else {
            defaultNewWidth = oldColCount > 0 ? savedWidths[oldColCount - 1] : 100;
        }

        for (int c = 0; c < newColCount; c++) {
            int width;
            if (c < insertAt) {
                width = savedWidths[c];
            } else if (c == insertAt) {
                width = defaultNewWidth;
            } else {
                width = savedWidths[c - 1];
            }
            getColumnModel().getColumn(c).setPreferredWidth(width);
            getColumnModel().getColumn(c).setWidth(width);
        }

        for (int r = 0; r < Math.min(rowCount, getRowCount()); r++) {
            super.setRowHeight(r, savedHeights[r]);
        }

        refreshUI();
    }

    private void removeModelColumn(int modelCol) {
        adjustingStructure = true;
        try {
            removeColumnFromModel(modelCol);
            List<MergeRegion> dissolved = structureModel.columnsRemoved(modelCol, modelCol);
            restoreSurvivingValues(dissolved, false, modelCol, modelCol);
            declaredColumnClasses.remove(modelCol);
            headerStyles.remove(modelCol);
            shiftColumnKeys(declaredColumnClasses, modelCol + 1, -1);
            shiftColumnKeys(headerStyles, modelCol + 1, -1);
        } finally {
            adjustingStructure = false;
        }
        // Après coup : peut réappliquer les filtres restants
        filterModel.columnRemoved(modelCol);
    }

    private int viewToModelRowInsertIndex(int viewRow) {
        return viewRow >= getRowCount() ? getModel().getRowCount() : toModelRow(viewRow);
    }

    private int viewToModelColumnInsertIndex(int viewCol) {
        return viewCol >= getColumnCount() ? getModel().getColumnCount() : toModelColumn(viewCol);
    }

    /**
     * Les données rangées par colonne MODÈLE (types déclarés, styles d'en-tête)
     * suivent leur colonne quand on en insère ou supprime une avant elles.
     */
    private static <V> void shiftColumnKeys(Map<Integer, V> map, int fromModelColumn, int delta) {
        Map<Integer, V> shifted = new HashMap<>();
        map.forEach((key, value)
                -> shifted.put(key >= fromModelColumn ? key + delta : key, value));
        map.clear();
        map.putAll(shifted);
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 9. RÉORDONNANCEMENT
    //    Déplacement des colonnes et des lignes.
    // ═══════════════════════════════════════════════════════════════════════════

    /** Vrai pendant un lot de déplacements de colonnes (voir runColumnReorder) : columnMoved est alors suspendu. */
    private boolean columnReorderInProgress;

    /** Autorise le réordonnancement des colonnes par glisser-déposer sur l'en-tête. */
    private boolean columnReorderingAllowed = true;

    /** Déplacement de lignes par le bord gauche, et durée de survol requise (ms). */
    private boolean rowDragHandleEnabled = true;

    private int rowDragHandleDelay = 1200;

    /**
     * Vrai pendant la mise à jour du modèle après un réordonnancement : les
     * colonnes existantes sont alors conservées au lieu d'être recréées.
     */
    private boolean keepColumnsOnStructureChange;

    /**
     * Autorise ou interdit le glisser-déposer des en-têtes de colonnes. Remplace
     * header.setReorderingAllowed(), que HBasicTableUI désactive pour laisser
     * la main à son propre contrôleur.
     */
    public void setColumnReorderingAllowed(boolean allowed) {
        this.columnReorderingAllowed = allowed;
    }

    /** Vrai si les colonnes peuvent être réordonnées par glisser-déposer. */
    public boolean isColumnReorderingAllowed() {
        return columnReorderingAllowed;
    }

    /**
     * Ne recrée pas les colonnes quand le modèle est réordonné (voir
     * commitColumnOrderToModel) : les TableColumn existantes gardent largeurs,
     * rendus et titres, seuls leurs indices modèle changent.
     */
    @Override
    public void createDefaultColumnsFromModel() {
        if (keepColumnsOnStructureChange) {
            return;
        }
        super.createDefaultColumnsFromModel();
    }

    /**
     * Exécute un lot de déplacements de colonnes comme une seule opération : la
     * réaction habituelle à columnMoved est suspendue pendant le lot, puis on
     * vérifie l'adjacence des fusions et l'ordre d'affichage est reporté dans le
     * modèle (voir commitColumnOrderToModel). Sans cela, les états intermédiaires
     * d'un bloc en transit défont ses fusions.
     */
    public void runColumnReorder(Runnable moves) {
        // Le focus suit sa colonne : on la retient par son objet, pas par son indice
        TableColumnModel columnModel = getColumnModel();
        TableColumn focusedColumnRef = focusedColumn >= 0 && focusedColumn < columnModel.getColumnCount()
                ? columnModel.getColumn(focusedColumn) : null;
        columnReorderInProgress = true;
        try {
            moves.run();
            TableStructureIntegrity.enforceColumnAdjacency(this);
            normalizeMergedColumnOrder();
            commitColumnOrderToModel();
        } finally {
            columnReorderInProgress = false;
        }
        for (int v = 0; focusedColumnRef != null && v < columnModel.getColumnCount(); v++) {
            if (columnModel.getColumn(v) == focusedColumnRef) {
                focusedColumn = v;
                break;
            }
        }
        cellSelectionModel.clearSelection();
        refreshUI();
    }

    /**
     * Sélectionne des lignes entières (toutes les colonnes), via le modèle de
     * sélection de cellules qui est la source de vérité.
     */
    public void selectRows(int firstRow, int lastRow) {
        if (firstRow < 0 || lastRow >= getRowCount() || firstRow > lastRow || getColumnCount() == 0) {
            return;
        }
        setSelection(new CellRange(firstRow, 0, lastRow, getColumnCount() - 1));
        setFocusedCell(firstRow, 0);
    }

    public boolean isRowDragHandleEnabled() {
        return rowDragHandleEnabled;
    }

    public void setRowDragHandleEnabled(boolean enabled) {
        this.rowDragHandleEnabled = enabled;
        repaint();
    }

    public int getRowDragHandleDelay() {
        return rowDragHandleDelay;
    }

    public void setRowDragHandleDelay(int millis) {
        this.rowDragHandleDelay = Math.max(0, millis);
    }

    /**
     * Vrai si les lignes peuvent être déplacées. Un tri actif ne déplace les
     * lignes qu'à l'affichage : l'ordre du modèle n'aurait plus de rapport
     * avec ce que l'utilisateur voit, donc le déplacement est alors refusé.
     */
    public boolean isRowReorderAvailable() {
        RowSorter<? extends TableModel> sorter = getRowSorter();
        return !filterModel.isActive() && (sorter == null || sorter.getSortKeys().isEmpty());
    }

    /**
     * Déplace les lignes [firstRow, lastRow] pour que firstRow se retrouve en
     * toRow (mêmes conventions que DefaultTableModel.moveRow) : le modèle de
     * données, la structure (fusions, subdivisions, styles) et les hauteurs de
     * lignes suivent d'un seul tenant. Les lignes déplacées et celles qu'elles
     * enjambent doivent former des blocs entiers (aucune fusion coupée).
     *
     * @return vrai si le déplacement a eu lieu (ou n'avait rien à faire)
     */
    public boolean moveRows(int firstRow, int lastRow, int toRow) {
        int count = lastRow - firstRow + 1;
        if (!isRowReorderAvailable() || firstRow < 0 || lastRow < firstRow
                || lastRow >= getRowCount() || toRow < 0 || toRow + count > getRowCount()) {
            return false;
        }
        if (toRow == firstRow) {
            return true;
        }
        if (!isRowMoveCoherent(firstRow, lastRow, toRow)) {
            return false;
        }
        if (isEditing() && !getCellEditor().stopCellEditing()) {
            return false;
        }

        // Hauteurs de la zone touchée, déplacées comme les lignes elles-mêmes
        int lo = Math.min(firstRow, toRow);
        int hi = Math.max(lastRow, toRow + count - 1);
        List<Integer> heights = new ArrayList<>(hi - lo + 1);
        for (int r = lo; r <= hi; r++) {
            heights.add(getRowHeight(r));
        }
        List<Integer> moved = new ArrayList<>(heights.subList(firstRow - lo, lastRow - lo + 1));
        heights.subList(firstRow - lo, lastRow - lo + 1).clear();
        heights.addAll(toRow - lo, moved);

        //Capture du focus
        // Focus à faire suivre (le changement de structure efface le focus de sous-cellule)
        int oldFocusedRow = focusedRow;
        InternalCellHit oldInternalFocus = focusedInternalCell;

        // Le modèle signale un simple UPDATE : la structure est mise à jour
        adjustingStructure = true;
        try {
            moveRowsInModel(firstRow, lastRow, toRow);
            structureModel.rowsMoved(firstRow, lastRow, toRow);
        } finally {
            adjustingStructure = false;
        }
        for (int i = 0; i < heights.size(); i++) {
            if (getRowHeight(lo + i) != heights.get(i)) {
                super.setRowHeight(lo + i, heights.get(i));
            }
        }
        // Le focus suit sa ligne, au lieu de rester sur l'indice qu'elle occupait
        focusedRow = rowAfterMove(oldFocusedRow, firstRow, lastRow, toRow);
        if (oldInternalFocus != null) {
            focusedInternalCell = new InternalCellHit(
                    rowAfterMove(oldInternalFocus.row, firstRow, lastRow, toRow),
                    oldInternalFocus.col, oldInternalFocus.path);
        }
        clearSelection();
        return true;
    }

    /**
     * Vrai si le modèle de données sait réordonner ses colonnes. Par défaut,
     * seuls les DefaultTableModel le savent ; à redéfinir avec
     * reorderColumnsInModel pour un autre modèle. Sans cela, les colonnes se
     * déplacent à l'affichage seulement, comme avant.
     */
    protected boolean canReorderColumnsInModel() {
        return getModel() instanceof DefaultTableModel;
    }

    /**
     * Réordonne les colonnes du modèle : la colonne MODÈLE i devient la colonne
     * newIndexOfColumn[i], et les titres sont ceux de titles (indexés par
     * NOUVEL indice). Doit signaler le changement par un événement de
     * structure (comme DefaultTableModel.setColumnIdentifiers).
     */
    @SuppressWarnings("unchecked")
    protected void reorderColumnsInModel(int[] newIndexOfColumn, Object[] titles) {
        if (getModel() instanceof DefaultTableModel dm) {
            int n = newIndexOfColumn.length;
            for (Object row : dm.getDataVector()) {
                Vector<Object> values = (Vector<Object>) row;
                if (values.size() < n) {
                    values.setSize(n);
                }
                Object[] old = values.toArray();
                for (int m = 0; m < n; m++) {
                    if (newIndexOfColumn[m] != m) {
                        values.set(newIndexOfColumn[m], old[m]);
                    }
                }
            }
            dm.setColumnIdentifiers(new Vector<Object>(Arrays.asList(titles)));
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez reorderColumnsInModel().");
    }

    /**
     * Déplace les lignes MODÈLE [first, last] pour que first se retrouve en to
     * (mêmes conventions que DefaultTableModel.moveRow). Point d'extension pour
     * les modèles qui ne sont pas des DefaultTableModel.
     */
    protected void moveRowsInModel(int first, int last, int to) {
        if (getModel() instanceof DefaultTableModel dm) {
            dm.moveRow(first, last, to);
            return;
        }
        throw new UnsupportedOperationException("Le TableModel " + getModel().getClass().getName()
                + " n'est pas un DefaultTableModel : surchargez moveRowsInModel().");
    }

    /**
     * Remet dans l'ordre du modèle les colonnes de chaque fusion horizontale :
     * la valeur d'une fusion est stockée dans sa colonne d'origine, la plus à
     * gauche, et doit y rester quand le modèle est réordonné. Sans effet tant
     * qu'on ne déplace que des blocs entiers.
     */
    private void normalizeMergedColumnOrder() {
        TableColumnModel columnModel = getColumnModel();
        for (MergeRegion region : structureModel.getMergeRegions()) {
            if (region.colSpan <= 1) {
                continue;
            }
            int first = Integer.MAX_VALUE;
            for (int i = 0; i < region.colSpan; i++) {
                int viewIndex = convertColumnIndexToView(region.originCol + i);
                if (viewIndex < 0) {
                    first = -1;
                    break;
                }
                first = Math.min(first, viewIndex);
            }
            if (first < 0) {
                continue;
            }
            for (int i = 0; i < region.colSpan; i++) {
                int current = convertColumnIndexToView(region.originCol + i);
                if (current != first + i) {
                    columnModel.moveColumn(current, first + i);
                }
            }
        }
    }

    /**
     * Reporte l'ordre d'affichage des colonnes dans le modèle : à la fin, la
     * colonne affichée en position v est aussi la colonne MODÈLE v. Données,
     * titres, structure (fusions, subdivisions, styles), types déclarés, styles
     * d'en-tête, tri et référence de tri par couleur sont permutés d'un seul
     * tenant, et les TableColumn existantes sont conservées (largeurs, rendu).
     * Sans effet si l'ordre d'affichage est déjà celui du modèle, ou si le
     * modèle ne sait pas se réordonner (voir canReorderColumnsInModel).
     */
    private void commitColumnOrderToModel() {
        TableColumnModel columnModel = getColumnModel();
        int n = columnModel.getColumnCount();
        if (n != getModel().getColumnCount() || !canReorderColumnsInModel()) {
            return;
        }
        // La colonne MODÈLE m sera affichée en position newIndexOfColumn[m]
        int[] newIndexOfColumn = new int[n];
        boolean[] seen = new boolean[n];
        boolean identity = true;
        for (int v = 0; v < n; v++) {
            int m = columnModel.getColumn(v).getModelIndex();
            if (m < 0 || m >= n || seen[m]) {
                return; // colonnes incohérentes : on ne touche à rien
            }
            seen[m] = true;
            newIndexOfColumn[m] = v;
            identity &= (m == v);
        }
        if (identity) {
            return;
        }
        if (isEditing() && !getCellEditor().stopCellEditing()) {
            getCellEditor().cancelCellEditing();
        }

        // État que le changement de structure du modèle réinitialise
        int rows = getRowCount();
        int[] heights = new int[rows];
        for (int r = 0; r < rows; r++) {
            heights[r] = getRowHeight(r);
        }
        RowSorter<? extends TableModel> sorter = getRowSorter();
        List<RowSorter.SortKey> sortKeys = sorter == null
                ? List.of() : new ArrayList<>(sorter.getSortKeys());
        // Titres affichés (un titre renommé ne vit que dans sa TableColumn)
        Object[] titles = new Object[n];
        for (int v = 0; v < n; v++) {
            titles[v] = columnModel.getColumn(v).getHeaderValue();
        }

        InternalCellHit oldInternalFocus = focusedInternalCell; // effacé par le changement de structure
        adjustingStructure = true;
        keepColumnsOnStructureChange = true;
        try {
            structureModel.columnsReordered(newIndexOfColumn);
            permuteColumnKeys(declaredColumnClasses, newIndexOfColumn);
            permuteColumnKeys(headerStyles, newIndexOfColumn);
            filterModel.columnsReordered(newIndexOfColumn);
            if (colorSortReference != null) {
                colorSortReference = new ColorSortReference(
                        newIndexOfColumn[colorSortReference.modelColumn()], colorSortReference.color());
            }
            for (int v = 0; v < n; v++) {
                columnModel.getColumn(v).setModelIndex(v);
            }
            reorderColumnsInModel(newIndexOfColumn, titles);
        } finally {
            keepColumnsOnStructureChange = false;
            adjustingStructure = false;
        }

        if (oldInternalFocus != null && oldInternalFocus.col >= 0 && oldInternalFocus.col < n) {
            focusedInternalCell = new InternalCellHit(oldInternalFocus.row,
                    newIndexOfColumn[oldInternalFocus.col], oldInternalFocus.path);
        }

        // Le changement de structure a réinitialisé les hauteurs de lignes et
        // la lecture du modèle par le tri
        for (int r = 0; r < Math.min(rows, getRowCount()); r++) {
            if (getRowHeight(r) != heights[r]) {
                super.setRowHeight(r, heights[r]);
            }
        }
        reapplySortAfterColumnReorder(sortKeys, newIndexOfColumn);
    }

    /**
     * Rétablit le tri en cours sur les colonnes à leurs nouveaux indices
     * (tri par couleur compris), puisqu'un tri désigne ses colonnes par
     * indice MODÈLE.
     */
    private void reapplySortAfterColumnReorder(List<RowSorter.SortKey> oldKeys, int[] newIndexOfColumn) {
        if (oldKeys.isEmpty()) {
            return;
        }
        List<RowSorter.SortKey> keys = new ArrayList<>();
        for (RowSorter.SortKey key : oldKeys) {
            int col = key.getColumn();
            keys.add(new RowSorter.SortKey(
                    col >= 0 && col < newIndexOfColumn.length ? newIndexOfColumn[col] : col,
                    key.getSortOrder()));
        }
        TableRowSorter<TableModel> sorter = (colorSortReference != null && keys.size() == 1)
                ? newNonClickableSorter(getModel(), colorSortReference)
                : newNonClickableSorter(getModel());
        setRowSorter(sorter);
        sorter.setSortKeys(keys);
        sorter.sort();
    }

    /**
     * Renumérote les clés d'une table indexée par colonne MODÈLE : la colonne i
     * devient la colonne newIndexOfColumn[i].
     */
    private static <V> void permuteColumnKeys(Map<Integer, V> map, int[] newIndexOfColumn) {
        Map<Integer, V> permuted = new HashMap<>();
        map.forEach((key, value) -> permuted.put(
                key >= 0 && key < newIndexOfColumn.length ? newIndexOfColumn[key] : key, value));
        map.clear();
        map.putAll(permuted);
    }

    /**
     * Indice d'une ligne après le déplacement des lignes [first, last] en to
     * (même règle que le modèle de structure) : le bloc se décale de
     * (to - first), les lignes qu'il enjambe de sa hauteur dans l'autre sens.
     * Les autres lignes, et les indices négatifs (rien), ne changent pas.
     */
    private static int rowAfterMove(int row, int first, int last, int to) {
        int n = last - first + 1;
        if (row >= first && row <= last) {
            return row + (to - first);
        }
        if (to > first && row > last && row <= to + n - 1) {
            return row - n; // le bloc descend : les lignes enjambées remontent
        }
        if (to < first && row >= to && row < first) {
            return row + n; // le bloc monte : les lignes enjambées descendent
        }
        return row;
    }

    /**
     * Vérifie que le déplacement ne coupe aucune fusion : le bloc déplacé et
     * les lignes qu'il enjambe doivent commencer et finir sur des frontières
     * de blocs.
     */
    private boolean isRowMoveCoherent(int firstRow, int lastRow, int toRow) {
        if (TableStructureIntegrity.getRowBlockRange(this, firstRow)[0] != firstRow
                || TableStructureIntegrity.getRowBlockRange(this, lastRow)[1] != lastRow) {
            return false;
        }
        int count = lastRow - firstRow + 1;
        if (toRow > firstRow) {
            int displacedEnd = toRow + count - 1;
            return TableStructureIntegrity.getRowBlockRange(this, displacedEnd)[1] == displacedEnd;
        }
        return TableStructureIntegrity.getRowBlockRange(this, toRow)[0] == toRow;
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 10. FUSION ET FRACTIONNEMENT
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Vrai si la sélection courante peut être fusionnée : au moins deux
     * cellules, contiguës dans les données (tri, colonnes déplacées), et sans
     * chevauchement partiel d'une fusion existante.
     */
    public boolean canMergeSelection() {
        if (cellSelectionModel.getRanges().size() != 1) {
            return false;
        }
        CellRange sel = getSelection();
        if (sel == null || sel.isSingleCell()) {
            return false;
        }
        if (!TableStructureIntegrity.isMergeableViewRange(
                this, sel.rowStart, sel.rowEnd, sel.colStart, sel.colEnd)) {
            return false;
        }
        return structureModel.canMerge(
                toModelRow(sel.rowStart), toModelColumn(sel.colStart),
                toModelRow(sel.rowEnd), toModelColumn(sel.colEnd));
    }

    /**
     * Fusionne la zone sélectionnée. Remplace mergeSelectedCells() qui
     * dépendait de l'ancienne sélection par lignes.
     */
    public void mergeSelection() {
        CellRange sel = getSelection();
        if (sel == null || !canMergeSelection()) {
            return;
        }
        mergeCells(sel.rowStart, sel.colStart, sel.rowEnd, sel.colEnd);
    }

    /**
     * Fusionne les cellules dans la zone (r1,c1) → (r2,c2) (indices VUE). La
     * cellule en haut à gauche devient la cellule principale et concatène son
     * contenu à celui des autres cellules. Les autres cellules de la zone sont
     * vidées et marquées comme absorbées. Sans effet si la zone n'est pas
     * contiguë dans les données (tri, colonnes déplacées) ou chevauche
     * partiellement une fusion existante.
     *
     * @param r1 ligne du coin supérieur gauche
     * @param c1 colonne du coin supérieur gauche
     * @param r2 ligne du coin inférieur droit
     * @param c2 colonne du coin inférieur droit
     */
    public void mergeCells(int r1, int c1, int r2, int c2) {
        int rowStart = Math.min(r1, r2), rowEnd = Math.max(r1, r2);
        int colStart = Math.min(c1, c2), colEnd = Math.max(c1, c2);
        if (rowStart < 0 || colStart < 0 || rowEnd >= getRowCount() || colEnd >= getColumnCount()) {
            return;
        }
        if (!TableStructureIntegrity.isMergeableViewRange(this, rowStart, rowEnd, colStart, colEnd)) {
            return;
        }
        if (mergeModelRange(toModelRow(r1), toModelColumn(c1), toModelRow(r2), toModelColumn(c2))) {
            refreshUI();
        }
    }

    /**
     * Défusionne la cellule à la position donnée (indices VUE). Si la cellule
     * est absorbée, remonte à la cellule principale et la libère.
     */
    public void unmergeCell(int row, int col) {
        int modelRow = toModelRow(row);
        int modelCol = toModelColumn(col);
        if (modelRow < 0 || modelCol < 0) {
            return;
        }
        MergeRegion region = structureModel.getMergeAt(modelRow, modelCol);
        if (region != null) {
            unmergeRegion(region);
        }
        refreshUI();
    }

    /**
     * Défait une fusion ET restitue au TableModel les valeurs qu'avaient les
     * cellules avant la fusion. Seul pont entre le modèle de structure et le
     * modèle de données pour cette opération : à utiliser plutôt que
     * getStructureModel().unmerge(...), qui laisserait les cellules libérées
     * vides.
     */
    public void unmergeRegion(MergeRegion region) {
        MergeRegion removed = structureModel.unmerge(region.originRow, region.originCol);
        if (removed == null) {
            return;
        }
        adjustingStructure = true;
        try {
            restoreRegionValues(removed);
        } finally {
            adjustingStructure = false;
        }
    }

    /**
     * Fractionne une cellule fusionnée en targetRows × targetCols
     * sous-cellules.Exemple : une fusion 4×4 fractionnée en (2, 2) donne quatre
     * blocs de 2×2.
     *
     *
     * @param row ligne de la cellule à fractionner (indice VUE)
     * @param col colonne de la cellule à fractionner (indice VUE)
     * @param targetRows nombre de lignes dans le fractionnement
     * @param targetCols nombre de colonnes dans le fractionnement
     * @return false si la cellule n'est pas fusionnée ou si la fusion n'est pas
     * divisible exactement
     */
    public boolean splitCell(int row, int col, int targetRows, int targetCols) {
        boolean success = splitModelCell(toModelRow(row), toModelColumn(col), targetRows, targetCols);
        refreshUI();
        return success;

    }

    /**
     * Coupe le tableau en deux à partir de la ligne donnée.Les lignes [0,
     * atRow-1] restent dans ce tableau. Les lignes [atRow, fin] sont retournées
     * dans un nouveau HTable indépendant.
     *
     * @param atRow index de la première ligne du second tableau
     * @return un nouveau HTable contenant les lignes détachées
     */
    public HTable splitTable(int atRow) {
        if (atRow <= 0 || atRow >= getRowCount()) {
            return null;
        }

        // La coupure se fait dans le MODÈLE : les lignes masquées suivent leur moitié
        int modelAtRow = toModelRow(atRow);
        int modelRows = getModel().getRowCount();

        int cols = getColumnCount();
        Object[] colNames = new Object[cols];
        for (int c = 0; c < cols; c++) {
            colNames[c] = getColumnName(c);
        }

        // Copier les lignes qui vont dans le nouveau tableau
        int newRowCount = modelRows - modelAtRow;
        Object[][] newData = new Object[newRowCount][cols];
        for (int r = 0; r < newRowCount; r++) {
            for (int c = 0; c < cols; c++) {
                newData[r][c] = getModel().getValueAt(modelAtRow + r, c);
            }
        }

        // Supprimer ces lignes du tableau courant (de bas en haut)
        for (int r = modelRows - 1; r >= modelAtRow; r--) {
            removeRowFromModel(r);
        }

        HTable newTable = new HTable(newData, colNames);
        newTable.setTableStyle(this.tableStyle);
        refreshUI();
        return newTable;
    }

    /**
     * Fusion en coordonnées MODÈLE. Les valeurs « avant fusion » sont confiées
     * à la structure (qui les rend au défusionnement) ; le TableModel reçoit le
     * texte concaténé dans la cellule principale, null ailleurs.
     */
    private boolean mergeModelRange(int mr1, int mc1, int mr2, int mc2) {
        int rowStart = Math.min(mr1, mr2), rowEnd = Math.max(mr1, mr2);
        int colStart = Math.min(mc1, mc2), colEnd = Math.max(mc1, mc2);
        TableModel m = getModel();
        if (rowStart < 0 || colStart < 0 || rowEnd >= m.getRowCount() || colEnd >= m.getColumnCount()) {
            return false;
        }
        if (rowStart == rowEnd && colStart == colEnd) {
            return false;
        }
        if (!structureModel.canMerge(rowStart, colStart, rowEnd, colEnd)) {
            return false;
        }

        adjustingStructure = true;
        try {
            // Les fusions entièrement contenues dans la zone vont être
            // dissoutes : on leur fait d'abord rendre leurs valeurs d'origine.
            for (MergeRegion inner : structureModel.getMergeRegions()) {
                if (inner.isInside(rowStart, colStart, rowEnd, colEnd)) {
                    restoreRegionValues(inner);
                }
            }

            int rSpan = rowEnd - rowStart + 1;
            int cSpan = colEnd - colStart + 1;
            Object[][] original = new Object[rSpan][cSpan];
            StringBuilder merged = new StringBuilder();
            for (int r = rowStart; r <= rowEnd; r++) {
                for (int c = colStart; c <= colEnd; c++) {
                    Object val = m.getValueAt(r, c);
                    original[r - rowStart][c - colStart] = val;
                    if (val != null && !val.toString().trim().isEmpty()) {
                        if (!merged.isEmpty()) {
                            merged.append(" ");
                        }
                        merged.append(val.toString().trim());
                    }
                }
            }

            structureModel.merge(rowStart, colStart, rowEnd, colEnd, original);

            m.setValueAt(!merged.isEmpty() ? merged.toString() : null, rowStart, colStart);
            for (int r = rowStart; r <= rowEnd; r++) {
                for (int c = colStart; c <= colEnd; c++) {
                    if (r != rowStart || c != colStart) {
                        m.setValueAt(null, r, c);
                    }
                }
            }
        } finally {
            adjustingStructure = false;
        }
        return true;
    }

    private void restoreRegionValues(MergeRegion region) {
        Object[][] values = region.getOriginalValues();
        TableModel m = getModel();
        for (int dr = 0; dr < region.rowSpan; dr++) {
            for (int dc = 0; dc < region.colSpan; dc++) {
                int r = region.originRow + dr;
                int c = region.originCol + dc;
                if (r < m.getRowCount() && c < m.getColumnCount()) {
                    m.setValueAt(values[dr][dc], r, c);
                }
            }
        }
    }

    /**
     * Après la suppression des lignes (ou colonnes) first..last, rend leurs
     * valeurs aux cellules survivantes des fusions dissoutes par cette
     * suppression, à leur nouvelle position.
     */
    private void restoreSurvivingValues(List<MergeRegion> dissolved, boolean rows, int first, int last) {
        int removed = last - first + 1;
        TableModel m = getModel();
        for (MergeRegion region : dissolved) {
            Object[][] values = region.getOriginalValues();
            for (int dr = 0; dr < region.rowSpan; dr++) {
                for (int dc = 0; dc < region.colSpan; dc++) {
                    int r = region.originRow + dr;
                    int c = region.originCol + dc;
                    if (rows) {
                        if (r >= first && r <= last) {
                            continue;
                        }
                        r = shiftIndex(r, last, removed);
                    } else {
                        if (c >= first && c <= last) {
                            continue;
                        }
                        c = shiftIndex(c, last, removed);
                    }
                    if (r < m.getRowCount() && c < m.getColumnCount()) {
                        m.setValueAt(values[dr][dc], r, c);
                    }
                }
            }
        }
    }

    private static int shiftIndex(int index, int lastRemoved, int removedCount) {
        return index > lastRemoved ? index - removedCount : index;
    }

    private boolean splitModelCell(int modelRow, int modelCol, int targetRows, int targetCols) {
        if (modelRow < 0 || modelCol < 0 || targetRows < 1 || targetCols < 1) {
            return false;
        }
        MergeRegion region = structureModel.getMergeAt(modelRow, modelCol);
        if (region == null) {
            return false;
        }
        if (region.rowSpan % targetRows != 0 || region.colSpan % targetCols != 0) {
            return false;
        }

        int r = region.originRow, c = region.originCol;
        int blockR = region.rowSpan / targetRows;
        int blockC = region.colSpan / targetCols;

        unmergeRegion(region);

        if (blockR > 1 || blockC > 1) {
            for (int dr = 0; dr < targetRows; dr++) {
                for (int dc = 0; dc < targetCols; dc++) {
                    int startR = r + dr * blockR;
                    int startC = c + dc * blockC;
                    mergeModelRange(startR, startC, startR + blockR - 1, startC + blockC - 1);
                }
            }
        }
        return true;
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 11. SUBDIVISION ET CELLULES INTERNES
    //    Sous-cellules : création, focus, édition, valeurs.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Editeur de sous cellule.
     */
    private final JTextField internalEditor = new JTextField();

    //on stock la cellule qui subit l'opération
    private InternalCellHit focusedInternalCell, hoveredInternalCell,
            selectedInternalCell, editingInternalCell;

    /**
     * Coupe en deux la sous-cellule focusée, ou la cellule (row, col) (indices
     * VUE) si aucune sous-cellule n'est focusée.
     */
    public void splitCellLocally(int row, int col, int splitType, float dividerRatio) {
        if (hasInternalFocus()) {
            InternalCellHit hit = focusedInternalCell;
            subdivideNode(hit.row, hit.col, hit.path, splitType, dividerRatio);
            refreshUI();
            return;
        }
        int modelRow = toModelRow(row);
        int modelCol = toModelColumn(col);
        requireModelCell(modelRow, modelCol);
        // Une cellule déjà subdivisée ne se re-subdivise pas depuis la cellule
        // entière : il faut viser l'une de ses sous-cellules.
        if (!structureModel.getCellNode(modelRow, modelCol).isLeaf()) {
            return;
        }
        subdivideNode(modelRow, modelCol, SubCellPath.ROOT, splitType, dividerRatio);
        refreshUI();
    }

    /**
     * Subdivise la cellule focusée ou la cellule (row, col) en une grille de
     * nbRows × nbCols sous-cellules.

     * Si une sous-cellule interne est focusée, la subdivision s'applique sur
     * elle. Sinon, elle s'applique sur la cellule aux coordonnées données.
     *
     * @param row ligne de la cellule cible (indice VUE)
     * @param col colonne de la cellule cible (indice VUE)
     * @param nbRows nombre de lignes dans la grille
     * @param nbCols nombre de colonnes dans la grille
     */
    public void splitCellGrid(int row, int col, int nbRows, int nbCols) {
        if (nbRows < 1 || nbCols < 1) {
            return;
        }
        if (hasInternalFocus()) {
            InternalCellHit hit = focusedInternalCell;
            subdivideNodeAsGrid(hit.row, hit.col, hit.path, nbRows, nbCols);
            refreshUI();
            return;
        }
        int modelRow = toModelRow(row);
        int modelCol = toModelColumn(col);
        requireModelCell(modelRow, modelCol);
        subdivideNodeAsGrid(modelRow, modelCol, SubCellPath.ROOT, nbRows, nbCols);
        refreshUI();
    }

    /**
     * Supprime la subdivision de la cellule (row, col) (indices VUE) : elle
     * redevient une cellule simple dont le texte est la concaténation des
     * sous-cellules.
     */
    public void removeInternalGrid(int row, int col) {
        int modelRow = toModelRow(row);
        int modelCol = toModelColumn(col);
        requireModelCell(modelRow, modelCol);
        removeSubdivision(modelRow, modelCol, SubCellPath.ROOT);
        refreshUI();
    }

    public void removeInternalGridFromFocused() {
        if (hasInternalFocus()) {
            InternalCellHit hit = focusedInternalCell;
            removeSubdivision(hit.row, hit.col, hit.path);
            setFocusedInternalCell(null);
            setSelectedInternalCell(null);
            refreshUI();
            return;
        }

        // Pas de sous-cellule focusée — gomme sur la cellule globale
        int row = getFocusedRow();
        int col = getFocusedColumn();
        if (row >= 0 && col >= 0) {
            removeInternalGrid(row, col);
        }
    }

    /**
     * Replie la subdivision du noeud désigné (coordonnées MODÈLE). Sans effet
     * si le noeud n'est pas subdivisé. Point d'entrée unique de ce repli pour
     * les gestionnaires (gomme, menu) comme pour HTableStructureIntegrity.
     */
    public void removeSubdivision(int modelRow, int modelCol, SubCellPath path) {
        CellNode node = nodeOf(modelRow, modelCol, path);
        if (node == null || node.isLeaf()) {
            return;
        }
        Object folded = structureModel.removeSubdivision(modelRow, modelCol, path);
        if (path.isRoot()) {
            // Le texte de la cellule entière appartient au TableModel
            writeTextIfDifferent(modelRow, modelCol, folded);
            refreshMergeOriginalText(modelRow, modelCol, folded);
        } else {
            syncSubdividedValue(modelRow, modelCol);
        }
    }

    public void setFocusedInternalCell(InternalCellHit hit) {
        this.focusedInternalCell = hit;
        repaint();
    }

    public InternalCellHit getFocusedInternalCell() {
        return focusedInternalCell;
    }

    public InternalCellHit getHoveredInternalCell() {
        return hoveredInternalCell;
    }

    public void setHoveredInternalCell(InternalCellHit hoveredInternalCell) {
        this.hoveredInternalCell = hoveredInternalCell;
        repaint();
    }

    public InternalCellHit getSelectedInternalCell() {
        return selectedInternalCell;
    }

    public void setSelectedInternalCell(
            InternalCellHit selectedInternalCell
    ) {

        this.selectedInternalCell = selectedInternalCell;
        repaint();
    }

    public InternalCellHit getEditingInternalCell() {
        return editingInternalCell;
    }

    /**
     * Ouvre l'éditeur flottant sur une feuille (sous-cellule, ou cellule non
     * subdivisée).
     */
    public void startInternalEdit(InternalCellHit hit) {
        if (hit == null) {
            return;
        }
        CellNode node = nodeOf(hit);
        Rectangle r = TableGeometry.boundsOf(this, hit);
        if (node == null || r == null || !node.isLeaf()) {
            return;
        }

        editingInternalCell = hit;

        internalEditor.setBounds(r.x + 1, r.y + 1, r.width - 2, r.height - 2);

        Object value = getInternalCellValue(hit);

        internalEditor.setText(value != null ? value.toString() : "");
        beginAutoComplete(internalEditor, hit.row, hit.col); // portée de la cellule parente

        internalEditor.setVisible(true);

        internalEditor.requestFocus();

        internalEditor.selectAll();
    }

    /**
     * Valide l'éditeur flottant : le texte saisi passe à la sous-cellule (ou à
     * la cellule du TableModel si elle n'est pas subdivisée).
     */
    public void stopInternalEdit() {
        // On libère l'état AVANT de masquer l'éditeur : masquer déclenche un
        // focusLost, qui rappelle cette méthode.
        InternalCellHit hit = editingInternalCell;
        editingInternalCell = null;
        endAutoComplete(internalEditor);

        if (hit != null) {
            setInternalCellValue(hit, internalEditor.getText());
        }

        internalEditor.setVisible(false);

        repaint();

    }

    /**
     * Valeur de la feuille désignée par hit : celle du TableModel pour une
     * cellule non subdivisée, celle du noeud pour une sous-cellule. null si hit
     * ne désigne plus une feuille.
     */
    public Object getInternalCellValue(InternalCellHit hit) {
        CellNode node = nodeOf(hit);
        if (node == null || !node.isLeaf()) {
            return null;
        }
        return hit.isSubCell() ? node.getValue() : getModel().getValueAt(hit.row, hit.col);
    }

    /**
     * Écrit la valeur de la feuille désignée par hit (TableModel pour une
     * cellule non subdivisée, noeud pour une sous-cellule) et garde le
     * TableModel cohérent. Sans effet si hit ne désigne plus une feuille.
     */
    public void setInternalCellValue(InternalCellHit hit, Object value) {
        CellNode node = nodeOf(hit);
        if (node == null || !node.isLeaf()) {
            return;
        }
        if (hit.isSubCell()) {
            structureModel.setSubCellValue(hit.row, hit.col, hit.path, value);
            syncSubdividedValue(hit.row, hit.col);
        } else {
            getModel().setValueAt(value, hit.row, hit.col);
        }
        repaint();
    }

    /**
     * Vrai si une sous-cellule interne est actuellement focusée. Utilisé par
     * toutes les méthodes de formatage pour router l'action vers la bonne
     * cible.
     */
    public boolean hasInternalFocus() {
        return focusedInternalCell != null && focusedInternalCell.isSubCell();
    }

    private void subdivideNode(int modelRow, int modelCol, SubCellPath path,
                               int splitType, float dividerRatio) {
        CellNode target = nodeOf(modelRow, modelCol, path);
        if (target == null) {
            return;
        }
        // Le contenu actuel passe dans la première moitié. Pour la cellule
        // entière, il vit dans le TableModel ; pour une sous-cellule, dans le
        // noeud lui-même.
        Object firstValue = null;
        if (target.isLeaf()) {
            firstValue = path.isRoot() ? getModel().getValueAt(modelRow, modelCol) : target.getValue();
        }
        structureModel.subdivide(modelRow, modelCol, path, splitType, dividerRatio, firstValue);
        syncSubdividedValue(modelRow, modelCol);
    }

    private void subdivideNodeAsGrid(int modelRow, int modelCol, SubCellPath path,
                                     int nbRows, int nbCols) {
        CellNode target = nodeOf(modelRow, modelCol, path);
        if (target == null) {
            return;
        }
        Object value;
        if (!target.isLeaf()) {
            value = target.collectText();
        } else {
            value = path.isRoot() ? getModel().getValueAt(modelRow, modelCol) : target.getValue();
        }
        structureModel.subdivideGrid(modelRow, modelCol, path, nbRows, nbCols, value);
        syncSubdividedValue(modelRow, modelCol);
    }

    /**
     * Si (row, col) est l'origine d'une fusion, la valeur « avant fusion » de
     * l'origine devient le texte replié : un défusionnement ultérieur doit
     * rendre le texte que l'utilisateur voit, pas celui d'avant la subdivision.
     */
    private void refreshMergeOriginalText(int modelRow, int modelCol, Object text) {
        MergeRegion region = structureModel.getMergeAt(modelRow, modelCol);
        if (region == null || region.originRow != modelRow || region.originCol != modelCol) {
            return;
        }
        Object[][] values = region.getOriginalValues();
        values[0][0] = text;
        structureModel.unmerge(region.originRow, region.originCol);
        structureModel.merge(region.originRow, region.originCol,
                region.lastRow(), region.lastCol(), values);
    }

    /**
     * Noeud désigné par (modelRow, modelCol, path), ou null si le chemin ne
     * correspond plus à la structure.
     */
    private CellNode nodeOf(int modelRow, int modelCol, SubCellPath path) {
        return path.resolve(structureModel.getCellNode(modelRow, modelCol));
    }

    private CellNode nodeOf(InternalCellHit hit) {
        return hit == null ? null : nodeOf(hit.row, hit.col, hit.path);
    }

    /**
     * Garde le TableModel cohérent avec une cellule subdivisée : il contient la
     * concaténation des textes de ses sous-cellules (c'est ce que voient le
     * tri, la copie, les formules). N'écrit que si le texte diffère, pour ne
     * pas écraser inutilement une valeur typée (Integer, Date...).
     */
    private void syncSubdividedValue(int modelRow, int modelCol) {
        CellNode root = structureModel.getCellNode(modelRow, modelCol);
        if (root.isLeaf()) {
            return;
        }
        writeTextIfDifferent(modelRow, modelCol, root.collectText());
    }

    private void writeTextIfDifferent(int modelRow, int modelCol, Object text) {
        Object current = getModel().getValueAt(modelRow, modelCol);
        String currentText = current == null ? null : current.toString().trim();
        if (currentText != null && currentText.isEmpty()) {
            currentText = null;
        }
        String newText = text == null ? null : text.toString().trim();
        if (newText != null && newText.isEmpty()) {
            newText = null;
        }
        if (!Objects.equals(currentText, newText)) {
            getModel().setValueAt(text, modelRow, modelCol);
        }
    }

    /**
     * Style du noeud désigné par hit, ou null si hit ne correspond plus à la
     * structure.
     */
    private CellStyle styleOf(InternalCellHit hit) {
        try {
            return structureModel.getCellStyle(hit.row, hit.col, hit.path);
        } catch (IllegalArgumentException stale) {
            return null;
        }
    }

    /**
     * Abandonne les sous-cellules survolée/focusée/sélectionnée/en cours
     * d'édition : leurs adresses ne signifient plus rien après un décalage ou
     * une réinitialisation de la structure.
     */
    private void clearInternalCellStates() {
        focusedInternalCell = null;
        hoveredInternalCell = null;
        selectedInternalCell = null;
        editingInternalCell = null;
        if (internalEditor != null && internalEditor.isVisible()) {
            internalEditor.setVisible(false);
        }
    }

    /**
     * Abandonne uniquement celles qui ne désignent plus aucun noeud.
     */
    private void pruneStaleInternalCells() {
        if (isStale(focusedInternalCell)) {
            focusedInternalCell = null;
        }
        if (isStale(hoveredInternalCell)) {
            hoveredInternalCell = null;
        }
        if (isStale(selectedInternalCell)) {
            selectedInternalCell = null;
        }
        if (isStale(editingInternalCell)) {
            editingInternalCell = null;
            if (internalEditor != null) {
                internalEditor.setVisible(false);
            }
        }
    }

    private boolean isStale(InternalCellHit hit) {
        if (hit == null) {
            return false;
        }
        try {
            return TableGeometry.boundsOf(this, hit) == null;
        } catch (RuntimeException outOfRange) {
            return true;
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 12. ÉDITION ET COMPLÉTION AUTOMATIQUE
    //    Éditeurs de cellule et d'en-tête, suggestions.
    // ═══════════════════════════════════════════════════════════════════════════

    private boolean editingCell = false;

    /**
     * Éditeur flottant pour le renommage des colonnes. Positionné sur la
     * cellule d'en-tête au double-clic.
     */
    private final JTextField headerEditor = new JTextField();

    private int editingColumnIndex = -1;

    // Complétion automatique des éditeurs texte (active partout pour l'instant)
    private boolean autoCompleteEnabled = true;

    private SuggestionScope suggestionScope = SuggestionScope.BOTH;

    public void setEditing(boolean editing) {
        this.editingCell = editing;
        refreshUI();
    }

    public boolean isEditingCell() {
        return editingCell;
    }

    @Override
    public boolean isCellEditable(int row, int col) {
        // Les cellules absorbées ne sont pas éditables directement par JTable
        if (structureModel != null) {
            int modelRow = toModelRow(row);
            int modelCol = toModelColumn(col);
            if (modelRow >= 0 && modelCol >= 0 && structureModel.isAbsorbed(modelRow, modelCol)) {
                return false;
            }
        }
        return super.isCellEditable(row, col);
    }

    /**
     * Démarre l'édition du nom de la colonne à l'index donné. Positionne le
     * JTextField sur la cellule d'en-tête et lui donne le focus.
     *
     * @param colIndex index de la colonne à renommer
     */
    public void startHeaderEdit(int colIndex) {
        if (colIndex < 0 || colIndex >= getColumnCount()) {
            return;
        }

        JTableHeader header = getTableHeader();
        if (header == null) {
            return;
        }

        // S'assurer que l'éditeur est bien sur le header
        if (headerEditor.getParent() != header) {
            header.setLayout(null);
            header.add(headerEditor);
        }

        editingColumnIndex = colIndex;

        // Rectangle de la cellule d'en-tête ciblée
        Rectangle rect = header.getHeaderRect(colIndex);

        // Positionner le JTextField exactement sur la cellule
        headerEditor.setBounds(
                rect.x + 2,
                rect.y + 2,
                rect.width - 4,
                rect.height - 4
        );

        // Pré-remplir avec le nom actuel
        headerEditor.setText(getColumnName(colIndex));
        headerEditor.setVisible(true);
        headerEditor.requestFocus();
        headerEditor.selectAll();

        header.repaint();
    }

    /**
     * Valide et applique le nouveau nom de colonne. Cache l'éditeur et met à
     * jour le TableColumnModel.
     */
    public void stopHeaderEdit() {
        if (editingColumnIndex < 0) {
            return;
        }

        String newName = headerEditor.getText().trim();

        // Appliquer le nouveau nom si non vide
        if (!newName.isEmpty() && editingColumnIndex < getColumnCount()) {
            getColumnModel()
                    .getColumn(editingColumnIndex)
                    .setHeaderValue(newName);
        }

        headerEditor.setVisible(false);
        editingColumnIndex = -1;

        // Rafraîchir l'en-tête
        JTableHeader header = getTableHeader();
        if (header != null) {
            header.repaint();
        }
    }

    /** Active ou désactive la complétion sur tout le tableau. */
    public void setAutoCompleteEnabled(boolean enabled) {
        this.autoCompleteEnabled = enabled;
    }

    public boolean isAutoCompleteEnabled() {
        return autoCompleteEnabled;
    }

    /** Choisit d'où viennent les suggestions : colonne, ligne ou les deux. */
    public void setSuggestionScope(SuggestionScope scope) {
        this.suggestionScope = Objects.requireNonNull(scope);
    }

    public SuggestionScope getSuggestionScope() {
        return suggestionScope;
    }

    /**
     * Branche la complétion sur un champ d'édition de la cellule modèle
     * (modelRow, modelCol). Public car appelé aussi par HBasicTableUI.
     */
    public void beginAutoComplete(JTextComponent field, int modelRow, int modelCol) {
        if (!autoCompleteEnabled || modelRow < 0 || modelCol < 0) {
            return;
        }
        AutoComplete.install(field).begin(() -> collectSuggestions(modelRow, modelCol));
    }

    /** Termine la session de complétion de ce champ (sans effet s'il n'en a pas). */
    public void endAutoComplete(JTextComponent field) {
        AutoComplete completer = AutoComplete.of(field);
        if (completer != null) {
            completer.end();
        }
    }

    /** Branche la complétion dès qu'un éditeur texte est préparé. */
    @Override
    public Component prepareEditor(TableCellEditor editor, int row, int column) {
        Component comp = super.prepareEditor(editor, row, column);
        if (comp instanceof JTextComponent field) {
            beginAutoComplete(field, toModelRow(row), toModelColumn(column));
        }
        return comp;
    }

    /** Referme la session de complétion avec l'éditeur. */
    @Override
    public void removeEditor() {
        if (getEditorComponent() instanceof JTextComponent field) {
            endAutoComplete(field);
        }
        super.removeEditor();
    }

    /**
     * Textes candidats pour la cellule modèle (modelRow, modelCol). Pour une
     * fusion, la portée couvre toutes les lignes et colonnes qu'elle touche.
     */
    private Collection<String> collectSuggestions(int modelRow, int modelCol) {
        MergeRegion region = getStructureModel().getMergeAt(modelRow, modelCol);
        int firstRow = region != null ? region.originRow : modelRow;
        int lastRow = region != null ? region.lastRow() : modelRow;
        int firstCol = region != null ? region.originCol : modelCol;
        int lastCol = region != null ? region.lastCol() : modelCol;

        int rows = getModel().getRowCount();
        int cols = getModel().getColumnCount();
        Set<String> out = new LinkedHashSet<>();

        if (suggestionScope != SuggestionScope.ROW) {
            for (int c = firstCol; c <= lastCol; c++) {
                for (int r = 0; r < rows; r++) {
                    collectCellTexts(r, c, out);
                }
            }
        }
        if (suggestionScope != SuggestionScope.COLUMN) {
            for (int r = firstRow; r <= lastRow; r++) {
                for (int c = 0; c < cols; c++) {
                    collectCellTexts(r, c, out);
                }
            }
        }
        return out;
    }

    /** Ajoute les textes d'une cellule (ses feuilles si elle est subdivisée). */
    private void collectCellTexts(int row, int col, Set<String> out) {
        if (getStructureModel().isAbsorbed(row, col)) {
            return; // case absorbée par une fusion : sa valeur n'est plus affichée
        }
        CellNode root = getStructureModel().getCellNode(row, col);
        if (root.isLeaf()) {
            addSuggestion(getModel().getValueAt(row, col), out);
        } else {
            collectLeafTexts(root, out);
        }
    }

    /** Parcourt l'arbre de subdivision et collecte la valeur de chaque feuille. */
    private void collectLeafTexts(CellNode node, Set<String> out) {
        if (node.isLeaf()) {
            addSuggestion(node.getValue(), out);
            return;
        }
        collectLeafTexts(node.getFirst(), out);
        collectLeafTexts(node.getSecond(), out);
    }

    /** Retient une valeur comme suggestion (on écarte le vide, les icônes et les booléens). */
    private void addSuggestion(Object value, Set<String> out) {
        if (value == null || value instanceof Icon || value instanceof Boolean) {
            return;
        }
        String text = value.toString().trim();
        if (!text.isEmpty()) {
            out.add(text);
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 13. TRI ET FILTRES
    // ═══════════════════════════════════════════════════════════════════════════

    /** Filtres de colonnes ; lu par le RowFilter posé sur le sorter. */
    private final TableFilterModel filterModel = new TableFilterModel();

    {
        filterModel.addChangeListener(e -> applyFilters());
    }

    /**
     * Comparateurs de tri enregistrés par le développeur, indexés par classe de
     * valeur (voir {@link #setDefaultComparator}). Consultés avant le comparateur
     * intégré {@link ColumnComparators#DEFAULT}.
     * <p>
     * Stockés dans HTable et non dans le TableRowSorter, car le sorter est recréé
     * à chaque tri : un comparateur posé dessus serait perdu.
     */
    private final Map<Class<?>, Comparator<?>> defaultComparators = new HashMap<>();

    private boolean sortingEnabled = true;

    // Entonnoir de filtre dans l'en-tête — désactivé par défaut
    private boolean filteringEnabled = false;

    // Lignes de fin (totaux, moyennes…) que les filtres ne masquent jamais
    private int filterFooterRows = 0;

    //Tri par couleur de cellule activée
    private boolean colorSortEnabled;

    //Couleur de référence pour le tri par couleur de cellule
    private ColorSortReference colorSortReference;

    /**
     * Trie le tableau selon une colonne, dans l'ordre croissant ou décroissant.

     * On utilise TableRowSorter pour ne pas perturber les données du modèle. Le
     * tri est visuel — les données sous-jacentes restent dans leur ordre
     * d'insertion.
     *
     * @param col colonne de tri (0-indexée)
     * @param order SortOrder.ASCENDING ou SortOrder.DESCENDING
     */
    public void sortByColumn(int col, SortOrder order) {
        if (col < 0 || col >= getColumnCount()) {
            return;
        }
        TableRowSorter<TableModel> sorter;
        if (colorSortEnabled) {
            ColorSortReference reference = colorSortReference;
            if (reference == null || reference.modelColumn() != col) {
                onColorSortWithoutReference(col);
                return;
            }
            sorter = newNonClickableSorter(getModel(), reference);
        } else {
            sorter = newNonClickableSorter(getModel());
        }
        setRowSorter(sorter);
        List<RowSorter.SortKey> keys = new ArrayList<>();
        keys.add(new RowSorter.SortKey(col, order));
        sorter.setSortKeys(keys);
        sorter.sort();
    }

    /**
     * Trie selon plusieurs colonnes en cascade. La première colonne est le
     * critère principal, la suivante sert de départage, etc.
     *
     * @param cols colonnes de tri, dans l'ordre de priorité
     * @param orders ordre de tri pour chaque colonne
     */
    public void sortByColumns(int[] cols, SortOrder[] orders) {
        if (cols == null || orders == null || cols.length != orders.length) {
            return;
        }
        TableRowSorter<TableModel> sorter = newNonClickableSorter(getModel());
        setRowSorter(sorter);
        List<RowSorter.SortKey> keys = new ArrayList<>();
        for (int i = 0; i < cols.length; i++) {
            if (cols[i] >= 0 && cols[i] < getColumnCount()) {
                keys.add(new RowSorter.SortKey(cols[i], orders[i]));
            }
        }
        sorter.setSortKeys(keys);
        sorter.sort();
    }

    /**
     * Retire tout tri actif et revient à l'ordre naturel des données.
     */
    public void clearSort() {
        // Sous filtre, un sorter sans clé de tri reste nécessaire pour masquer les lignes
        setRowSorter(filterModel.isActive() ? newNonClickableSorter(getModel()) : null);
    }

    /** Filtres de ce tableau, indexés par colonne MODÈLE. */
    public TableFilterModel getFilterModel() {
        return filterModel;
    }

    /** Valeurs à proposer dans le filtre de la colonne VUE donnée. */
    public Set<String> getFilterValues(int viewCol) {
        return filterModel.distinctValues(toModelColumn(viewCol), getModel(), structureModel,
                filterFooterRows);
    }

    /** (Ré)évalue les filtres sur les données actuelles et met l'affichage à jour. */
    public void applyFilters() {
        if (isEditing() && !getCellEditor().stopCellEditing()) {
            getCellEditor().cancelCellEditing();
        }
        // Sélection et focus sont en indices VUE : ils n'ont plus de sens
        cellSelectionModel.clearSelection();
        focusedRow = -1;
        hoveredRow = -1;
        clearInternalCellStates();
        filterModel.apply(getModel(), structureModel, filterFooterRows);
        if (getRowSorter() instanceof DefaultRowSorter<?, ?> sorter) {
            sorter.sort();
        } else if (filterModel.isActive()) {
            setRowSorter(newNonClickableSorter(getModel()));
        }
        refreshUI();
        refreshHeader();
    }

    /**
     * Après chaque tri, défait les fusions dont les lignes ne sont plus
     * adjacentes.
     */
    @Override
    public void setRowSorter(RowSorter<? extends TableModel> sorter) {
        // JTable oublie les hauteurs en changeant de sorter : on les relève toutes
        // (filtre retiré de l'ancien, pour voir aussi les lignes masquées)
        int[] heights = null;
        if (filterModel != null && getRowSorter() != sorter) {
            if (getRowSorter() instanceof DefaultRowSorter<?, ?> old) {
                old.setRowFilter(null);
            }
            heights = modelRowHeights();
        }
        super.setRowSorter(sorter);
        if (heights != null) {
            restoreModelRowHeights(heights);
            installRowFilter(sorter);
        }
        if (sorter != null) {
            sorter.addRowSorterListener(e -> {
                if (e.getType() == RowSorterEvent.Type.SORT_ORDER_CHANGED) {
                    TableStructureIntegrity.invalidateAllMergesOnSort(this);
                    cellSelectionModel.clearSelection();
                    refreshUI();
                }
            });
        }
    }

    /**
     * Necessaire pour utiliser notre newNonClickableSorter(model) qui bloque le
     * tri natif
     *
     * @param autoCreateRowSorter
     */
    @Override
    public void setAutoCreateRowSorter(boolean autoCreateRowSorter) {
        setSortingEnabled(autoCreateRowSorter);
    }

    @Override
    public boolean getAutoCreateRowSorter() {
        return isSortingEnabled();
    }

    /**
     * Active ou désactive le tri par couleur de fond. Une fois actif, l'utilisateur
     * clique sur une cellule : sa couleur de fond devient la référence. Un clic sur
     * l'icône de tri de la colonne de cette cellule place ensuite en haut
     * (croissant) ou en bas (décroissant) les cellules de cette couleur, les autres
     * gardant leur ordre. Changer ce réglage efface le tri en cours et la référence.
     * <p>
     * Ne concerne que {@link #sortByColumn} ; le tri sur plusieurs colonnes
     * ({@link #sortByColumns}) reste un tri sur les valeurs.
     */
    public void setColorSortEnabled(boolean enabled) {
        if (colorSortEnabled == enabled) {
            return;
        }
        colorSortEnabled = enabled;
        colorSortReference = null;
        clearSort();
        firePropertyChange("colorSortEnabled", !enabled, enabled);
    }

    public boolean isColorSortEnabled() {
        return colorSortEnabled;
    }

    /**
     * Associe un comparateur de tri à un type de valeur, comme
     * {@link #setDefaultRenderer} le fait pour le rendu et
     * {@link #setDefaultEditor} pour l'édition.
     * <p>
     * Le comparateur s'applique aux colonnes dont la classe (déclarée par
     * {@link #setColumnClass} ou inférée de la première valeur non nulle) est
     * {@code type} ou l'une de ses sous-classes. Il reçoit les valeurs brutes de
     * la colonne, jamais leur représentation texte, et jamais {@code null} : les
     * {@code null} sont placés par le sorter (premiers en tri croissant).
     * <p>
     * Le changement prend effet au prochain tri, pas sur un tri déjà affiché.
     *
     * @param type classe des valeurs concernées (par exemple un type métier)
     * @param comparator comparateur à utiliser ; {@code null} retire
     *        l'association et rétablit le comparateur intégré
     */
    public void setDefaultComparator(Class<?> type, Comparator<?> comparator) {
        if (comparator == null) {
            defaultComparators.remove(type);
        } else {
            defaultComparators.put(type, comparator);
        }
    }

    /**
     * Active ou désactive NOTRE fonctionnalité de tri (icône d'en-tête +
     * cycleSort) — à ne pas confondre avec setAutoCreateRowSorter() ci-dessus,
     * qui concerne le raccourci natif de JTable, bloqué en permanence pour une
     * tout autre raison. Celle-ci, au contraire, est un vrai interrupteur : un
     * développeur qui ne veut aucun tri sur son tableau l'utilise. Désactiver
     * efface aussi un tri déjà en cours.
     */
    public void setSortingEnabled(boolean sortingEnabled) {
        this.sortingEnabled = sortingEnabled;
        if (!sortingEnabled) {
            clearSort();
        }
        repaint();
    }

    public boolean isSortingEnabled() {
        return sortingEnabled;
    }

    /** Affiche ou retire le filtre dans l'en-tête ; le désactiver retire les filtres. */
    public void setFilteringEnabled(boolean filteringEnabled) {
        this.filteringEnabled = filteringEnabled;
        if (!filteringEnabled) {
            filterModel.clear();
        }
        refreshHeader();
    }

    /** Vrai si l'en-tête propose le filtre. */
    public boolean isFilteringEnabled() {
        return filteringEnabled;
    }

    /** Déclare les dernières lignes comme lignes de synthèse, jamais filtrées. */
    public void setFilterFooterRows(int count) {
        this.filterFooterRows = Math.max(0, count);
        if (filterModel.isActive()) {
            applyFilters();
        }
    }

    /** Nombre de lignes de fin exclues du filtrage. */
    public int getFilterFooterRows() {
        return filterFooterRows;
    }

    /** Ouvre la popup de filtre de la colonne VUE donnée. */
    public void showFilterPopup(int viewCol) {
        if (viewCol < 0 || viewCol >= getColumnCount()) {
            return;
        }
        new FilterPopup(this, viewCol).show();
    }

    //Etat de tri d'une colonne
    public SortOrder getViewColumnSortOrder(int viewCol) {
        RowSorter<? extends TableModel> sorter = getRowSorter();
        if (sorter == null) {
            return SortOrder.UNSORTED;
        }
        int modelCol = toModelColumn(viewCol);
        for (RowSorter.SortKey key : sorter.getSortKeys()) {
            if (key.getColumn() == modelCol) {
                return key.getSortOrder();
            }
        }
        return SortOrder.UNSORTED;
    }

    /**
     * Appelé quand un tri par couleur est demandé sans cellule de référence valide :
     * aucune cellule cliquée depuis l'activation, ou cellule d'une autre colonne.
     * Ne fait rien par défaut ; à redéfinir pour informer l'utilisateur.
     *
     * @param modelColumn colonne MODÈLE dont le tri a été demandé
     */
    protected void onColorSortWithoutReference(int modelColumn) {
    }

    /** Branche le filtre sur un sorter : il ne fait que consulter l'instantané du modèle de filtre. */
    private void installRowFilter(RowSorter<? extends TableModel> sorter) {
        if (sorter instanceof DefaultRowSorter<?, ?> target) {
            installRowFilterOn(target);
        }
    }

    /** Capture le type générique du sorter pour lui poser le RowFilter. */
    private <M> void installRowFilterOn(DefaultRowSorter<M, ?> sorter) {
        sorter.setRowFilter(new RowFilter<M, Object>() {
            @Override
            public boolean include(Entry<? extends M, ?> entry) {
                return !filterModel.isRowHidden((Integer) entry.getIdentifier());
            }
        });
    }

    /** Hauteurs des lignes affichées, rangées par indice MODÈLE (0 = inconnue). */
    private int[] modelRowHeights() {
        int[] heights = new int[getModel().getRowCount()];
        for (int v = 0; v < getRowCount(); v++) {
            int m = convertRowIndexToModel(v);
            if (m < heights.length) {
                heights[m] = getRowHeight(v);
            }
        }
        return heights;
    }

    /** Repose les hauteurs relevées par modelRowHeights(), avant tout filtrage. */
    private void restoreModelRowHeights(int[] heights) {
        for (int v = 0; v < getRowCount(); v++) {
            int m = convertRowIndexToModel(v);
            if (m < heights.length && heights[m] > 0 && getRowHeight(v) != heights[m]) {
                super.setRowHeight(v, heights[m]);
            }
        }
    }

    /**
     * Cherche le comparateur enregistré pour une classe : d'abord la classe
     * elle-même, puis ses super-classes, de la plus proche à la plus lointaine.
     * Les interfaces ne sont pas examinées.
     *
     * @param type classe de la colonne
     * @return le comparateur trouvé, ou {@code null} si aucun n'est enregistré
     *         (le comparateur intégré s'applique alors)
     */
    private Comparator<?> findRegisteredComparator(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            Comparator<?> found = defaultComparators.get(c);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * TableRowSorter dont aucune colonne n'est "sortable" au sens de
     * toggleSortOrder() — c'est ce que vérifie en premier le clic natif du
     * JTableHeader avant d'agir. Ça neutralise le tri-au-clic-n'importe-où de
     * Swing sans toucher à setSortKeys(), notre propre chemin de tri, qui ne
     * passe pas par ce garde-fou.
     *
     * Le comparateur s'appuie sur modelColumnClass() (déclaré/inféré) plutôt
     * que sur getColumnClass() du modèle, pour que le tri numérique reste
     * numérique avec un DefaultTableModel.
     */
    private TableRowSorter<TableModel> newNonClickableSorter(TableModel model,
                                                             ColorSortReference byColor) {
        return new TableRowSorter<>(model) {
            {
                if (byColor != null) {
                    setModelWrapper(new ColorRankWrapper(model, byColor));
                }
            }

            @Override
            public boolean isSortable(int column) {
                return false;
            }

            @Override
            public Comparator<?> getComparator(int column) {
                if (byColor != null && column == byColor.modelColumn()) {
                    return Comparator.<Integer>naturalOrder();
                }
                Comparator<?> registered = findRegisteredComparator(modelColumnClass(column));
                return registered != null ? registered : ColumnComparators.DEFAULT;
            }

            @Override
            protected boolean useToString(int column) {
                return false;
            }

            /**
             * Enveloppe du modèle pour un tri par couleur : dans la colonne de
             * référence, la valeur de chaque cellule est remplacée par un rang
             * (0 = même couleur de fond que la référence, 1 = autre). Déclarée ici,
             * dans le sorter, car ModelWrapper est protected : seules les
             * sous-classes de DefaultRowSorter peuvent l'étendre.
             */
            private final class ColorRankWrapper extends ModelWrapper<TableModel, Integer> {

                private final TableModel wrapped;
                private final ColorSortReference reference;

                ColorRankWrapper(TableModel wrapped, ColorSortReference reference) {
                    this.wrapped = wrapped;
                    this.reference = reference;
                }

                @Override
                public TableModel getModel() {
                    return wrapped;
                }

                @Override
                public int getColumnCount() {
                    return wrapped.getColumnCount();
                }

                @Override
                public int getRowCount() {
                    return wrapped.getRowCount();
                }

                @Override
                public Object getValueAt(int row, int column) {
                    if (column != reference.modelColumn()) {
                        return wrapped.getValueAt(row, column);
                    }
                    try {
                        CellStyle style = structureModel.getCellStyle(row, column, SubCellPath.ROOT);
                        return Objects.equals(style.getBackground(), reference.color()) ? 0 : 1;
                    } catch (RuntimeException notYetSynchronized) {
                        // Ligne insérée dans le modèle avant le modèle de structure :
                        // classée comme « autre couleur ».
                        return 1;
                    }
                }

                @Override
                public Integer getIdentifier(int row) {
                    return row;
                }
            }
        };
    }

    private TableRowSorter<TableModel> newNonClickableSorter(TableModel model) {
        return newNonClickableSorter(model, null);
    }

    /** Redimensionne et redessine l'en-tête (les icônes changent sa marge). */
    private void refreshHeader() {
        if (getTableHeader() != null) {
            getTableHeader().revalidate();
            getTableHeader().repaint();
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 14. FORMULES
    //    Indices MODÈLE (notation A1).
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Moteur de formules de CE tableau : il possède le catalogue des
     * fonctions disponibles. Un moteur par tableau permet à deux tableaux
     * d'avoir des fonctions différentes.
     */
    private FormulaEngine formulaEngine = new FormulaEngine();

    /**
     * Recalcul automatique des formules dès qu'une donnée change (défaut :
     * oui).
     */
    private boolean autoRecalculate = true;

    /**
     * Vrai pendant que le tableau écrit lui-même des résultats de formules :
     * les notifications que cela provoque ne doivent pas relancer un calcul.
     */
    private boolean recalculating = false;

    /**
     * Indice : le tableau a peut-être des formules. Faux tant qu'aucune formule
     * n'a été posée : une modification n'a alors rien à recalculer, et on
     * évite de parcourir (donc d'initialiser) chaque cellule du tableau.
     */
    private boolean mayHaveFormulas = false;

    // Les formules portent sur les DONNÉES : (row, col) y sont des indices
    // MODÈLE, comme la notation A1 qu'elles utilisent. Un tri de l'affichage ne
    // change donc ni leur cible ni leur résultat.
    /**
     * Le moteur de formules de ce tableau. C'est lui qui porte le catalogue des
     * fonctions : pour ajouter une fonction à CE tableau,
     * <pre>
     *   table.getFormulaEngine().register(FormulaFunction.of("DOUBLE",
     *           "DOUBLE(nombre)", "Double d'un nombre",
     *           a -&gt; a.number(0) * 2));
     * </pre> Elle apparaît alors dans le dialogue « Insérer une formule » et
     * s'utilise dans les formules (=DOUBLE(A1)).
     */
    public FormulaEngine getFormulaEngine() {
        return formulaEngine;
    }

    /**
     * Remplace le moteur de formules (ex. pour partager un même catalogue
     * entre plusieurs tableaux, ou pour restreindre les fonctions
     * disponibles).
     *
     * <p>
     * En recalcul automatique ({@link #isAutoRecalculate()}), les formules
     * déjà présentes sont recalculées avec le nouveau catalogue (une fonction
     * qui n'existe plus donne #NAME!). Sinon, appeler
     * {@link #recalculateAllFormulas()}.
     *
     * @param engine le nouveau moteur, non null
     */
    public void setFormulaEngine(FormulaEngine engine) {
        this.formulaEngine = Objects.requireNonNull(engine, "engine");
        if (autoRecalculate) {
            recalculateAllFormulas();
        }
    }

    /**
     * Insère une formule dans une cellule. La syntaxe est vérifiée AVANT toute
     * modification : une formule invalide est refusée et le tableau reste
     * inchangé. Sinon, la formule est évaluée immédiatement, le résultat est
     * affiché, et la formule brute est stockée dans le CellStyle de la cellule
     * pour permettre la recalculation ultérieure.
     *
     * <p>
     * Les fonctions disponibles sont celles du {@link #getFormulaEngine()
     * moteur} du tableau. Exemples :
     * <pre>
     *   =SUM(A1:A5)      — somme des cellules A1 à A5
     *   =A1-B1           — soustraction entre deux cellules
     *   =IF(A1&gt;5;A1;0)   — condition
     *   =SUM(ABOVE)      — somme des cellules au-dessus
     * </pre>
     *
     * La notation de colonne est alphabétique (A=0, B=1, ...) et les lignes
     * sont 1-indexées (comme dans Excel/Word).
     *
     * @param row ligne de la cellule cible (0-indexée, MODÈLE)
     * @param col colonne de la cellule cible (0-indexée, MODÈLE)
     * @param formula la formule, doit commencer par "="
     * @return vrai si la formule a été enregistrée ; faux si elle a été
     * refusée (null, sans "=", cellule hors tableau, ou syntaxe invalide —
     * {@code getFormulaEngine().validate(formula)} donne la raison)
     */
    public boolean setCellFormula(int row, int col, String formula) {
        if (formula == null || !formula.startsWith("=") || !isModelCell(row, col)) {
            return false;
        }
        if (formulaEngine.validate(formula).isError()) {
            return false;
        }
        structureModel.getCellStyle(row, col, SubCellPath.ROOT).setFormula(formula);
        mayHaveFormulas = true;
        if (autoRecalculate) {
            // La nouvelle formule, et celles qui s'appuient sur sa cellule
            recalculateAllFormulas();
        } else {
            getModel().setValueAt(computeFormula(formula, row, col), row, col);
            refreshUI();
        }
        return true;
    }

    /**
     * Évalue la formule stockée dans une cellule et retourne le résultat. Ne
     * modifie pas le tableau — utile pour prévisualiser un calcul.
     *
     * @param row ligne de la cellule (MODÈLE)
     * @param col colonne de la cellule (MODÈLE)
     * @return le résultat numérique, ou un message d'erreur si la formule est
     * invalide ou si les données ne sont pas numériques
     */
    public Object evaluateFormula(int row, int col) {
        if (!isModelCell(row, col)) {
            return null;
        }
        String formula = structureModel.getCellStyle(row, col, SubCellPath.ROOT).getFormula();
        if (formula == null || formula.isEmpty()) {
            return getModel().getValueAt(row, col);
        }
        return computeFormula(formula, row, col);
    }

    /**
     * Recalcule toutes les formules du tableau jusqu'à ce que les résultats
     * soient stables : une formule qui s'appuie sur une autre formule est mise
     * à jour dans le bon ordre, quelle que soit sa position. Une référence
     * circulaire (=C2+1 écrite dans C2) est signalée dans la cellule par
     * {@link FormulaRecalculator#CIRCULAR_ERROR}.
     *
     * <p>
     * En recalcul automatique ({@link #isAutoRecalculate()}) ce travail est
     * fait tout seul à chaque modification de donnée ; cette méthode sert
     * quand il est désactivé, ou après avoir posé des formules sans passer
     * par {@link #setCellFormula}.
     */
    public void recalculateAllFormulas() {
        List<FormulaRecalculator.FormulaCell> cells = collectFormulaCells();
        mayHaveFormulas = !cells.isEmpty();
        if (cells.isEmpty()) {
            return;
        }
        recalculating = true;
        try {
            FormulaRecalculator.recalculate(formulaEngine, getModel(), cells);
        } finally {
            recalculating = false;
        }
        refreshUI();
    }

    /**
     * Vrai (défaut) : les formules sont recalculées automatiquement dès qu'une
     * donnée change (saisie, modification du modèle, lignes ajoutées ou
     * supprimées).
     */
    public boolean isAutoRecalculate() {
        return autoRecalculate;
    }

    /**
     * Active ou désactive le recalcul automatique. Désactiver sert surtout à
     * charger beaucoup de données d'un coup : un seul
     * {@link #recalculateAllFormulas()} à la fin évite un recalcul par cellule.
     * L'activer recalcule immédiatement.
     *
     * <p>
     * Une formule posée directement dans un CellStyle, sans passer par
     * {@link #setCellFormula}, n'est pas connue du recalcul automatique : un
     * appel à {@link #recalculateAllFormulas()} la prend en compte.
     */
    public void setAutoRecalculate(boolean autoRecalculate) {
        if (this.autoRecalculate == autoRecalculate) {
            return;
        }
        this.autoRecalculate = autoRecalculate;
        if (autoRecalculate) {
            recalculateAllFormulas();
        }
    }

    /**
     * Les cellules qui portent une formule, ligne par ligne puis de gauche à
     * droite (indices MODÈLE).
     */
    private List<FormulaRecalculator.FormulaCell> collectFormulaCells() {
        List<FormulaRecalculator.FormulaCell> cells = new ArrayList<>();
        TableModel m = getModel();
        for (int r = 0; r < m.getRowCount(); r++) {
            for (int c = 0; c < m.getColumnCount(); c++) {
                String formula = structureModel.getCellStyle(r, c, SubCellPath.ROOT).getFormula();
                if (formula != null && !formula.isEmpty()) {
                    cells.add(new FormulaRecalculator.FormulaCell(r, c, formula));
                }
            }
        }
        return cells;
    }

    /**
     * Évalue une formule avec le moteur du tableau, pour la cellule (row, col).
     * Retourne ce que la cellule affiche : la valeur, ou le message d'erreur.
     */
    private Object computeFormula(String formula, int row, int col) {
        return formulaEngine.evaluate(formula,
                new TableModelContext(getModel(), row, col)).toCellValue();
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 15. RENDU, INTERACTION ET MISE EN PAGE
    //    Renderers, mode d'interaction, curseurs, états visuels, redimensionnement, dimensions.
    // ═══════════════════════════════════════════════════════════════════════════

    private int interactionMode = MODE_NORMAL;

    private int highlightedRow = -1;

    private int hoveredRow = -1;

    /**
     * États visuels génériques: focus, survol... (possibles extensions
     * futures). Pas utilisé pour l'instant.
     */
    private final Map<String, Object> visualStates = new HashMap<>();

    // ÉTATS DE REDIMENSIONNEMENT
    private int resizeRowIndex = -1;   // index de la ligne en cours de resize (-1 = aucun)

    private int resizeColIndex = -1;   // index de la colonne en cours de resize (-1 = aucun)

    private int resizePreviewY = -1;   // position Y de la ligne de prévisualisation horizontale

    private int resizePreviewX = -1;   // position X de la ligne de prévisualisation verticale

    private boolean isResizingRow = false;

    private boolean isResizingCol = false;

    // Index de la colonne voisine droite lors du resize de colonne
    private int resizeColNeighborIndex = -1;

    // Largeur originale de la colonne voisine droite au moment du press
    private int resizeNeighborOriginalSize = -1;

    private final Map<HCursors.Role, Cursor> roleCursors = new EnumMap<>(HCursors.Role.class);

    private HCursors.Role currentRole = HCursors.Role.POINTER;

    public void setInteractionMode(int mode) {
        this.interactionMode = mode;
        updateRole(roleForInteractionMode());
        refreshUI();
    }

    /** Retourne le rôle de repos correspondant au mode d'interaction actuel. */
    public HCursors.Role roleForInteractionMode() {
        return switch (interactionMode) {
            case MODE_DRAW -> HCursors.Role.DRAW;
            case MODE_ERASE -> HCursors.Role.ERASE;
            default -> HCursors.Role.POINTER;
        };
    }

    public int getInteractionMode() {
        return interactionMode;
    }

    /**
     * Efface tous les états visuels (hover, highlight, focus, sélection).
     */
    public void clearAllVisualStates() {
        highlightedRow = -1;
        hoveredRow = -1;
        focusedRow = -1;
        focusedColumn = -1;
        visualStates.clear();
        refreshUI();
    }

    // ETATS VISUELS — API interne utilisée par HTableController et HBasicTableUI
    public void setHighlightedRow(int row) {
        this.highlightedRow = row;
        refreshUI();
    }

    public int getHighlightedRow() {
        return highlightedRow;
    }

    public void setHoveredRow(int row) {
        this.hoveredRow = row;
        refreshUI();
    }

    public int getHoveredRow() {
        return hoveredRow;
    }

    public void setVisualState(String key, Object value) {
        visualStates.put(key, value);
        refreshUI();
    }

    public Object getVisualState(String key) {
        return visualStates.get(key);
    }

    public void setResizeRowIndex(int row) {
        this.resizeRowIndex = row;
    }

    public int getResizeRowIndex() {
        return resizeRowIndex;
    }

    public void setResizeColIndex(int col) {
        this.resizeColIndex = col;
    }

    public int getResizeColIndex() {
        return resizeColIndex;
    }

    public void setResizePreviewY(int y) {
        this.resizePreviewY = y;
    }

    public int getResizePreviewY() {
        return resizePreviewY;
    }

    public void setResizePreviewX(int x) {
        this.resizePreviewX = x;
    }

    public int getResizePreviewX() {
        return resizePreviewX;
    }

    public void setResizingRow(boolean b) {
        this.isResizingRow = b;
    }

    public boolean isResizingRow() {
        return isResizingRow;
    }

    public void setResizingCol(boolean b) {
        this.isResizingCol = b;
    }

    public boolean isResizingCol() {
        return isResizingCol;
    }

    public void setResizeColNeighborIndex(int col) {
        this.resizeColNeighborIndex = col;
    }

    public int getResizeColNeighborIndex() {
        return resizeColNeighborIndex;
    }

    public void setResizeNeighborOriginalSize(int size) {
        this.resizeNeighborOriginalSize = size;
    }

    public int getResizeNeighborOriginalSize() {
        return resizeNeighborOriginalSize;
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        if (getRowCount() > 0) {
            int headerH = getTableHeader() != null ? getTableHeader().getHeight() : 0;
            int rowsH = 0;
            for (int r = 0; r < getRowCount(); r++) {
                rowsH += getRowHeight(r);
            }
            d.height = headerH + rowsH + 2;
        }
        d.width = Math.max(d.width, 200);
        return d;
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(100, 80);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /** Récupère le curseur configuré pour un rôle, ou le curseur par défaut. */
    public Cursor getRoleCursor(HCursors.Role role) {
        return roleCursors.getOrDefault(role, HCursors.getDefault(role));
    }

    /** Permet de surcharger un curseur uniquement pour cette instance de tableau. */
    public void setRoleCursor(HCursors.Role role, Cursor cursor) {
        if (cursor == null) {
            roleCursors.remove(role);
        } else {
            roleCursors.put(role, cursor);
        }
        if (this.currentRole == role) {
            setCursor(getRoleCursor(role));
        }
    }

    /** À appeler dans votre MouseMotionListener selon la zone survolée. */
    public void updateRole(HCursors.Role newRole) {
        if (this.currentRole != newRole) {
            this.currentRole = newRole;
            setCursor(getRoleCursor(newRole));
        }
    }

    /**
     * JTable appelle updateUI() à chaque changement de Look and Feel : sans
     * cette surcharge, le delegate HBasicTableUI serait remplacé par celui du
     * L&F. (Pendant la construction de JTable, nos champs ne sont pas encore
     * initialisés : le constructeur de HTable installe lui-même HBasicTableUI.)
     */
    @Override
    public void updateUI() {
        super.updateUI();
        if (structureModel != null) {
            setUI(new HBasicTableUI());
        }
    }

    /**
     * Renderer effectif d'une cellule entière : même contrat que
     * {@link JTable#getCellRenderer(int, int)}, mais choisi d'après la classe
     * de la VALEUR réellement affichée (voir {@link #getRendererFor}).
     */
    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        return getRendererFor(row, column, getValueAt(row, column));
    }

    /**
     * Renderer à utiliser pour une valeur donnée, dans la cellule vue
     * (row, column). Sert aussi aux sous-cellules, dont la valeur n'est pas
     * dans le TableModel.
     * <p>
     * Ordre de résolution :
     * <ol>
     * <li>renderer posé sur la TableColumn (contrat Swing, le plus
     * spécifique) ;</li>
     * <li>registre natif {@link #getDefaultRenderer(Class)} pour la classe de
     * la valeur — et non celle de la colonne, qui peut être inférée ou
     * mélangée ; si la valeur est null, classe de la colonne.</li>
     * </ol>
     * Le renderer de repli de HTable est simplement celui enregistré sur
     * Object.class : aucun second registre n'est nécessaire.
     *
     * @param row ligne VUE
     * @param column colonne VUE
     * @param value valeur à dessiner (peut être null)
     */
    public TableCellRenderer getRendererFor(int row, int column, Object value) {
        TableColumn tableColumn = getColumnModel().getColumn(column);
        TableCellRenderer columnRenderer = tableColumn.getCellRenderer();
        if (columnRenderer != null) {
            return columnRenderer;
        }
        Class<?> type = (value != null) ? value.getClass() : getColumnClass(column);
        return getDefaultRenderer(type);
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 16. MENUS, ACTIONS ET DIALOGUES
    //    Points d'extension des menus contextuels et d'en-tête.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Contrôleur des événements souris/clavier.
     */
    private MenuHandler menuController;

// MENU CONTEXTUEL — GESTION DES ACTIONS
    /**
     * Ajoute une action personnalisée à la fin de la liste. Elle sera évaluée
     * comme toutes les autres actions système via isVisible() et isEnabled() au
     * moment du clic droit.
     *
     * @param action l'action à ajouter
     */
    public void addContextAction(ContextAction action) {
        menuController.addContextAction(action);
    }

    /**
     * Supprime une action de la liste par référence.
     *
     * @param action l'action à supprimer
     */
    public void removeContextAction(ContextAction action) {
        menuController.removeContextAction(action);
    }

    /**
     * Supprime toutes les actions personnalisées ET système. À utiliser si le
     * développeur veut repartir d'un menu vide.
     */
    public void clearContextActions() {
        menuController.clearContextActions();
    }

    /**
     * Permet juste de voir les actions enregistrées
     *
     * @return liste non modifiable des actions
     */
    public List<ContextAction> getContextActions() {
        return menuController.getContextActions();
    }

    // MENU HEADER — GESTION DES ACTIONS
    /**
     * Ajoute une action personnalisée à la fin de la liste des actions header.
     *
     * @param action l'action à ajouter
     */
    public void addHeaderAction(HeaderAction action) {
        menuController.addHeaderAction(action);
    }

    /**
     * Supprime une action header de la liste par référence.
     *
     * @param action l'action à supprimer
     */
    public void removeHeaderAction(HeaderAction action) {
        menuController.removeHeaderAction(action);
    }

    /**
     * Supprime toutes les actions header personnalisées ET système. Prévue si
     * le développeur veut repartir d'un menu vide.
     */
    public void clearHeaderActions() {
        menuController.clearHeaderActions();
    }

    /**
     * Retourne une vue non modifiable de la liste des actions header. Utile
     * pour inspecter les actions enregistrées.
     */
    public List<HeaderAction> getHeaderActions() {
        return menuController.getHeaderActions();
    }

    /**
     * Construit et affiche le menu contextuel pour le contexte donné.
     *
     * @param ctx contexte du clic droit
     * @param x position X souris dans le tableau
     * @param y position Y souris dans le tableau
     */
    public void showContextMenu(TableContext ctx, int x, int y) {
        menuController.showContextMenu(ctx, x, y);
    }

    /**
     * Construit et affiche le menu contextuel des en-têtes pour le contexte
     * donné.
     *
     * @param ctx contexte du clic droit sur l'en-tête
     * @param x position X souris dans l'en-tête
     * @param y position Y souris dans l'en-tête
     */
    public void showHeaderMenu(HeaderContext ctx, int x, int y) {
        menuController.showHeaderMenu(ctx, x, y);
    }

    /**
     * Ouvre la boîte de dialogue de subdivision en grille. Si l'utilisateur
     * confirme, applique la subdivision sur la cellule focusée ou sur la
     * cellule aux coordonnées données.
     *
     * @param row ligne de la cellule cible
     * @param col colonne de la cellule cible
     */
    public void showSplitCellDialog(int row, int col) {
        menuController.showSplitCellDialog(row, col);
    }

    /**
     * Ouvre la boîte de dialogue de formule (style Microsoft Word).
     *
     * Pré-remplit la formule selon le contexte : - Si des valeurs existent
     * au-dessus → propose =SUM(ABOVE) - Si des valeurs existent à gauche →
     * propose =SUM(LEFT) - Sinon → propose =
     *
     * @param row ligne de la cellule cible
     * @param col colonne de la cellule cible
     */
    public void showFormulaDialog(int row, int col) {
        menuController.showFormulaDialog(row, col);
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 17. UTILITAIRES
    //    Conversion d'indices, validation, rafraîchissement, export texte.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Convertit le contenu du tableau en texte brut. Chaque ligne devient une
     * ligne de texte, les cellules sont séparées par le délimiteur donné.
     *
     * @param delimiter séparateur entre les cellules (ex: "\t", ";", " | ")
     * @return le contenu du tableau sous forme de String
     */
    public String convertToText(String delimiter) {
        if (delimiter == null) {
            delimiter = "\t";
        }
        StringBuilder sb = new StringBuilder();
        // En-tête
        for (int c = 0; c < getColumnCount(); c++) {
            if (c > 0) {
                sb.append(delimiter);
            }
            sb.append(getColumnName(c));
        }
        sb.append("\n");
        // Données
        for (int r = 0; r < getRowCount(); r++) {
            for (int c = 0; c < getColumnCount(); c++) {
                if (c > 0) {
                    sb.append(delimiter);
                }
                Object val = getValueAt(r, c);
                sb.append(val != null ? val.toString() : "");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /**
     * Résout les coordonnées réelles sous un point souris. Si la cellule sous
     * le point est absorbée, retourne les coordonnées de la cellule principale
     * de la fusion.
     *
     * @param point point souris
     * @return int[]{row, col} (indices VUE) de la cellule principale
     */
    public int[] resolvePoint(Point point) {
        int row = rowAtPoint(point);
        int col = columnAtPoint(point);
        if (row < 0 || col < 0) {
            return new int[]{row, col};
        }
        int modelRow = toModelRow(row);
        int modelCol = toModelColumn(col);
        MergeRegion region = structureModel.getMergeAt(modelRow, modelCol);
        if (region != null && !(region.originRow == modelRow && region.originCol == modelCol)) {
            // Position VUE de la cellule principale
            return new int[]{convertRowIndexToView(region.originRow), convertColumnIndexToView(region.originCol)};
        }
        return new int[]{row, col};
    }

    /**
     * Convertit un index de ligne VUE en index MODÈLE (-1 si hors bornes).
     */
    public int toModelRow(int viewRow) {
        return (viewRow >= 0 && viewRow < getRowCount()) ? convertRowIndexToModel(viewRow) : -1;
    }

    /**
     * Convertit un index de colonne VUE en index MODÈLE (-1 si hors bornes).
     */
    public int toModelColumn(int viewCol) {
        return (viewCol >= 0 && viewCol < getColumnCount()) ? convertColumnIndexToModel(viewCol) : -1;
    }

    /**
     * Déclenche un repaint + revalidate du tableau. Toutes les méthodes
     * publiques qui modifient l'état visuel appellent cette méthode à la fin —
     * jamais repaint() directement.
     */
    public void refreshUI() {
        revalidate();
        repaint();
    }

    private boolean isModelCell(int modelRow, int modelCol) {
        return modelRow >= 0 && modelRow < getModel().getRowCount()
                && modelCol >= 0 && modelCol < getModel().getColumnCount();
    }

    private void requireModelCell(int modelRow, int modelCol) {
        if (!isModelCell(modelRow, modelCol)) {
            throw new IndexOutOfBoundsException(
                    "Coordonnées invalides : (" + modelRow + ", " + modelCol + ")");
        }
    }
}