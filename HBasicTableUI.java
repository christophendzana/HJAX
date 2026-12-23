package hsupertable.view;

import hsupertable.HTable;
import hsupertable.geometry.TableGeometry;
import hsupertable.geometry.TableGeometry.InternalCellHit;
import hsupertable.geometry.TableStructureIntegrity;
import hsupertable.menu.HeaderContext;
import hsupertable.menu.TableContext;
import hsupertable.style.CellStyle;
import hsupertable.model.structure.MergeRegion;
import hsupertable.model.structure.SubCellPath;
import hsupertable.model.structure.CellNode;
import hsupertable.model.structure.CellStructureModel;
import hsupertable.style.HTableStyle;
import hsupertable.style.HTableStyle.HeaderStyle;

import javax.swing.*;
import javax.swing.event.MouseInputListener;
import javax.swing.plaf.ActionMapUIResource;
import javax.swing.plaf.InputMapUIResource;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicTableUI;
import javax.swing.table.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * HBasicTableUI — Moteur de rendu visuel de HTable.
 *
 * @author FIDELE
 * @version 2.0
 */
public class HBasicTableUI extends BasicTableUI {

    // SOMMAIRE (chercher le numéro suivi du titre)
    //   1. CONSTANTES ET ÉTAT
    //   2. CYCLE DE VIE DU UI
    //   3. HANDLERS : FABRIQUES ET ACCÈS
    //   4. NAVIGATION CLAVIER
    //   5. PEINTURE DU TABLEAU ET DES CELLULES
    //   6. SUPERPOSITIONS
    //   7. RENDERERS ET PEINTRES
    //   8. EN-TÊTES : CLIC, TRI ET FILTRE
    //   9. DÉPLACEMENT DES COLONNES ET DES LIGNES
    //  10. INTERACTIONS DANS LE TABLEAU


    // ═══════════════════════════════════════════════════════════════════════════
    // 1. CONSTANTES ET ÉTAT
    //    Table installée, handlers, listeners et constantes de rendu.
    // ═══════════════════════════════════════════════════════════════════════════

    // HANDLERS D'INTERACTION — créés par installListeners(), retirés par
// uninstallListeners(). Chacun est produit par une factory protected,
// comme createMouseInputListener() dans le vrai BasicTableUI : une
// sous-classe peut remplacer un seul handler sans toucher aux autres.
    protected HTable table;

    protected SelectionHandler selectionHandler;

    protected ResizeHandler resizeHandler;

    protected InternalCellHandler internalCellHandler;

    /** Contrôleur du déplacement de lignes par appui long. */
    protected RowDragHandler rowDragHandler;

    protected HeaderHandler headerHandler;

    /** Contrôleur du glisser-déposer des colonnes (blocs de colonnes fusionnées). */
    protected ColumnDragHandler columnDragHandler;

    protected MouseInputListener mouseInputListener;

    protected FocusListener focusListener;

    private static final int CELL_PADDING_H = 12;  // padding horizontal par défaut

    private static final int CELL_PADDING_V = 6;   // padding vertical par défaut

    private static final int OVERLAY_ALPHA = 18;  // transparence des superpositions

    private static final int SORT_ICON_ZONE_WIDTH = 20;

    private static final Icon NEUTRAL_SORT_ICON = new NeutralSortIcon();

    /**
     * Renderer de repli (texte riche de HTable), enregistré sur Object, String,
     * Integer et Double. On le reconnaît par IDENTITÉ : tout autre renderer
     * (même une sous-classe de ModernCellRenderer) a été choisi par le
     * développeur et doit être respecté.
     */
    private ModernCellRenderer fallbackRenderer;


    // ═══════════════════════════════════════════════════════════════════════════
    // 2. CYCLE DE VIE DU UI
    //    Installation et désinstallation : tout ce qui est ajouté doit être retiré.
    // ═══════════════════════════════════════════════════════════════════════════

    @Override
    public void installUI(JComponent c) {
        // BasicTableUI.installUI() appelle lui-même installDefaults(),
        // installListeners() et installKeyboardActions() — par envoi virtuel,
        // donc vers NOS versions à nous puisqu'elles les surchargent. Le champ
        // doit être prêt AVANT cet appel, sinon nos méthodes le trouvent null.
        this.table = (c instanceof HTable) ? (HTable) c : null;
        super.installUI(c);
    }

    @Override
    public void uninstallUI(JComponent c) {
        // Même mécanisme en sens inverse : super.uninstallUI() appelle déjà
        // nos uninstallDefaults()/uninstallListeners()/uninstallKeyboardActions().
        super.uninstallUI(c);
        this.table = null;
    }

    @Override
    protected void installDefaults() {
        HTable t = table;
        HTableStyle style = t.getTableStyle();

        t.setRowHeight(36);
        t.setShowHorizontalLines(false);  // on dessine nous-mêmes les bordures
        t.setShowVerticalLines(false);
        t.setFillsViewportHeight(false);
        t.setOpaque(true);
        t.setBackground(Color.WHITE);

        if (style != null) {
            t.setGridColor(style.getGridColor());
            t.setSelectionBackground(style.getSelectionBackground());
            t.setSelectionForeground(style.getCellForeground());
            t.setFont(style.getCellFont());
            t.setForeground(style.getCellForeground());
        }

        // En-tête
        JTableHeader header = t.getTableHeader();
        if (header != null) {
            if (style != null) {
                header.setBackground(style.getHeaderBackground());
                header.setForeground(style.getHeaderForeground());
                header.setFont(style.getHeaderFont());
            }
            // Le drag natif est remplacé par ColumnDragHandler (déplacement par blocs)
            header.setReorderingAllowed(false);
            header.setDefaultRenderer(new ModernHeaderRenderer());
        }

        // Renderer de cellules — on l'installe pour tous les types
        // Boolean n'est volontairement pas enregistré : Swing fournit la case à cocher.
        ModernCellRenderer renderer = new ModernCellRenderer();
        fallbackRenderer = renderer;
        t.setDefaultRenderer(Object.class, renderer);
        t.setDefaultRenderer(String.class, renderer);
        t.setDefaultRenderer(Integer.class, renderer);
        t.setDefaultRenderer(Double.class, renderer);

        TableCellRenderer current = t.getDefaultRenderer(Boolean.class);
        if (current == null || current instanceof UIResource) {
            t.setDefaultRenderer(Boolean.class, new HCheckBoxRenderer());
        }

        // Taille confortable par défaut
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        t.setPreferredScrollableViewportSize(
                new Dimension((int) (screen.width * 0.85), (int) (screen.height * 0.85)));
    }

    @Override
    protected void uninstallDefaults() {
        // Rien à restaurer explicitement
    }

    @Override
    protected void installListeners() {
        selectionHandler = createSelectionHandler(table);
        resizeHandler = createResizeHandler(table);
        internalCellHandler = createInternalCellHandler(table);
        rowDragHandler = createRowDragHandler(table);
        rowDragHandler.install();
        headerHandler = createHeaderHandler(table);
        columnDragHandler = createColumnDragHandler(table);

        mouseInputListener = createMouseInputListener();
        table.addMouseListener(mouseInputListener);
        table.addMouseMotionListener(mouseInputListener);

        focusListener = createFocusListener();
        table.addFocusListener(focusListener);

        JTableHeader header = table.getTableHeader();
        if (header != null) {
            headerHandler.install(header);
            columnDragHandler.install(header);
        }
    }

    @Override
    protected void uninstallListeners() {
        if (mouseInputListener != null) {
            table.removeMouseListener(mouseInputListener);
            table.removeMouseMotionListener(mouseInputListener);
            mouseInputListener = null;
        }
        if (focusListener != null) {
            table.removeFocusListener(focusListener);
            focusListener = null;
        }
        JTableHeader header = table.getTableHeader();
        if (header != null && headerHandler != null) {
            headerHandler.dispose(header);
            if (header != null && columnDragHandler != null) {
                columnDragHandler.dispose(header);
            }
        }

        if (rowDragHandler != null) {
            rowDragHandler.dispose();
            rowDragHandler = null;
        }

        selectionHandler = null;
        resizeHandler = null;
        internalCellHandler = null;
        headerHandler = null;
        columnDragHandler = null;
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 3. HANDLERS : FABRIQUES ET ACCÈS
    //    Points d'extension : surcharger un create*() pour changer un comportement.
    // ═══════════════════════════════════════════════════════════════════════════

    protected SelectionHandler createSelectionHandler(HTable t) {
        return new SelectionHandler(t);
    }

    protected ResizeHandler createResizeHandler(HTable t) {
        return new ResizeHandler(t);
    }

    protected InternalCellHandler createInternalCellHandler(HTable t) {
        return new InternalCellHandler(t);
    }

    /** Fabrique du contrôleur de déplacement de lignes (surchargeable). */
    protected RowDragHandler createRowDragHandler(HTable t) {
        return new RowDragHandler(t);
    }

    protected HeaderHandler createHeaderHandler(HTable t) {
        return new HeaderHandler(t);
    }

    /** Fabrique du contrôleur de déplacement des colonnes (surchargeable). */
    protected ColumnDragHandler createColumnDragHandler(HTable t) {
        return new ColumnDragHandler(t);
    }

    @Override
    protected MouseInputListener createMouseInputListener() {
        return new TableMouseHandler(table, selectionHandler, resizeHandler,
                internalCellHandler, rowDragHandler);
    }

    @Override
    protected FocusListener createFocusListener() {
        return new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                table.setVisualState("focused", true);
            }

            @Override
            public void focusLost(FocusEvent e) {
                table.setVisualState("focused", false);
            }
        };
    }

    public SelectionHandler getSelectionHandler() {
        return selectionHandler;
    }

    public ResizeHandler getResizeHandler() {
        return resizeHandler;
    }

    public InternalCellHandler getInternalCellHandler() {
        return internalCellHandler;
    }

    public HeaderHandler getHeaderHandler() {
        return headerHandler;
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 4. NAVIGATION CLAVIER
    // ═══════════════════════════════════════════════════════════════════════════

    @Override
    protected void installKeyboardActions() {

        super.installKeyboardActions();

        InputMap inputMap = new InputMapUIResource();
        ActionMap actionMap = new ActionMapUIResource();

        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK), "selectAll");
        actionMap.put("selectAll", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                selectionHandler.selectAll();
            }
        });

        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hsuperEscape");
        actionMap.put("hsuperEscape", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                table.clearAllVisualStates();
                selectionHandler.clear();
            }
        });

        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteSelectedRows");
        actionMap.put("deleteSelectedRows", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                selectionHandler.deleteSelectedRows();
            }
        });

        bindNavigation(inputMap, actionMap, KeyEvent.VK_RIGHT, 0, 1, "selectNextColumn");
        bindNavigation(inputMap, actionMap, KeyEvent.VK_LEFT, 0, -1, "selectPreviousColumn");
        bindNavigation(inputMap, actionMap, KeyEvent.VK_DOWN, 1, 0, "selectNextRow");
        bindNavigation(inputMap, actionMap, KeyEvent.VK_UP, -1, 0, "selectPreviousRow");

        inputMap.setParent(SwingUtilities.getUIInputMap(table, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT));
        actionMap.setParent(SwingUtilities.getUIActionMap(table));
        SwingUtilities.replaceUIInputMap(table, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, inputMap);
        SwingUtilities.replaceUIActionMap(table, actionMap);
    }

    @Override
    protected void uninstallKeyboardActions() {
        super.uninstallKeyboardActions();
    }

    /**
     * Enregistre une flèche et sa variante Maj+flèche sous les mêmes noms que
     * ceux de JTable.
     */
    private void bindNavigation(InputMap inputMap, ActionMap actionMap, int keyCode, int dr, int dc, String baseName) {
        inputMap.put(KeyStroke.getKeyStroke(keyCode, 0), baseName);
        actionMap.put(baseName, new NavigateAction(dr, dc, false));

        String extendName = baseName + "ExtendSelection";
        inputMap.put(KeyStroke.getKeyStroke(keyCode, InputEvent.SHIFT_DOWN_MASK), extendName);
        actionMap.put(extendName, new NavigateAction(dr, dc, true));
    }

    private class NavigateAction extends AbstractAction {

        private final int dr;
        private final int dc;
        private final boolean extend;

        NavigateAction(int dr, int dc, boolean extend) {
            this.dr = dr;
            this.dc = dc;
            this.extend = extend;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (!extend && internalCellHandler.tryNavigateInternal(dr, dc)) {
                return;
            }
            selectionHandler.navigate(dr, dc, extend);
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 5. PEINTURE DU TABLEAU ET DES CELLULES
    //    Orchestration : paint(), cellules, subdivisions, grille.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Point d'entrée du rendu.On peint dans cet ordre : 1.Le fond du tableau
     * (couleur unie derrière tout) 2. Les cellules (en sautant les absorbées,
     * en élargissant les fusionnées) 3. La grille globale (si activée) 4. Les
     * bordures custom par cellule (par-dessus la grille) 5. Les superpositions
     * de sélection 6. L'indicateur de focus
     *
     * @param g
     * @param c
     */
    @Override
    public void paint(Graphics g, JComponent c) {
        if (!(c instanceof HTable)) {
            super.paint(g, c);
            return;
        }

        Graphics2D g2 = (Graphics2D) g.create();
        applyRenderingHints(g2);

        HTable t = (HTable) c;

        // Fond
        g2.setColor(t.getBackground());
        g2.fillRect(0, 0, t.getWidth(), t.getHeight());

        // Calcul de la zone visible (pour ne peindre que ce qui est à l'écran)
        Rectangle clip = g2.getClipBounds();

        int firstRow = t.rowAtPoint(new Point(clip.x, clip.y));
        int lastRow = t.rowAtPoint(new Point(clip.x, clip.y + clip.height - 1));
        if (firstRow < 0) {
            firstRow = 0;
        }
        if (lastRow < 0) {
            lastRow = t.getRowCount() - 1;
        }

        int firstCol = t.columnAtPoint(new Point(clip.x, clip.y));
        int lastCol = t.columnAtPoint(new Point(clip.x + clip.width - 1, clip.y));
        if (firstCol < 0) {
            firstCol = 0;
        }
        if (lastCol < 0) {
            lastCol = t.getColumnCount() - 1;
        }

        // Peinture des cellules
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = firstCol; col <= lastCol; col++) {
                paintCell(g2, t, row, col);
            }
        }

        // Grille globale (quadrillage léger, si visible)
        if (t.isGridVisible()) {
            paintGlobalGrid(g2, t, firstRow, lastRow, firstCol, lastCol);
        }

        // Bordures custom par cellule (par-dessus la grille)
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = firstCol; col <= lastCol; col++) {
                HTableBorderPainter.paintCellBorders(g2, t, row, col);
            }
        }

        // Indicateur de focus sur la ou la sous cellule active
        if (t.getFocusedInternalCell() == null) {
            paintFocusIndicator(g2, t);
        } else {
            paintInternalHover(g2, t);
            paintInternalSelection(g2, t);
            paintInternalFocus(g2, t);
        }

        // Prévisualisation du trait crayon (mode dessiner)
        paintDrawPreview(g2, t);
        paintResizePreview(g2, t);
        if (rowDragHandler != null) {
            rowDragHandler.paintTriggers(g2);
        }
        g2.dispose();
    }

    /**
     * Point d'entrée du rendu d'une cellule. Délègue au moteur de rendu
     * structurel (gestion des subdivisions internes).
     */
    private void paintCell(Graphics2D g2, HTable t, int row, int col) {

        CellStructureModel structure = t.getStructureModel();
        int modelRow = t.toModelRow(row);
        int modelCol = t.toModelColumn(col);

        if (modelRow < 0 || modelCol < 0 || structure.isAbsorbed(modelRow, modelCol)) {
            return;
        }

        // Rectangle de la fusion si la cellule en est l'origine, sinon le sien
        Rectangle cellRect = TableGeometry.getCellBounds(t, row, col);

        // false = cellule racine, pas une sous-cellule
        paintCellStructure(g2, t, structure.getCellNode(modelRow, modelCol), cellRect, row, col, false);
    }

    /**
     * Rend une cellule en tenant compte de ses éventuelles subdivisions
     * internes.
     */
    private void paintCellStructure(
            Graphics2D g2, HTable t,
            CellNode node,
            Rectangle rect, int row, int col,
            boolean isSubCell
    ) {
        if (node.isLeaf()) {
            Object value = isSubCell ? node.getValue() : t.getValueAt(row, col);

            HTableStyle style = t.getTableStyle();
            CellStyle nodeStyle = node.getStyle();

            // HTable peint la surface de la cellule.
            Color bg;
            if (nodeStyle.hasBackground()) {
                bg = nodeStyle.getBackground();
            } else {
                bg = HTableColorResolver.resolveCellBackground(t, style, row, col);
            }

            if (bg == null) {
                bg = style != null ? style.getCellBackground() : Color.WHITE;
            }

            g2.setColor(bg);
            g2.fillRect(rect.x, rect.y, rect.width, rect.height);

            Color overlay = HTableColorResolver.resolveSelectionOverlay(t, style, row, col);
            if (overlay != null) {
                g2.setColor(overlay);
                g2.fillRect(rect.x, rect.y, rect.width, rect.height);
            }

            // Le renderer est choisi d'après la classe de la VALEUR (cellule ou
            // sous-cellule), pas celle de la colonne.
            TableCellRenderer renderer = t.getRendererFor(row, col, value);
            if (value != null
                    && renderer != null
                    && renderer != fallbackRenderer) {
                paintViaTypedRenderer(
                        g2, t, renderer, value, nodeStyle, rect, row, col);
                return;
            }

            // Le rendu textuel spécifique de HTable reste en place.
            if (value != null) {
                HTableTextPainter.paintCellText(
                        g2, t, nodeStyle, style, rect, value.toString(), row, col);
            }
            return;
        }

        Rectangle[] parts = TableGeometry.computeInternalRects(rect, node);
        CellNode first = node.getFirst();
        CellNode second = node.getSecond();

        paintCellStructure(g2, t, first, parts[0], row, col, true);
        paintCellStructure(g2, t, second, parts[1], row, col, true);

        g2.setColor(new Color(180, 180, 180));
        g2.setStroke(new BasicStroke(1f));
        if (node.getSplitType() == CellNode.SPLIT_VERTICAL) {
            int x = parts[0].x + parts[0].width;
            g2.drawLine(x, rect.y, x, rect.y + rect.height);
        } else {
            int y = parts[0].y + parts[0].height;
            g2.drawLine(rect.x, y, rect.x + rect.width, y);
        }

        HTableBorderPainter.paintInternalBorders(g2, first, parts[0], second, parts[1]);
    }

    /**
     * Peint le contenu avec le TableCellRenderer choisi par Swing pour cette cellule.
     * Le fond et la sélection ont déjà été peints par HTable.
     */
    private void paintViaTypedRenderer(
            Graphics2D g2,
            HTable t,
            TableCellRenderer renderer,
            Object value,
            CellStyle nodeStyle,
            Rectangle rect,
            int row,
            int col) {

        Component comp = renderer.getTableCellRendererComponent(
                t, value, t.isCellSelected(row, col), false, row, col);

        if (comp instanceof JLabel label
                && label.getIcon() == null
                && label.getText() != null) {
            label.setHorizontalAlignment(nodeStyle.getHorizontalAlignment());
            label.setVerticalAlignment(nodeStyle.getVerticalAlignment());
        }

        if (comp instanceof JComponent swingComponent) {
            if (nodeStyle != null && nodeStyle.hasForeground()) {
                swingComponent.setForeground(nodeStyle.getForeground());
            }
            swingComponent.setOpaque(false);
        }

        comp.setBounds(0, 0, rect.width, rect.height);

        Graphics2D cellG2 =
                (Graphics2D) g2.create(rect.x, rect.y, rect.width, rect.height);
        comp.paint(cellG2);
        cellG2.dispose();
    }

    /**
     * Dessine le quadrillage global du tableau — des lignes légères entre
     * toutes les cellules. On saute les bordures qui passent à l'intérieur
     * d'une zone fusionnée pour ne pas "couper" visuellement la fusion.
     */
    private void paintGlobalGrid(Graphics2D g2, HTable t,
                                 int firstRow, int lastRow,
                                 int firstCol, int lastCol) {

        CellStructureModel structure = t.getStructureModel();
        Color gridColor = t.getGridColor();
        if (gridColor == null) {
            gridColor = new Color(220, 220, 220);
        }

        g2.setColor(gridColor);
        g2.setStroke(new BasicStroke(1f));

        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = firstCol; col <= lastCol; col++) {

                // On ne dessine rien pour les cellules absorbées
                int modelRow = t.toModelRow(row);
                int modelCol = t.toModelColumn(col);
                if (structure.isAbsorbed(modelRow, modelCol)) {
                    continue;
                }
                Rectangle r = TableGeometry.getCellBounds(t, row, col);

                // Ligne du bas — seulement si on n'est pas dans une fusion
                // qui continue vers le bas
                g2.drawLine(r.x, r.y + r.height, r.x + r.width, r.y + r.height);

                // Ligne de droite
                g2.drawLine(r.x + r.width, r.y, r.x + r.width, r.y + r.height);
            }
        }
    }

    private boolean hasCustomEditorFor(HTable t, Class<?> valueClass) {
        TableCellEditor editor = t.getDefaultEditor(valueClass);
        return editor != null;
    }

    /**
     * Active l'anticrénelage pour un rendu net sur tous les écrans.
     */
    private void applyRenderingHints(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 6. SUPERPOSITIONS
    //    Survol, sélection, focus, aperçus de dessin et de redimensionnement.
    // ═══════════════════════════════════════════════════════════════════════════

    private void paintInternalHover(Graphics2D g2, HTable t) {

        InternalCellHit hit = t.getHoveredInternalCell();

        if (hit == null) {
            return;
        }

        Rectangle r = TableGeometry.boundsOf(t, hit);
        if (r == null) {
            return;
        }

        g2.setColor(new Color(37, 99, 235, 40));

        g2.fillRect(r.x, r.y, r.width, r.height);
    }

    private void paintInternalSelection(Graphics2D g2, HTable t) {

        InternalCellHit hit = t.getSelectedInternalCell();

        if (hit == null) {
            return;
        }

        Rectangle r = TableGeometry.boundsOf(t, hit);
        if (r == null) {
            return;
        }

        g2.setColor(new Color(37, 99, 235, 70));

        g2.fillRect(r.x, r.y, r.width, r.height);
    }

    private void paintInternalFocus(Graphics2D g2, HTable t) {

        InternalCellHit hit = t.getFocusedInternalCell();

        if (hit == null) {
            return;
        }

        Rectangle r = TableGeometry.boundsOf(t, hit);
        if (r == null) {
            return;
        }

        g2.setColor(new Color(37, 99, 235));

        g2.setStroke(new BasicStroke(1.5f));

        g2.drawRect(r.x, r.y, r.width - 1, r.height - 1);

        g2.setStroke(new BasicStroke(1f));
    }

    /**
     * Dessine un liseré coloré autour de la cellule en focus. On le dessine en
     * dernier pour qu'il soit toujours visible par-dessus tout.
     */
    private void paintFocusIndicator(Graphics2D g2, HTable t) {
        int fr = t.getFocusedRow();
        int fc = t.getFocusedColumn();
        if (fr < 0 || fc < 0) {
            return;
        }
        if (fr >= t.getRowCount() || fc >= t.getColumnCount()) {
            return;
        }

        Rectangle rect = TableGeometry.getCellBounds(t, fr, fc);

        HTableStyle style = t.getTableStyle();
        Color focusColor = (style != null) ? style.getFocusBorderColor()
                : new Color(13, 110, 253);

        g2.setColor(focusColor);
        g2.setStroke(new BasicStroke(1.5f));
        g2.drawRect(rect.x + 1, rect.y + 1, rect.width - 2, rect.height - 2);
        g2.setStroke(new BasicStroke(1f));
    }

    /**
     * Dessine le trait de prévisualisation pendant le glisser en mode crayon.
     */
    private void paintDrawPreview(Graphics2D g2, HTable t) {
        if (internalCellHandler == null || !internalCellHandler.isDrawing()) {
            return;
        }
        int x1 = internalCellHandler.getDrawStartX();
        int y1 = internalCellHandler.getDrawStartY();
        int x2 = internalCellHandler.getDrawEndX();
        int y2 = internalCellHandler.getDrawEndY();

        if (x1 < 0 || y1 < 0) {
            return;
        }

        int dx = Math.abs(x2 - x1);
        int dy = Math.abs(y2 - y1);

        // ── Résolution via resolvePoint ───────────────────────────────────────
        int[] resolved = t.resolvePoint(new Point(x1, y1));
        int row = resolved[0];
        int col = resolved[1];
        if (row < 0 || col < 0) {
            return;
        }

        // ── Rectangle de référence — fusionné si nécessaire ───────────────────
        Rectangle cellRect = TableGeometry.getCellBounds(t, row, col);

        g2.setColor(new Color(37, 99, 235, 180));
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT,
                BasicStroke.JOIN_MITER, 10f, new float[]{6f, 3f}, 0f));

        if (dx >= dy) {
            int splitX = x2;
            splitX = Math.max(cellRect.x + 10, splitX);
            splitX = Math.min(cellRect.x + cellRect.width - 10, splitX);
            g2.drawLine(splitX, cellRect.y, splitX, cellRect.y + cellRect.height);
        } else {
            int splitY = y2;
            splitY = Math.max(cellRect.y + 10, splitY);
            splitY = Math.min(cellRect.y + cellRect.height - 10, splitY);
            g2.drawLine(cellRect.x, splitY, cellRect.x + cellRect.width, splitY);
        }

        g2.setStroke(new BasicStroke(1f));
    }

    /**
     * Dessine la ligne de prévisualisation pendant le redimensionnement manuel
     * d'une ligne ou d'une colonne.
     */
    private void paintResizePreview(Graphics2D g2, HTable t) {

        // Couleur et style communs
        g2.setColor(new Color(37, 99, 235, 180));
        g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT,
                BasicStroke.JOIN_MITER, 10f, new float[]{6f, 3f}, 0f));

        if (t.isResizingRow()) {
            int y = t.getResizePreviewY();
            if (y < 0) {
                return;
            }
            // Ligne horizontale sur toute la largeur du tableau
            g2.drawLine(0, y, t.getWidth(), y);
        }

        if (t.isResizingCol()) {
            int x = t.getResizePreviewX();
            if (x < 0) {
                return;
            }
            // Ligne verticale sur toute la hauteur du tableau
            g2.drawLine(x, 0, x, t.getHeight());
        }

        g2.setStroke(new BasicStroke(1f));
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 7. RENDERERS ET PEINTRES
    //    Renderers Swing, puis bordures, couleurs et texte.
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Renderer de l'en-tête — fond coloré, texte en gras, bordure basse.
     */
    private class ModernHeaderRenderer extends DefaultTableCellRenderer {

        private Icon sortIcon;
        private Icon filterIcon;

        @Override
        public Component getTableCellRendererComponent(JTable jTable, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {

            super.getTableCellRendererComponent(jTable, value, isSelected,
                    hasFocus, row, column);

            if (!(jTable instanceof HTable)) {
                sortIcon = null;
                filterIcon = null;
                return this;
            }

            HTable t = (HTable) jTable;
            HTableStyle style = t.getTableStyle();

            // ── Récupération du HeaderStyle de cette colonne ──────────────────
            HeaderStyle hs = t.findHeaderStyle(column).orElse(null);

            // ── Couleur de fond ───────────────────────────────────────────────
            // Priorité : HeaderStyle custom > style global
            Color bg = (hs != null && hs.hasBackground())
                    ? hs.getBackground()
                    : (style != null ? style.getHeaderBackground() : Color.DARK_GRAY);
            setBackground(bg);

            // ── Couleur du texte ──────────────────────────────────────────────
            Color fg = (hs != null && hs.hasForeground())
                    ? hs.getForeground()
                    : (style != null ? style.getHeaderForeground() : Color.WHITE);
            setForeground(fg);

            // ── Police ────────────────────────────────────────────────────────
            // Si HeaderStyle custom existe, on construit la police depuis lui
            // Sinon on utilise la police globale du style
            Font baseFont = (style != null)
                    ? style.getHeaderFont()
                    : new Font("Segoe UI", Font.BOLD, 13);
            Font font = (hs != null)
                    ? hs.buildFont(baseFont)
                    : baseFont;
            setFont(font);

            // ── Alignement ────────────────────────────────────────────────────
            // Un seul stockage : le HeaderStyle (LEFT par défaut)
            int align = t.getColumnHeaderAlignment(column);

            // ── Bordure basse ─────────────────────────────────────────────────
            Color borderColor = (style != null)
                    ? style.getHeaderForeground().darker()
                    : Color.DARK_GRAY;

            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 2, 0, borderColor),
                    BorderFactory.createEmptyBorder(10, CELL_PADDING_H, 10,
                            CELL_PADDING_H + HTable.SORT_ICON_ZONE_WIDTH
                                    + (t.isFilteringEnabled() ? HTable.FILTER_ICON_ZONE_WIDTH : 0))
            ));

            SortOrder order = t.getViewColumnSortOrder(column);
            sortIcon = (order == SortOrder.UNSORTED)
                    ? NEUTRAL_SORT_ICON
                    : new SortArrowIcon(order == SortOrder.ASCENDING, fg);

            boolean filtered = t.getFilterModel().getFilter(t.toModelColumn(column)) != null;
            filterIcon = t.isFilteringEnabled() ? new FilterIcon(filtered, fg) : null;

            setOpaque(true);
            return this;

        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (sortIcon == null) {
                return;
            }
            int zoneLeft = getWidth() - HTable.SORT_ICON_ZONE_WIDTH;
            int x = zoneLeft + (HTable.SORT_ICON_ZONE_WIDTH - sortIcon.getIconWidth()) / 2;
            int y = (getHeight() - sortIcon.getIconHeight()) / 2;
            sortIcon.paintIcon(this, g, x, y);
            if (filterIcon != null) {
                // L'entonnoir occupe la zone juste à gauche de celle du tri
                filterIcon.paintIcon(this, g,
                        zoneLeft - HTable.FILTER_ICON_ZONE_WIDTH
                                + (HTable.FILTER_ICON_ZONE_WIDTH - filterIcon.getIconWidth()) / 2,
                        (getHeight() - filterIcon.getIconHeight()) / 2);
            }
        }

    }

    /**
     * Renderer principal des cellules.
     *
     * Il est appelé par paintCell() avec les dimensions réelles de la zone à
     * peindre (qui peut couvrir plusieurs cellules si fusion). Il lit le
     * HTableCellModel pour appliquer couleur, alignement et marges, puis
     * délègue le dessin du texte à paintCellText() pour gérer la rotation.
     */
    private class ModernCellRenderer extends DefaultTableCellRenderer {

        @Override
        public Component getTableCellRendererComponent(JTable jTable, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {

            super.getTableCellRendererComponent(jTable, value, isSelected, hasFocus, row, column);

            if (!(jTable instanceof HTable)) {
                setBackground(Color.WHITE);
                setFont(new Font("Segoe UI", Font.PLAIN, 13));
                return this;
            }

            HTable t = (HTable) jTable;
            HTableStyle style = t.getTableStyle();

            // Police et couleur de texte par défaut depuis le style
            if (style != null) {
                setFont(style.getCellFont());
                setForeground(style.getCellForeground());
            }

            setOpaque(true);

            // ── Couleur de fond ──────────────────────────────────────────────
            // Priorité : couleur cellule custom > highlight > hover > sélection
            //            > bande de couleur (colonnes) > alternance de lignes
            setBackground(HTableColorResolver.resolveCellBackground(t, style, row, column));

            // ── Couleur de texte custom ──────────────────────────────────────
            CellStyle cellModel = t.getCellStyle(row, column);
            if (cellModel != null && cellModel.hasForeground()) {
                setForeground(cellModel.getForeground());
            }

            // ── Focus ────────────────────────────────────────────────────────
            boolean isFocused = (row == t.getFocusedRow() && column == t.getFocusedColumn());
            if (isFocused) {
                setFont(getFont().deriveFont(Font.BOLD));
            }

            // Les marges et l'alignement sont appliqués dans paintCell()
            // via les infos du CellStyle — pas ici, pour que la zone de
            // peinture soit correcte même en cas de fusion.
            setBorder(BorderFactory.createEmptyBorder());

            return this;
        }
    }

    /**
     * HTableBorderPainter — dessin des bordures personnalisées par côté, pour
     * une cellule normale/fusionnée (via son HSuperTableCellModel) ou pour une
     * sous-cellule interne. Un seul mécanisme de dessin, appliqué aux deux cas.
     */
    public final class HTableBorderPainter {

        private HTableBorderPainter() {
        }

        public static BasicStroke createStroke(float thickness, int style) {
            if (style == HTable.BORDER_DASHED) {
                return new BasicStroke(thickness, BasicStroke.CAP_BUTT,
                        BasicStroke.JOIN_MITER, 10f, new float[]{6f, 4f}, 0f);
            }
            if (style == HTable.BORDER_DOTTED) {
                return new BasicStroke(thickness, BasicStroke.CAP_ROUND,
                        BasicStroke.JOIN_ROUND, 10f, new float[]{1f, 4f}, 0f);
            }
            return new BasicStroke(thickness);
        }

        /**
         * Dessine les bordures définies dans un CellStyle sur le périmètre du
         * rectangle donné.
         *
         * @param g2
         * @param m
         * @param rect
         */
        public static void paintBorders(Graphics2D g2, CellStyle m, Rectangle rect) {
            if (m == null || !m.hasAnyBorder()) {
                return;
            }
            if (m.hasBorderTop()) {
                g2.setColor(m.getBorderTopColor());
                g2.setStroke(createStroke(m.getBorderTopThickness(), m.getBorderTopStyle()));
                g2.drawLine(rect.x, rect.y, rect.x + rect.width, rect.y);
            }
            if (m.hasBorderBottom()) {
                g2.setColor(m.getBorderBottomColor());
                g2.setStroke(createStroke(m.getBorderBottomThickness(), m.getBorderBottomStyle()));
                g2.drawLine(rect.x, rect.y + rect.height, rect.x + rect.width, rect.y + rect.height);
            }
            if (m.hasBorderLeft()) {
                g2.setColor(m.getBorderLeftColor());
                g2.setStroke(createStroke(m.getBorderLeftThickness(), m.getBorderLeftStyle()));
                g2.drawLine(rect.x, rect.y, rect.x, rect.y + rect.height);
            }
            if (m.hasBorderRight()) {
                g2.setColor(m.getBorderRightColor());
                g2.setStroke(createStroke(m.getBorderRightThickness(), m.getBorderRightStyle()));
                g2.drawLine(rect.x + rect.width, rect.y, rect.x + rect.width, rect.y + rect.height);
            }
            g2.setStroke(new BasicStroke(1f));
        }

        /**
         * Bordures custom d'une cellule normale ou fusionnée (row, col), via
         * son CellStyle.
         *
         * @param g2
         * @param t
         * @param row
         * @param col
         */
        public static void paintCellBorders(Graphics2D g2, HTable t, int row, int col) {
            int modelRow = t.toModelRow(row);
            int modelCol = t.toModelColumn(col);
            if (modelRow < 0 || modelCol < 0 || t.getStructureModel().isAbsorbed(modelRow, modelCol)) {
                return;
            }
            CellStyle cModel = t.getCellStyle(row, col);
            if (cModel == null || !cModel.hasAnyBorder()) {
                return;
            }
            Rectangle rect = TableGeometry.getCellBounds(t, row, col);
            paintBorders(g2, cModel, rect);
        }

        /**
         * Bordures custom des deux sous-cellules d'un noeud subdivisé déjà
         * décomposée en rectangles.
         *
         * @param g2
         * @param first
         * @param firstRect
         * @param second
         * @param secondRect
         */
        public static void paintInternalBorders(Graphics2D g2, CellNode first, Rectangle firstRect,
                                                CellNode second, Rectangle secondRect) {
            if (first != null) {
                paintBorders(g2, first.getStyle(), firstRect);
            }
            if (second != null) {
                paintBorders(g2, second.getStyle(), secondRect);
            }
        }
    }

    /**
     * HTableColorResolver — détermine la couleur de fond de base d'une cellule
     * (priorités : custom > ligne/colonne mise en valeur > bandes > alternance)
     * et la superposition d'état interactif à peindre par-dessus (surbrillance,
     * survol, sélection). Logique auparavant dupliquée entre ModernCellRenderer
     * et HBasicTableUI.paintCellStructure.
     */
    public final class HTableColorResolver {

        private HTableColorResolver() {
        }

        public static Color resolveCellBackground(HTable t, HTableStyle style,
                                                  int row, int col) {
            CellStyle cModel = t.getCellStyle(row, col);

            if (cModel != null && cModel.hasBackground()) {
                return cModel.getBackground();
            }

            if (style == null) {
                return Color.WHITE;
            }

            // Dernière ligne du MODÈLE : un filtre ne doit pas déplacer le style « total »
            if (t.isTotalRowEnabled()
                    && t.convertRowIndexToModel(row) == t.getModel().getRowCount() - 1) {
                return style.getTotalRowBackground();
            }

            if (t.isFirstColumnHighlighted() && col == 0) {
                return style.getFirstColumnBackground();
            }
            if (t.isLastColumnHighlighted() && col == t.getColumnCount() - 1) {
                return style.getLastColumnBackground();
            }
            if (t.isBandedColumns()) {
                return (col % 2 == 0) ? style.getCellBackground()
                        : style.getCellAlternateBackground();
            }
            if (t.isBandedRows()) {
                return (row % 2 == 0) ? style.getCellBackground()
                        : style.getCellAlternateBackground();
            }
            return style.getCellBackground();
        }

        public static Color resolveSelectionOverlay(HTable t, HTableStyle style,
                                                    int row, int col) {

            if (row == t.getHighlightedRow()) {
                return style != null ? style.getHighlightBackground()
                        : new Color(13, 110, 253, 40);
            }
            if (row == t.getHoveredRow()) {
                return style != null ? style.getHoverBackground()
                        : new Color(13, 110, 253, 20);
            }
            if (t.isCellSelected(row, col)) {
                return style != null
                        ? new Color(
                        style.getSelectionBackground().getRed(),
                        style.getSelectionBackground().getGreen(),
                        style.getSelectionBackground().getBlue(),
                        70)
                        : new Color(13, 110, 253, 70);
            }

            return null;
        }
    }

    /**
     * HTableTextPainter — rendu du texte d'une cellule : alignement, marges,
     * direction (horizontal ou pivoté), troncature. Reçoit un rectangle et un
     * modèle déjà résolus — ignore tout de la fusion ou de la subdivision.
     */
    public final class HTableTextPainter {

        private static final int CELL_PADDING_H = 12;
        private static final int CELL_PADDING_V = 6;

        private HTableTextPainter() {
        }

        public static void paintCellText(Graphics2D g2, HTable t, CellStyle cModel,
                                         HTableStyle style, Rectangle rect, String text,
                                         int row, int col) {

            Font font = (style != null) ? style.getCellFont()
                    : new Font("Segoe UI", Font.PLAIN, 13);

            if (row == t.getFocusedRow() && col == t.getFocusedColumn()) {
                font = font.deriveFont(Font.BOLD);
            }

            Color fg = Color.BLACK;
            if (cModel.hasForeground()) {
                fg = cModel.getForeground();
            } else if (style != null) {
                fg = style.getCellForeground();
            }

            Insets margins;
            if (cModel.hasCustomMargins()) {
                margins = cModel.getMargins();
            } else {
                margins = t.getDefaultCellMargins();
                if (margins == null) {
                    margins = new Insets(CELL_PADDING_V, CELL_PADDING_H, CELL_PADDING_V, CELL_PADDING_H);
                }
            }

            int contentX = rect.x + margins.left;
            int contentY = rect.y + margins.top;
            int contentW = rect.width - margins.left - margins.right;
            int contentH = rect.height - margins.top - margins.bottom;
            if (contentW <= 0 || contentH <= 0) {
                return;
            }

            int hAlign = cModel.getHorizontalAlignment();
            int vAlign = cModel.getVerticalAlignment();
            int direction = cModel.getTextDirection();

            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();

            if (direction == HTable.TEXT_VERTICAL_UP || direction == HTable.TEXT_VERTICAL_DOWN) {
                paintRotatedText(g2, text, font, fg, rect, margins, hAlign, vAlign, direction);
            } else {
                paintHorizontalText(g2, text, font, fg, fm, contentX, contentY, contentW, contentH, hAlign, vAlign);
            }
        }

        private static void paintHorizontalText(Graphics2D g2, String text, Font font, Color fg,
                                                FontMetrics fm, int x, int y, int w, int h,
                                                int hAlign, int vAlign) {
            g2.setColor(fg);

            String displayText = truncateText(fm, text, w);
            int textW = fm.stringWidth(displayText);
            int textH = fm.getAscent();

            int drawX;
            drawX = switch (hAlign) {
                case SwingConstants.CENTER ->
                        x + (w - textW) / 2;
                case SwingConstants.RIGHT ->
                        x + w - textW;
                default ->
                        x;
            };

            int drawY;
            drawY = switch (vAlign) {
                case SwingConstants.TOP ->
                        y + textH;
                case SwingConstants.BOTTOM ->
                        y + h;
                default ->
                        y + (h + textH) / 2 - fm.getDescent();
            };

            g2.drawString(displayText, drawX, drawY);
        }

        private static void paintRotatedText(Graphics2D g2, String text, Font font, Color fg,
                                             Rectangle rect, Insets margins,
                                             int hAlign, int vAlign, int direction) {

            AffineTransform originalTransform = g2.getTransform();

            int cx = rect.x + rect.width / 2;
            int cy = rect.y + rect.height / 2;

            double angle = (direction == HTable.TEXT_VERTICAL_UP)
                    ? -Math.PI / 2
                    : Math.PI / 2;

            g2.translate(cx, cy);
            g2.rotate(angle);

            int availW = rect.height - margins.top - margins.bottom;
            int availH = rect.width - margins.left - margins.right;

            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            String displayText = truncateText(fm, text, availW);

            int textW = fm.stringWidth(displayText);
            int textH = fm.getAscent();

            int drawX;
            drawX = switch (hAlign) {
                case SwingConstants.CENTER ->
                        -textW / 2;
                case SwingConstants.RIGHT ->
                        availW / 2 - textW;
                default ->
                        -availW / 2;
            };

            int drawY;
            drawY = switch (vAlign) {
                case SwingConstants.TOP ->
                        -availH / 2 + textH;
                case SwingConstants.BOTTOM ->
                        availH / 2;
                default ->
                        textH / 2 - fm.getDescent();
            };

            g2.setColor(fg);
            g2.drawString(displayText, drawX, drawY);
            g2.setTransform(originalTransform);
        }

        public static String truncateText(FontMetrics fm, String text, int availableWidth) {
            if (fm.stringWidth(text) <= availableWidth) {
                return text;
            }
            String ellipsis = "…";
            int ellipsisW = fm.stringWidth(ellipsis);
            StringBuilder sb = new StringBuilder(text);

            while (sb.length() > 0 && fm.stringWidth(sb.toString()) + ellipsisW > availableWidth) {
                sb.deleteCharAt(sb.length() - 1);
            }
            return sb.toString() + ellipsis;
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 8. EN-TÊTES : CLIC, TRI ET FILTRE
    //    Zones de clic, cycle de tri, icônes.
    // ═══════════════════════════════════════════════════════════════════════════

    /** Zones cliquables d'un en-tête. */
    private enum HeaderZone {
        SORT, FILTER, NONE
    }

    /** Seul endroit qui décide sur quelle icône d'en-tête se trouve le point. */
    private HeaderZone headerZoneAt(Point point, int col) {
        Rectangle r = table.getTableHeader().getHeaderRect(col);
        int sortLeft = r.x + r.width - HTable.SORT_ICON_ZONE_WIDTH;
        if (point.x > r.x + r.width) {
            return HeaderZone.NONE;
        }
        if (point.x >= sortLeft) {
            return table.isSortingEnabled() ? HeaderZone.SORT : HeaderZone.NONE;
        }
        if (table.isFilteringEnabled() && point.x >= sortLeft - HTable.FILTER_ICON_ZONE_WIDTH) {
            return HeaderZone.FILTER;
        }
        return HeaderZone.NONE;
    }

    private void cycleSort(int viewCol) {
        if (!table.isSortingEnabled()) {
            return;
        }
        SortOrder current = table.getViewColumnSortOrder(viewCol);
        int modelCol = table.toModelColumn(viewCol);
        switch (current) {
            case UNSORTED ->
                    table.sortByColumn(modelCol, SortOrder.ASCENDING);
            case ASCENDING ->
                    table.sortByColumn(modelCol, SortOrder.DESCENDING);
            case DESCENDING ->
                    table.clearSort();
        }
    }

    /**
     * HTableHeaderController: interactions souris sur le JTableHeader :
     * renommage (double-clic), menu contextuel (clic droit), sélection de
     * colonne(s) façon Word (clic / clic-glisser en dehors des bordures de
     * redimensionnement natives).
     */
    public class HeaderHandler extends MouseAdapter {

        private static final int RESIZE_TOLERANCE = 4;

        private final HTable table;
        private int headerAnchorCol = -1;
        private int headerDragCol = -1;

        public HeaderHandler(HTable table) {
            this.table = table;
        }

        public void install(JTableHeader header) {
            header.addMouseListener(this);
            header.addMouseMotionListener(this);
        }

        public void dispose(JTableHeader header) {
            header.removeMouseListener(this);
            header.removeMouseMotionListener(this);
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            int col = table.getTableHeader().columnAtPoint(e.getPoint());
            if (col < 0) {
                return;
            }

            HeaderZone zone = headerZoneAt(e.getPoint(), col);
            if (e.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(e)
                    && zone != HeaderZone.NONE) {
                if (zone == HeaderZone.SORT) {
                    cycleSort(col);
                } else {
                    table.showFilterPopup(col);
                }
                return;
            }
            // Un double-clic sur une icône ne doit pas renommer la colonne
            if (SwingUtilities.isLeftMouseButton(e) && zone != HeaderZone.NONE) {
                return;
            }

            if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                table.startHeaderEdit(col);
            } else if (SwingUtilities.isRightMouseButton(e) && e.getClickCount() == 1) {
                HeaderContext ctx = new HeaderContext(table, col, e.getPoint());
                table.showHeaderMenu(ctx, e.getX(), e.getY());
            }
        }

        @Override
        public void mousePressed(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            if (isNearColumnHeaderBorder(e.getPoint())) {
                return;
            }
            int col = table.getTableHeader().columnAtPoint(e.getPoint());
            if (col < 0) {
                return;
            }

            if (headerZoneAt(e.getPoint(), col) != HeaderZone.NONE) {
                return; // le clic sur une icône se traite dans mouseClicked
            }

            boolean extend = e.isShiftDown();
            if (extend) {
                table.extendColumnSelectionTo(col);
            } else {
                table.selectColumn(col);
            }
            // Un seul propriétaire par geste : si le glisser sert à déplacer la
            // colonne (ColumnDragHandler), il ne doit pas aussi sélectionner les
            // colonnes survolées. Décidé à l'appui, pour rester cohérent jusqu'au
            // relâchement. L'extension de sélection passe alors par Maj+clic.
            boolean dragIsReorder = canReorderColumns(table);
            headerAnchorCol = (extend || dragIsReorder) ? -1 : col;
            headerDragCol = headerAnchorCol;
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (headerAnchorCol < 0) {
                return;
            }
            int col = table.getTableHeader().columnAtPoint(e.getPoint());
            if (col < 0 || col == headerDragCol) {
                return;
            }
            headerDragCol = col;
            table.selectColumns(headerAnchorCol, headerDragCol);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            headerAnchorCol = -1;
            headerDragCol = -1;
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            JTableHeader header = table.getTableHeader();
            header.setCursor(isNearColumnHeaderBorder(e.getPoint())
                    ? table.getRoleCursor(HCursors.Role.RESIZE_COLUMN)
                    : table.getRoleCursor(HCursors.Role.POINTER));
        }

        @Override
        public void mouseExited(MouseEvent e) {
            table.getTableHeader().setCursor(table.getRoleCursor(HCursors.Role.POINTER));
        }

        private boolean isNearColumnHeaderBorder(Point point) {
            JTableHeader header = table.getTableHeader();
            for (int col = 0; col < table.getColumnCount(); col++) {
                Rectangle r = header.getHeaderRect(col);
                if (Math.abs(point.x - (r.x + r.width)) <= RESIZE_TOLERANCE) {
                    return true;
                }
            }
            return false;
        }
    }

    private static class SortArrowIcon implements Icon {

        private final boolean ascending;
        private final Color color;

        SortArrowIcon(boolean ascending, Color color) {
            this.ascending = ascending;
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            int[] xs = {x, x + 8, x + 4};
            int[] ys = ascending ? new int[]{y + 5, y + 5, y} : new int[]{y, y, y + 5};
            g2.fillPolygon(xs, ys, 3);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 8;
        }

        @Override
        public int getIconHeight() {
            return 5;
        }
    }

    /** Entonnoir : contour si la colonne n'est pas filtrée, plein sinon. */
    private static class FilterIcon implements Icon {

        private final boolean active;
        private final Color color;

        /** Fige l'état et la couleur à dessiner. */
        FilterIcon(boolean active, Color color) {
            this.active = active;
            this.color = color;
        }

        /** Dessine l'entonnoir. */
        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            Polygon funnel = new Polygon(
                    new int[]{x, x + 10, x + 6, x + 6, x + 4, x + 4},
                    new int[]{y, y, y + 5, y + 10, y + 8, y + 5}, 6);
            if (active) {
                g2.fill(funnel);
            }
            g2.draw(funnel);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 11;
        }

        @Override
        public int getIconHeight() {
            return 11;
        }
    }

    /**
     * Icône neutre affichée sur toute colonne triable mais non triée — deux
     * petits triangles gris clair (haut + bas), visibles dès l'affichage du
     * tableau. Sans état propre : une seule instance partagée suffit.
     */
    private static class NeutralSortIcon implements Icon {

        private static final Color COLOR = new Color(190, 190, 190);

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(COLOR);
            g2.fillPolygon(new int[]{x, x + 8, x + 4}, new int[]{y + 3, y + 3, y}, 3);
            g2.fillPolygon(new int[]{x, x + 8, x + 4}, new int[]{y + 7, y + 7, y + 10}, 3);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 8;
        }

        @Override
        public int getIconHeight() {
            return 10;
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 9. DÉPLACEMENT DES COLONNES ET DES LIGNES
    // ═══════════════════════════════════════════════════════════════════════════

    // ON SAURA EXACTEMENT Où REGARDER EN CAS DE BUG CAR LES FONCTIONNALITES SONT REGROUPEES EN CLASSES
    /**
     * Vrai si un glisser sur l'en-tête déplace les colonnes. Source unique de
     * cette décision, partagée par HeaderHandler (qui s'abstient alors de
     * sélectionner pendant le glisser) et ColumnDragHandler (qui déplace).
     */
    private static boolean canReorderColumns(HTable t) {
        JTableHeader header = t.getTableHeader();
        return header != null && header.isEnabled() && t.isColumnReorderingAllowed();
    }

    // DÉPLACEMENT DES COLONNES PAR DRAG & DROP (blocs de colonnes fusionnées)
    /**
     * Réordonnancement des colonnes par glisser-déposer sur l'en-tête. Remplace
     * le drag natif de JTableHeader (désactivé dans installDefaults) : l'unité
     * déplacée est un BLOC de colonnes solidaires (reliées par des fusions) ou
     * une colonne seule (bloc de taille 1). L'en-tête du bloc flotte sous la
     * souris ; dès que le décalage dépasse la moitié de l'unité voisine, cette
     * dernière change de côté d'un seul coup, comme avec le drag natif. Un bloc
     * voisin traverse donc toujours entier : aucune fusion n'est jamais coupée.
     */
    public class ColumnDragHandler extends MouseAdapter {

        /** Tableau dont on réordonne les colonnes. */
        private final HTable table;

        /** Calque transparent posé sur l'en-tête, où flotte le bloc déplacé. */
        private final ColumnDragOverlay overlay = new ColumnDragOverlay();

        /** Vrai entre l'appui et le relâchement d'un clic gauche exploitable. */
        private boolean pressed;

        /** Vrai dès que la souris a bougé après l'appui : le bloc flotte. */
        private boolean dragging;

        /** Début de la plage VUE du bloc déplacé (inclus). */
        private int blockStart;

        /** Fin de la plage VUE du bloc déplacé (incluse). */
        private int blockEnd;

        /** Abscisse de référence : le décalage du bloc vaut souris - grabX. */
        private int grabX;

        /** Décalage visuel courant du bloc par rapport à son emplacement (px). */
        private int distance;

        public ColumnDragHandler(HTable table) {
            this.table = table;
        }

        /** Branche le contrôleur et son calque sur l'en-tête. */
        public void install(JTableHeader header) {
            header.addMouseListener(this);
            header.addMouseMotionListener(this);
            header.add(overlay);
        }

        /** Débranche le contrôleur et retire son calque de l'en-tête. */
        public void dispose(JTableHeader header) {
            header.removeMouseListener(this);
            header.removeMouseMotionListener(this);
            header.remove(overlay);
        }

        /**
         * Prépare un éventuel drag : on ignore les appuis sur la zone de
         * redimensionnement et sur l'icône de tri, qui ont leur propre logique.
         */
        @Override
        public void mousePressed(MouseEvent e) {
            pressed = false;
            dragging = false;
            JTableHeader header = table.getTableHeader();
            if (!canReorderColumns(table) || !SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            if (headerHandler != null && headerHandler.isNearColumnHeaderBorder(e.getPoint())) {
                return;
            }
            int col = header.columnAtPoint(e.getPoint());
            if (col < 0 || headerZoneAt(e.getPoint(), col) != HeaderZone.NONE) {
                return;
            }
            int[] block = TableStructureIntegrity.getColumnBlockRange(table, col);
            blockStart = block[0];
            blockEnd = block[1];
            grabX = e.getX();
            distance = 0;
            pressed = true;
        }

        /**
         * Fait suivre le bloc à la souris, et échange le bloc avec ses voisins
         * tant que le décalage dépasse la moitié de leur largeur.
         */
        @Override
        public void mouseDragged(MouseEvent e) {
            if (!pressed) {
                return;
            }
            JTableHeader header = table.getTableHeader();
            dragging = true;
            distance = e.getX() - grabX;
            // Plusieurs échanges possibles si la souris a filé d'un coup
            while (swapWithNeighborIfNeeded(header)) {
                // chaque passage avance le bloc : la boucle se termine au bord du tableau
            }
            distance = clampDistance(header, distance);
            overlay.refresh(header);
        }

        /** Fin du drag : le bloc se pose dans son emplacement actuel. */
        @Override
        public void mouseReleased(MouseEvent e) {
            if (dragging) {
                dragging = false;
                overlay.setVisible(false);
                table.getTableHeader().repaint();
            }
            pressed = false;
        }

        /**
         * Échange le bloc avec l'unité voisine (colonne seule ou bloc entier)
         * si le décalage dépasse la moitié de sa largeur. Recale ensuite le
         * point de saisie pour que le bloc reste sous la souris.
         *
         * @return vrai si un échange a eu lieu
         */
        private boolean swapWithNeighborIfNeeded(JTableHeader header) {
            int dir = Integer.signum(distance); // sens à l'écran : -1 gauche, +1 droite
            if (dir == 0) {
                return false;
            }
            boolean leftToRight = header.getComponentOrientation().isLeftToRight();
            int step = leftToRight ? dir : -dir; // sens en indices vue
            int neighbor = step > 0 ? blockEnd + 1 : blockStart - 1;
            if (neighbor < 0 || neighbor >= table.getColumnCount()) {
                return false;
            }
            int[] unit = TableStructureIntegrity.getColumnBlockRange(table, neighbor);
            if (unit[1] >= blockStart && unit[0] <= blockEnd) {
                return false; // plages incohérentes : on ne touche à rien
            }
            int unitWidth = widthOf(unit[0], unit[1]);
            if (Math.abs(distance) <= unitWidth / 2) {
                return false;
            }
            moveUnitAcrossBlock(unit, step);
            grabX += dir * unitWidth;
            distance -= dir * unitWidth;
            return true;
        }

        /**
         * Fait passer l'unité voisine de l'autre côté du bloc, en une seule
         * opération atomique (voir HTable.runColumnReorder), puis met à jour la
         * plage du bloc.
         *
         * @param unit plage VUE de l'unité voisine
         * @param step sens du voisin en indices vue (+1 : après le bloc)
         */
        private void moveUnitAcrossBlock(int[] unit, int step) {
            TableColumnModel columnModel = table.getColumnModel();
            int count = unit[1] - unit[0] + 1;
            int start = blockStart;
            int end = blockEnd;
            table.runColumnReorder(() -> {
                for (int i = 0; i < count; i++) {
                    if (step > 0) {
                        // voisin à droite : ses colonnes passent devant le bloc, dans l'ordre
                        columnModel.moveColumn(unit[0] + i, start + i);
                    } else {
                        // voisin à gauche : ses colonnes passent derrière le bloc, en partant de la dernière
                        columnModel.moveColumn(unit[1] - i, end - i);
                    }
                }
            });
            blockStart += step * count;
            blockEnd += step * count;
        }

        /** Largeur cumulée des colonnes VUE de a à b (incluses). */
        private int widthOf(int a, int b) {
            TableColumnModel columnModel = table.getColumnModel();
            int width = 0;
            for (int c = a; c <= b; c++) {
                width += columnModel.getColumn(c).getWidth();
            }
            return width;
        }

        /** Emplacement du bloc dans l'en-tête (indépendant du sens d'écriture). */
        private Rectangle slotRect(JTableHeader header) {
            return header.getHeaderRect(blockStart).union(header.getHeaderRect(blockEnd));
        }

        /** Garde le bloc entre les bords gauche et droit de l'ensemble des colonnes. */
        private int clampDistance(JTableHeader header, int value) {
            Rectangle slot = slotRect(header);
            Rectangle all = header.getHeaderRect(0)
                    .union(header.getHeaderRect(table.getColumnCount() - 1));
            int min = all.x - slot.x;
            int max = (all.x + all.width) - (slot.x + slot.width);
            return Math.max(min, Math.min(max, value));
        }

        /**
         * Calque transparent à la souris, qui efface l'emplacement libéré par le
         * bloc et peint ses en-têtes décalés de la distance de drag.
         */
        private class ColumnDragOverlay extends JComponent {

            /** Sert à peindre les composants de rendu d'en-tête. */
            private final CellRendererPane rendererPane = new CellRendererPane();

            ColumnDragOverlay() {
                setOpaque(false);
                setVisible(false);
                add(rendererPane);
            }

            /** Laisse passer tous les événements souris vers l'en-tête. */
            @Override
            public boolean contains(int x, int y) {
                return false;
            }

            /** Recale le calque sur l'en-tête, l'affiche et demande un repaint. */
            void refresh(JTableHeader header) {
                setBounds(0, 0, header.getWidth(), header.getHeight());
                setVisible(true);
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (!dragging) {
                    return;
                }
                JTableHeader header = table.getTableHeader();
                TableColumnModel columnModel = table.getColumnModel();
                Graphics2D g2 = (Graphics2D) g.create();

                // Emplacement libéré : fond d'en-tête, comme le drag natif
                Rectangle slot = slotRect(header);
                g2.setColor(header.getBackground());
                g2.fillRect(slot.x, slot.y, slot.width, slot.height);

                // En-têtes du bloc, décalés de la distance de drag
                for (int c = blockStart; c <= blockEnd; c++) {
                    TableColumn column = columnModel.getColumn(c);
                    TableCellRenderer renderer = column.getHeaderRenderer() != null
                            ? column.getHeaderRenderer() : header.getDefaultRenderer();
                    Component cell = renderer.getTableCellRendererComponent(
                            table, column.getHeaderValue(), false, false, -1, c);
                    Rectangle r = header.getHeaderRect(c);
                    rendererPane.paintComponent(g2, cell, this,
                            r.x + distance, r.y, r.width, r.height, true);
                }
                g2.dispose();
            }
        }
    }

    // DÉPLACEMENT DES LIGNES PAR APPUI LONG (blocs de lignes fusionnées)
    /**
     * Déplacement de lignes par appui long : l'utilisateur maintient le clic sur
     * une ligne sans bouger ; après le délai (2 s par défaut) le curseur devient
     * « flèches croisées » et le bloc de lignes se détache : il flotte sous la
     * souris pendant que les lignes voisines lui cèdent la place, une unité à la
     * fois (une ligne seule, ou un bloc de lignes reliées par des fusions, qui
     * traverse toujours entier). Chaque échange déplace réellement les données
     * (voir HTable.moveRows). Appelé par TableMouseHandler, comme les autres
     * handlers : aucun listener propre.
     */
    public class RowDragHandler {

        /** Couleur du liseré du bloc détaché. */
        private static final Color ACCENT = new Color(13, 110, 253);

        /** Tableau dont on réordonne les lignes. */
        private final HTable table;

        /** Calque transparent posé sur le tableau, où flotte le bloc détaché. */
        private final RowDragOverlay overlay = new RowDragOverlay();

        /** Déclencheur historique, gardé à part pour setHoldDelay. */
        private final LongPressRowDragTrigger longPress;

        /** Façons de démarrer un drag, consultées dans l'ordre. */
        private List<RowDragTrigger> triggers = List.of();

        /** Vrai quand un drag est en cours : le bloc flotte. */
        private boolean active;

        /** Dernière ordonnée connue de la souris (coordonnées du tableau). */
        private int lastMouseY;

        /** Première ligne du bloc détaché (indices du tableau). */
        private int blockStart;

        /** Dernière ligne du bloc détaché. */
        private int blockEnd;

        /** Ordonnée de référence : le décalage du bloc vaut souris - grabY. */
        private int grabY;

        /** Décalage visuel courant du bloc par rapport à son emplacement (px). */
        private int distance;

        /** Cliché du bloc au moment du détachement, repeint tel quel pendant le drag. */
        private BufferedImage snapshot;

        /** Viewport du tableau, dont on change le mode de défilement pendant le drag. */
        private JViewport viewport;

        /** Mode de défilement du viewport avant le drag, à rétablir ensuite. */
        private int savedScrollMode;

        public RowDragHandler(HTable table) {
            this.table = table;
            this.longPress = new LongPressRowDragTrigger(this);
        }

        /** Déclencheurs actifs. Point d'extension pour en ajouter ou en retirer. */
        protected List<RowDragTrigger> createTriggers() {
            return List.of(longPress, new LeftEdgeRowDragTrigger(this, table));
        }

        /** Pose le calque sur le tableau et crée les déclencheurs. */
        public void install() {
            triggers = createTriggers();
            table.add(overlay);
        }

        /** Arrête tout drag en cours et retire le calque. */
        public void dispose() {
            cancelPending();
            if (active) {
                finish();
            }
            table.remove(overlay);
        }

        /** Règle la durée de l'appui long (ms), par exemple pour l'accessibilité. */
        public void setHoldDelay(int millis) {
            longPress.setHoldDelay(millis);
        }

        /** Vrai tant qu'un bloc de lignes est détaché. */
        public boolean isActive() {
            return active;
        }

        /** Vrai si un déplacement peut démarrer en ce point. */
        public boolean canStartDrag(Point point) {
            return !active
                    && table.getInteractionMode() == HTable.MODE_NORMAL
                    && table.isRowReorderAvailable()
                    && table.rowAtPoint(point) >= 0;
        }

        /** Vrai si un déclencheur a pris l'appui pour lui. */
        public boolean interceptPress(MouseEvent e) {
            for (RowDragTrigger trigger : triggers) {
                if (trigger.interceptPress(e)) {
                    return true;
                }
            }
            return false;
        }

        public void handleMouseMoved(MouseEvent e) {
            triggers.forEach(trigger -> trigger.mouseMoved(e));
        }

        public void handleMouseExited(MouseEvent e) {
            triggers.forEach(trigger -> trigger.mouseExited(e));
        }

        public void paintTriggers(Graphics2D g) {
            triggers.forEach(trigger -> trigger.paint(g));
        }

        /** Appui : chaque déclencheur repart de zéro et décide s'il s'arme. */
        public void handleMousePressed(MouseEvent e) {
            cancelPending();
            for (RowDragTrigger trigger : triggers) {
                trigger.mousePressed(e);
            }
        }

        /**
         * Glissement : sans drag actif, les déclencheurs en attente décident.
         * Une fois le bloc détaché, il suit la souris et échange sa place avec
         * ses voisins.
         *
         * @return vrai si l'événement est consommé (pas de sélection par glisser)
         */
        public boolean handleMouseDragged(MouseEvent e) {
            if (!active) {
                boolean consumed = false;
                for (RowDragTrigger trigger : triggers) {
                    consumed |= trigger.mouseDragged(e);
                }
                return consumed;
            }
            lastMouseY = e.getY();
            distance = lastMouseY - grabY;
            // Plusieurs échanges possibles si la souris a filé d'un coup
            while (swapWithNeighborIfNeeded()) {
                // chaque passage avance le bloc : la boucle s'arrête au bord du tableau
            }
            distance = clampDistance(distance);
            table.scrollRectToVisible(new Rectangle(0, Math.max(0, lastMouseY - 24), 1, 48));
            overlay.refresh();
            return true;
        }

        /**
         * Relâchement : pose le bloc à son emplacement actuel.
         *
         * @return vrai si un drag était actif (le relâchement est alors consommé)
         */
        public boolean handleMouseReleased(MouseEvent e) {
            boolean wasActive = active;
            cancelPending();
            if (active) {
                finish();
            }
            return wasActive;
        }

        /** Abandonne les attentes des déclencheurs sans toucher à un drag actif. */
        private void cancelPending() {
            triggers.forEach(RowDragTrigger::cancel);
        }

        /**
         * Détache le bloc de lignes situé sous anchor et le fait flotter.
         *
         * @param anchor point qui désigne la ligne à saisir
         * @param mouseY ordonnée actuelle de la souris
         * @return vrai si le drag a démarré
         */
        public boolean startDrag(Point anchor, int mouseY) {
            if (!canStartDrag(anchor) || table.isResizingRow() || table.isResizingCol()
                    || (table.isEditing() && !table.getCellEditor().stopCellEditing())) {
                return false;
            }

            cancelPending(); // aucun déclencheur ne doit rester armé pendant le drag

            int[] block = TableStructureIntegrity.getRowBlockRange(table, table.rowAtPoint(anchor));
            blockStart = block[0];
            blockEnd = block[1];
            table.clearSelection(); // le bloc flotte sans surbrillance de sélection
            table.setHoveredRow(-1); // le survol n'a plus de sens : les lignes vont bouger sous la souris
            snapshot = captureSnapshot();
            lastMouseY = mouseY;
            grabY = mouseY;
            distance = 0;
            active = true;

            // Le défilement par copie de pixels laisserait des traces du calque
            viewport = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, table);
            if (viewport != null) {
                savedScrollMode = viewport.getScrollMode();
                viewport.setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
            }
            table.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            overlay.refresh();
            return true;
        }

        /** Fin du drag : on retire le calque, le curseur et le cliché. */
        private void finish() {
            active = false;
            snapshot = null;
            overlay.setVisible(false);
            table.setHoveredRow(-1); // recalculé au prochain mouvement de la souris
            table.setCursor(table.getRoleCursor(table.roleForInteractionMode()));
            if (viewport != null) {
                viewport.setScrollMode(savedScrollMode);
                viewport = null;
            }
            table.refreshUI();
        }

        /**
         * Échange le bloc avec l'unité voisine (ligne seule ou bloc entier) si
         * le décalage dépasse la moitié de sa hauteur : les données sont
         * réellement déplacées, puis le point de saisie est recalé pour que le
         * bloc reste sous la souris.
         *
         * @return vrai si un échange a eu lieu
         */
        private boolean swapWithNeighborIfNeeded() {
            int dir = Integer.signum(distance); // -1 vers le haut, +1 vers le bas
            if (dir == 0) {
                return false;
            }
            int neighbor = dir > 0 ? blockEnd + 1 : blockStart - 1;
            if (neighbor < 0 || neighbor >= table.getRowCount()) {
                return false;
            }
            int[] unit = TableStructureIntegrity.getRowBlockRange(table, neighbor);
            if (unit[1] >= blockStart && unit[0] <= blockEnd) {
                return false; // plages incohérentes : on ne touche à rien
            }
            int unitHeight = heightOf(unit[0], unit[1]);
            if (Math.abs(distance) <= unitHeight / 2) {
                return false;
            }
            int count = unit[1] - unit[0] + 1;
            int to = dir > 0 ? blockStart + count : blockStart - count;
            if (!table.moveRows(blockStart, blockEnd, to)) {
                return false;
            }
            blockStart += dir * count;
            blockEnd += dir * count;
            grabY += dir * unitHeight;
            distance -= dir * unitHeight;
            return true;
        }

        /** Hauteur cumulée des lignes a à b (incluses). */
        private int heightOf(int a, int b) {
            int height = 0;
            for (int r = a; r <= b; r++) {
                height += table.getRowHeight(r);
            }
            return height;
        }

        /** Emplacement actuel du bloc dans le tableau (toute la largeur). */
        private Rectangle slotRect() {
            Rectangle first = table.getCellRect(blockStart, 0, true);
            Rectangle last = table.getCellRect(blockEnd, 0, true);
            return new Rectangle(0, first.y, table.getWidth(), last.y + last.height - first.y);
        }

        /** Garde le bloc entre le haut de la première ligne et le bas de la dernière. */
        private int clampDistance(int value) {
            Rectangle slot = slotRect();
            Rectangle top = table.getCellRect(0, 0, true);
            Rectangle bottom = table.getCellRect(table.getRowCount() - 1, 0, true);
            int min = top.y - slot.y;
            int max = (bottom.y + bottom.height) - (slot.y + slot.height);
            return Math.max(min, Math.min(max, value));
        }

        /**
         * Photographie le bloc tel que le tableau le peint (fusions,
         * subdivisions, styles). Pris à la résolution de l'écran pour rester net
         * sur les affichages à échelle supérieure à 100 %.
         */
        private BufferedImage captureSnapshot() {
            Rectangle slot = slotRect();
            GraphicsConfiguration gc = table.getGraphicsConfiguration();
            double scale = gc != null ? gc.getDefaultTransform().getScaleX() : 1.0;
            BufferedImage image = new BufferedImage(
                    Math.max(1, (int) Math.ceil(slot.width * scale)),
                    Math.max(1, (int) Math.ceil(slot.height * scale)),
                    BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            g.scale(scale, scale);
            g.translate(-slot.x, -slot.y);
            g.setClip(slot);
            table.paint(g);
            g.dispose();
            return image;
        }

        /**
         * Calque transparent à la souris : il grise l'emplacement libéré par le
         * bloc et peint le cliché du bloc décalé de la distance de drag, avec un
         * liseré et une ombre légère pour le montrer détaché.
         */
        private class RowDragOverlay extends JComponent {

            RowDragOverlay() {
                setOpaque(false);
                setVisible(false);
            }

            /** Laisse passer tous les événements souris vers le tableau. */
            @Override
            public boolean contains(int x, int y) {
                return false;
            }

            /** Recale le calque sur le tableau, l'affiche et demande un repaint. */
            void refresh() {
                setBounds(0, 0, table.getWidth(), table.getHeight());
                setVisible(true);
                repaint();
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (!active || snapshot == null) {
                    return;
                }
                Graphics2D g2 = (Graphics2D) g.create();
                Rectangle slot = slotRect();

                // Emplacement libéré : un puits légèrement grisé
                g2.setColor(table.getBackground());
                g2.fillRect(slot.x, slot.y, slot.width, slot.height);
                g2.setColor(new Color(0, 0, 0, 20));
                g2.fillRect(slot.x, slot.y, slot.width, slot.height);

                // Ombre légère autour du bloc détaché
                int y = slot.y + distance;
                for (int i = 1; i <= 4; i++) {
                    g2.setColor(new Color(0, 0, 0, 26 - i * 5));
                    g2.drawRect(slot.x - i, y - i, slot.width - 1 + 2 * i, slot.height - 1 + 2 * i);
                }

                // Le bloc lui-même, puis son liseré
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.drawImage(snapshot, slot.x, y, slot.width, slot.height, null);
                g2.setColor(ACCENT);
                g2.drawRect(slot.x, y, slot.width - 1, slot.height - 1);
                g2.dispose();
            }
        }
    }


    // ═══════════════════════════════════════════════════════════════════════════
    // 10. INTERACTIONS DANS LE TABLEAU
    //    Souris, cellules internes, redimensionnement, sélection.
    // ═══════════════════════════════════════════════════════════════════════════

    private static class TableMouseHandler implements MouseInputListener {

        private final HTable table;
        private final SelectionHandler selectionHandler;
        private final ResizeHandler resizeHandler;
        private final InternalCellHandler internalCellHandler;
        private Component dispatchComponent;
        private final RowDragHandler rowDragHandler;

        TableMouseHandler(HTable table, SelectionHandler selectionHandler,
                          ResizeHandler resizeHandler, InternalCellHandler internalCellHandler,
                          RowDragHandler rowDragHandler) {
            this.table = table;
            this.selectionHandler = selectionHandler;
            this.resizeHandler = resizeHandler;
            this.internalCellHandler = internalCellHandler;
            this.rowDragHandler = rowDragHandler;
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            if (internalCellHandler.tryHandleErase(e)) {
                return;
            }
            if (SwingUtilities.isRightMouseButton(e)) {
                int[] resolved = table.resolvePoint(e.getPoint());
                int row = resolved[0];
                int col = resolved[1];
                if (row >= 0 && col >= 0) {
                    handleRightClick(row, col, e.getPoint());
                }
            }
        }

        private void handleRightClick(int row, int col, Point mousePos) {
            if (!isValidCell(row, col)) {
                return;
            }

            selectionHandler.ensureAnchorFor(row, col);
            table.setFocusedCell(row, col);

            InternalCellHit internalHit = TableGeometry.getInternalCellAt(table, mousePos);
            if (internalHit != null && internalHit.isSubCell()) {
                table.setFocusedInternalCell(internalHit);
                table.setSelectedInternalCell(internalHit);
            }

            TableContext ctx = new TableContext(table, row, col, internalHit, mousePos);
            table.showContextMenu(ctx, mousePos.x, mousePos.y);
        }

        @Override
        public void mousePressed(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }
            table.requestFocusInWindow();

            if (internalCellHandler.handleDrawModePress(e)) {
                return;
            }

            int[] resolved = table.resolvePoint(e.getPoint());
            int row = resolved[0];
            int col = resolved[1];
            if (row < 0 || col < 0) {
                return;
            }

            if (table.getInteractionMode() == HTable.MODE_NORMAL
                    && resizeHandler.handleMousePressed(e)) {
                return;
            }

            if (rowDragHandler.interceptPress(e)) {
                return; // drag démarré : ni sélection ni édition
            }

            if (internalCellHandler.tryHandleDoublePress(e)) {
                return;
            }

            if (e.getClickCount() == 2 && startEditing(row, col, e)) {
                return;
            }

            internalCellHandler.updateInternalFocusOnPress(e.getPoint());
            selectionHandler.handleSingleClick(row, col, e);

            if (e.getClickCount() == 1) {
                startEditing(row, col, e);
            }
            rowDragHandler.handleMousePressed(e); // arme l'appui long (déplacement de lignes)

        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }

            if (rowDragHandler.handleMouseDragged(e)) {
                return; // le bloc de lignes détaché suit la souris : pas de sélection par glisser
            }

            if (resizeHandler.handleMouseDragged(e)) {
                return;
            }
            if (internalCellHandler.handleDrawModeDrag(e)) {
                return;
            }

            int x = Math.max(0, Math.min(e.getX(), table.getWidth() - 1));
            int y = Math.max(0, Math.min(e.getY(), table.getHeight() - 1));
            int[] resolved = table.resolvePoint(new Point(x, y));
            int row = resolved[0];
            int col = resolved[1];
            if (row < 0 || col < 0) {
                return;
            }

            selectionHandler.handleDrag(row, col);
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) {
                return;
            }

            if (rowDragHandler.handleMouseReleased(e)) {
                dispatchComponent = null; // l'éditeur a été arrêté à l'activation
                return;
            }

            if (dispatchComponent != null) {
                Component target = dispatchComponent;
                dispatchComponent = null;
                target.dispatchEvent(SwingUtilities.convertMouseEvent(table, e, target));
                return;
            }

            if (resizeHandler.handleMouseReleased(e)) {
                return;
            }
            if (internalCellHandler.handleDrawModeRelease()) {
                return;
            }
            selectionHandler.handleRelease();
        }

        @Override
        public void mouseMoved(MouseEvent e) {

            if (table.getInteractionMode() == HTable.MODE_NORMAL) {
                resizeHandler.detectResize(e.getPoint());
            } else {
                table.updateRole(table.roleForInteractionMode());
            }

            if (table.getResizeRowIndex() < 0 && table.getResizeColIndex() < 0) {
                if (table.hasSelection()) {
                    if (table.getHoveredRow() >= 0) {
                        table.setHoveredRow(-1);
                    }
                    if (table.getHoveredInternalCell() != null) {
                        table.setHoveredInternalCell(null);
                    }
                } else {
                    int[] resolved = table.resolvePoint(e.getPoint());
                    int row = resolved[0];
                    if (row != table.getHoveredRow()) {
                        table.setHoveredRow(row);
                    }
                    InternalCellHit hit = TableGeometry.getInternalCellAt(table, e.getPoint());
                    table.setHoveredInternalCell(hit);
                }
            }

            rowDragHandler.handleMouseMoved(e); // après detectResize, prioritaire
        }

        @Override
        public void mouseEntered(MouseEvent e) {
        }

        @Override
        public void mouseExited(MouseEvent e) {
            rowDragHandler.handleMouseExited(e);
        }

        private boolean isValidCell(int row, int col) {
            return row >= 0 && row < table.getRowCount()
                    && col >= 0 && col < table.getColumnCount();
        }

        private boolean startEditing(int row, int col, MouseEvent e) {
            if (!table.isCellEditable(row, col)) {
                return false;
            }
            if (e.getClickCount() == 1
                    && (e.isShiftDown() || e.isControlDown() || !isPlainCell(row, col))) {
                return false;
            }
            TableCellEditor editor = table.getCellEditor(row, col);
            if (editor == null || !editor.isCellEditable(e)) {
                return false;
            }
            if (!table.editCellAt(row, col, e)) {
                return false;
            }
            repostPress(e);
            return true;
        }

        private boolean isPlainCell(int row, int col) {
            int modelRow = table.toModelRow(row);
            int modelCol = table.toModelColumn(col);
            if (modelRow < 0 || modelCol < 0) {
                return false;
            }
            CellStructureModel model = table.getStructureModel();
            return model.getMergeAt(modelRow, modelCol) == null
                    && model.getCellNode(modelRow, modelCol).isLeaf();
        }

        private void repostPress(MouseEvent e) {
            Component editorComp = table.getEditorComponent();
            if (editorComp == null) {
                return;
            }
            Point p = SwingUtilities.convertPoint(table, e.getPoint(), editorComp);
            Component target = SwingUtilities.getDeepestComponentAt(editorComp, p.x, p.y);
            if (target == null) {
                return;
            }
            target.dispatchEvent(SwingUtilities.convertMouseEvent(table, e, target));
            dispatchComponent = target;
        }

    }

    /**
     * Tout ce qui concerne les sous-cellules internes (subdivisions) : mode
     * crayon, mode gomme, suivi du hit-testing au clic, navigation clavier
     * entre sous-cellules. Extrait de HSuperTableController.
     */
    public class InternalCellHandler {

        private final HTable table;

        private int drawStartX = -1;
        private int drawStartY = -1;
        private int drawEndX = -1;
        private int drawEndY = -1;
        private boolean isDrawing = false;

        private Component activeSubCellEditorComponent;
        private InternalCellHit activeSubCellEditorHit;

        public InternalCellHandler(HTable table) {
            this.table = table;
        }

        // ── État exposé pour le rendu (HBasicTableUI.paintDrawPreview) ────────
        public int getDrawStartX() {
            return drawStartX;
        }

        public int getDrawStartY() {
            return drawStartY;
        }

        public int getDrawEndX() {
            return drawEndX;
        }

        public int getDrawEndY() {
            return drawEndY;
        }

        public boolean isDrawing() {
            return isDrawing;
        }

        // ── Mode gomme ─────────────────────────────────────────────────────────
        public boolean tryHandleErase(MouseEvent e) {
            if (table.getInteractionMode() != HTable.MODE_ERASE
                    || !SwingUtilities.isLeftMouseButton(e)) {
                return false;
            }
            Point point = e.getPoint();
            InternalCellHit hit = TableGeometry.getInternalCellAt(table, point);
            // La gomme replie la subdivision qui contient la sous-cellule visée
            if (hit == null || !hit.isSubCell()) {
                return false;
            }
            table.removeSubdivision(hit.row, hit.col, hit.path.parent());

            table.setFocusedInternalCell(null);
            table.setSelectedInternalCell(null);
            table.repaint();
            return true;
        }

        // ── Mode crayon ────────────────────────────────────────────────────────
        public boolean handleDrawModePress(MouseEvent e) {
            if (table.getInteractionMode() != HTable.MODE_DRAW) {
                return false;
            }
            drawStartX = e.getX();
            drawStartY = e.getY();
            drawEndX = e.getX();
            drawEndY = e.getY();
            isDrawing = true;

            int[] resolved = table.resolvePoint(e.getPoint());
            int row = resolved[0];
            int col = resolved[1];
            if (row >= 0 && col >= 0) {
                table.setFocusedCell(row, col);

                InternalCellHit hit = TableGeometry.getInternalCellAt(table, e.getPoint());
                table.setFocusedInternalCell(hit);
                table.setSelectedInternalCell(hit);
            }
            return true;
        }

        public boolean handleDrawModeDrag(MouseEvent e) {
            if (table.getInteractionMode() != HTable.MODE_DRAW || !isDrawing) {
                return false;
            }
            drawEndX = e.getX();
            drawEndY = e.getY();
            table.repaint();
            return true;
        }

        public boolean handleDrawModeRelease() {
            if (table.getInteractionMode() != HTable.MODE_DRAW || !isDrawing) {
                return false;
            }
            isDrawing = false;

            int[] resolved = table.resolvePoint(new Point(drawStartX, drawStartY));
            int row = resolved[0];
            int col = resolved[1];
            if (row < 0 || col < 0) {
                drawStartX = drawEndX = drawStartY = drawEndY = -1;
                return true;
            }

            int dx = Math.abs(drawEndX - drawStartX);
            int dy = Math.abs(drawEndY - drawStartY);

            Rectangle refRect;
            refRect = table.hasInternalFocus()
                    ? TableGeometry.boundsOf(table, table.getFocusedInternalCell())
                    : null;
            if (refRect == null) {
                refRect = TableGeometry.getCellBounds(table, row, col);
            }

            int splitType;
            float ratio;

            if (dx >= dy) {
                splitType = CellNode.SPLIT_VERTICAL;
                int relativeX = drawEndX - refRect.x;
                ratio = (float) relativeX / refRect.width;
            } else {
                splitType = CellNode.SPLIT_HORIZONTAL;
                int relativeY = drawEndY - refRect.y;
                ratio = (float) relativeY / refRect.height;
            }

            ratio = Math.max(0.15f, Math.min(0.85f, ratio));
            table.splitCellLocally(row, col, splitType, ratio);

            drawStartX = drawEndX = -1;
            drawStartY = drawEndY = -1;
            table.repaint();
            return true;
        }

        // ── Suivi du hit-testing interne (mode normal) ─────────────────────────
        public void updateInternalFocusOnPress(Point point) {
            InternalCellHit hit = TableGeometry.getInternalCellAt(table, point);

            if (hit != null && hit.isSubCell()) {
                table.setFocusedInternalCell(hit);
                table.setSelectedInternalCell(hit);
            } else {
                table.setFocusedInternalCell(null);
                table.setSelectedInternalCell(null);
            }
        }

        /**
         * @param e
         * @return true dans tous les cas si clickCount == 2 (comportement
         * identique à l'original).
         */
        public boolean tryHandleDoublePress(MouseEvent e) {
            if (e.getClickCount() != 2) {
                return false;
            }
            InternalCellHit hit = TableGeometry.getInternalCellAt(table, e.getPoint());
            if (hit != null && hit.isSubCell()) {
                e.consume();
                table.startInternalEdit(hit);
                return true;
            }
            return false; // pas de sous-cellule : laisser l'appelant gérer le double-clic normal
        }

        /**
         * Route vers l'éditeur typé si la colonne d'origine en a un enregistré,
         * sinon vers l'édition texte historique (internalEditor). Le type suit
         * toujours la colonne (row, col) du hit-testing, jamais la profondeur
         * de la sous-cellule.
         */
        private void startEditForHit(InternalCellHit hit) {
            int row = table.getFocusedRow();
            int col = table.getFocusedColumn();
            Class<?> valueClass = table.getColumnClass(col);
            TableCellEditor editor = table.getDefaultEditor(valueClass);

            boolean isDefaultTextEditor = editor == null
                    || (editor instanceof DefaultCellEditor
                    && table.getDefaultEditor(Object.class) == editor);

            if (isDefaultTextEditor) {
                table.startInternalEdit(hit); // chemin texte historique, inchangé
                return;
            }

            Rectangle hitBounds = TableGeometry.boundsOf(table, hit);
            if (hitBounds == null) {
                return;
            }
            Component comp = editor.getTableCellEditorComponent(table, table.getInternalCellValue(hit), false, row, col);
            comp.setBounds(hitBounds);
            if (comp instanceof JTextComponent field) {
                table.beginAutoComplete(field, hit.row, hit.col);
            }

            // Câblage manuel pour les sous cellules qui n'est nativement pas gérer par editCellAt,
            // donc aucune correspondance Échap/Entrée n'existe pour lui nativement.
            InputMap inputMap = ((JComponent) comp).getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
            ActionMap actionMap = ((JComponent) comp).getActionMap();

            inputMap.put(KeyStroke.getKeyStroke("ESCAPE"), "cancel-subcell-edit");
            actionMap.put("cancel-subcell-edit", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    cancelSubCellEdit();
                }
            });

            inputMap.put(KeyStroke.getKeyStroke("ENTER"), "commit-subcell-edit");
            actionMap.put("commit-subcell-edit", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    commitSubCellEdit(editor);
                }
            });

            activeSubCellEditorComponent = comp;
            activeSubCellEditorHit = hit;
            table.add(comp);
            comp.setVisible(true);
            comp.requestFocusInWindow();
        }

        private void commitSubCellEdit(TableCellEditor editor) {
            if (activeSubCellEditorHit == null) {
                return;
            }
            table.setInternalCellValue(activeSubCellEditorHit, editor.getCellEditorValue());
            endSubCellEdit();
        }

        private void cancelSubCellEdit() {
            endSubCellEdit(); // pas d'écriture — valeur d'origine conservée
        }

        private void endSubCellEdit() {
            if (activeSubCellEditorComponent != null) {
                if (activeSubCellEditorComponent instanceof JTextComponent field) {
                    table.endAutoComplete(field);
                }
                table.remove(activeSubCellEditorComponent);
            }
            activeSubCellEditorComponent = null;
            activeSubCellEditorHit = null;
            table.repaint();
        }

        // ── Navigation clavier entre sous-cellules ──────────────────────────────
        /**
         * @return true si géré entièrement en interne. false si aucune
         * sous-cellule n'était focusée, ou si la direction sort de la cellule
         * (le focus interne est alors déjà libéré — l'appelant doit poursuivre
         * avec la navigation normale entre cellules).
         */
        public boolean tryNavigateInternal(int dr, int dc) {
            InternalCellHit focused = table.getFocusedInternalCell();
            if (focused == null || !focused.isSubCell()) {
                return false;
            }

            SubCellPath parentPath = focused.path.parent();
            CellNode parent = parentPath.resolve(
                    table.getStructureModel().getCellNode(focused.row, focused.col));
            if (parent != null && !parent.isLeaf()) {
                boolean vertical = parent.getSplitType() == CellNode.SPLIT_VERTICAL;
                boolean goToSecond = (vertical && dc > 0) || (!vertical && dr > 0);
                boolean goToFirst = (vertical && dc < 0) || (!vertical && dr < 0);
                boolean focusedIsSecond = focused.path.lastStepIsSecond();

                SubCellPath target = null;
                if (goToSecond && !focusedIsSecond) {
                    target = parentPath.child(true);
                } else if (goToFirst && focusedIsSecond) {
                    target = parentPath.child(false);
                }

                if (target != null) {
                    InternalCellHit newHit
                            = new InternalCellHit(focused.row, focused.col, target);
                    table.setFocusedInternalCell(newHit);
                    table.setSelectedInternalCell(newHit);
                    return true;
                }
            }
            table.setFocusedInternalCell(null);
            table.setSelectedInternalCell(null);
            return false;
        }
    }

    /**
     * HTableResizeController: détection et exécution du redimensionnement
     * manuel des lignes et colonnes (bordure survolée, drag, relâche). Extrait
     * de HSuperTableController : aucune dépendance vers la sélection, les
     * cellules internes ou le clavier.
     */
    public class ResizeHandler {

        private static final int RESIZE_TOLERANCE = 4;

        private final HTable table;

        private int resizeDragStartY = -1;
        private int resizeDragStartX = -1;
        private int resizeOriginalSize = -1;

        public ResizeHandler(HTable table) {
            this.table = table;
        }

        /**
         * À appeler depuis mouseMoved en MODE_NORMAL.
         *
         * @param point
         */
        public void detectResize(Point point) {
            int hoveredCol = table.columnAtPoint(point);
            int hoveredRow = table.rowAtPoint(point);

            // ── Détection resize de ligne ────────────────────────────────────────
            int row = 0;
            while (row < table.getRowCount()) {
                int blockEnd = resolveRowBlockEnd(row, hoveredCol);
                Rectangle bottomRect = table.getCellRect(blockEnd, 0, true);
                int bordureBasse = bottomRect.y + bottomRect.height;

                if (Math.abs(point.y - bordureBasse) <= RESIZE_TOLERANCE) {
                    table.setResizeRowIndex(blockEnd);
                    table.setResizeColIndex(-1);
                    table.updateRole(HCursors.Role.RESIZE_ROW);
                    return;
                }
                row = blockEnd + 1;
            }

            // ── Détection resize de colonne ──────────────────────────────────────
            int col = 0;
            while (col < table.getColumnCount()) {
                int blockEnd = resolveColBlockEnd(hoveredRow, col);
                Rectangle rect = table.getCellRect(0, blockEnd, true);
                int bordureDroite = rect.x + rect.width;

                if (Math.abs(point.x - bordureDroite) <= RESIZE_TOLERANCE) {
                    table.setResizeColIndex(blockEnd);
                    table.setResizeRowIndex(-1);
                    table.updateRole(HCursors.Role.RESIZE_COLUMN);
                    return;
                }
                col = blockEnd + 1;
            }

            table.setResizeRowIndex(-1);
            table.setResizeColIndex(-1);
            table.updateRole(table.roleForInteractionMode());
        }


        /**
         * Dernière ligne VUE du bloc (fusion ou ligne simple) couvrant
         * (viewRow, hoveredViewCol).
         */
        private int resolveRowBlockEnd(int viewRow, int hoveredViewCol) {
            if (hoveredViewCol < 0) {
                return viewRow;
            }
            int modelRow = table.toModelRow(viewRow);
            int modelCol = table.toModelColumn(hoveredViewCol);
            if (modelRow < 0 || modelCol < 0) {
                return viewRow;
            }
            MergeRegion region = table.getStructureModel().getMergeAt(modelRow, modelCol);
            if (region == null) {
                return viewRow;
            }
            int end = viewRow;
            for (int r = region.originRow; r <= region.lastRow(); r++) {
                end = Math.max(end, table.convertRowIndexToView(r));
            }
            return end;
        }

        /**
         * Dernière colonne VUE du bloc (fusion ou colonne simple) couvrant
         * (hoveredViewRow, viewCol).
         */
        private int resolveColBlockEnd(int hoveredViewRow, int viewCol) {
            if (hoveredViewRow < 0) {
                return viewCol;
            }
            int modelRow = table.toModelRow(hoveredViewRow);
            int modelCol = table.toModelColumn(viewCol);
            if (modelRow < 0 || modelCol < 0) {
                return viewCol;
            }
            MergeRegion region = table.getStructureModel().getMergeAt(modelRow, modelCol);
            if (region == null) {
                return viewCol;
            }
            int end = viewCol;
            for (int c = region.originCol; c <= region.lastCol(); c++) {
                end = Math.max(end, table.convertColumnIndexToView(c));
            }
            return end;
        }

        /**
         * @return true si un resize a démarré (événement à considérer
         * consommé).
         */
        public boolean handleMousePressed(MouseEvent e) {
            if (table.getResizeRowIndex() >= 0) {
                table.setResizingRow(true);
                resizeDragStartY = e.getY();
                resizeOriginalSize = table.getRowHeight(table.getResizeRowIndex());
                table.setResizePreviewY(e.getY());
                return true;
            }
            if (table.getResizeColIndex() >= 0) {
                int col = table.getResizeColIndex();
                int neighbor = (col + 1 < table.getColumnCount()) ? col + 1 : -1;
                table.setResizeColNeighborIndex(neighbor);
                table.setResizingCol(true);
                resizeDragStartX = e.getX();
                resizeOriginalSize = table.getColumnModel().getColumn(col).getWidth();
                if (neighbor >= 0) {
                    table.setResizeNeighborOriginalSize(
                            table.getColumnModel().getColumn(neighbor).getWidth());
                }
                table.setResizePreviewX(e.getX());
                return true;
            }
            return false;
        }

        /**
         * @return true si un resize était actif (événement à considérer
         * consommé).
         */
        public boolean handleMouseDragged(MouseEvent e) {
            if (table.isResizingRow()) {
                int row = table.getResizeRowIndex();
                int delta = e.getY() - resizeDragStartY;
                int newHeight = Math.max(20, resizeOriginalSize + delta);
                Rectangle cellRect = table.getCellRect(row, 0, true);
                table.setResizePreviewY(cellRect.y + newHeight);
                table.repaint();
                return true;
            }
            if (table.isResizingCol()) {
                int col = table.getResizeColIndex();
                int delta = e.getX() - resizeDragStartX;
                int newWidth = Math.max(30, resizeOriginalSize + delta);
                Rectangle cellRect = table.getCellRect(0, col, true);
                table.setResizePreviewX(cellRect.x + newWidth);
                table.repaint();
                return true;
            }
            return false;
        }

        /**
         * @return true si un resize était actif (événement à considérer
         * consommé).
         */
        public boolean handleMouseReleased(MouseEvent e) {
            if (table.isResizingRow()) {
                int row = table.getResizeRowIndex();
                int delta = e.getY() - resizeDragStartY;
                table.setRowHeight(row, Math.max(20, resizeOriginalSize + delta));
                resetRowState();
                table.updateRole(table.roleForInteractionMode());
                table.refreshUI();
                return true;
            }
            if (table.isResizingCol()) {
                int col = table.getResizeColIndex();
                int neighbor = table.getResizeColNeighborIndex();
                int delta = e.getX() - resizeDragStartX;

                if (Math.abs(delta) > 2) {
                    int newWidthLeft = Math.max(30, resizeOriginalSize + delta);
                    table.getColumnModel().getColumn(col).setWidth(newWidthLeft);
                    table.getColumnModel().getColumn(col).setPreferredWidth(newWidthLeft);
                    if (neighbor >= 0) {
                        int newWidthRight = Math.max(30,
                                table.getResizeNeighborOriginalSize() - delta);
                        table.getColumnModel().getColumn(neighbor).setWidth(newWidthRight);
                        table.getColumnModel().getColumn(neighbor).setPreferredWidth(newWidthRight);
                    }
                }
                resetColState();
                table.updateRole(table.roleForInteractionMode());

                table.refreshUI();
                return true;
            }
            return false;
        }

        private void resetRowState() {
            table.setResizingRow(false);
            table.setResizeRowIndex(-1);
            table.setResizePreviewY(-1);
            resizeDragStartY = -1;
            resizeOriginalSize = -1;
        }

        private void resetColState() {
            table.setResizingCol(false);
            table.setResizeColIndex(-1);
            table.setResizeColNeighborIndex(-1);
            table.setResizeNeighborOriginalSize(-1);
            table.setResizePreviewX(-1);
            resizeDragStartX = -1;
            resizeOriginalSize = -1;
        }
    }

    /**
     * Orchestre la détection et sélection manuelle
     */
    public class SelectionHandler {

        private final HTable table;

        public SelectionHandler(HTable table) {
            this.table = table;
        }

        public void handleSingleClick(int row, int col, MouseEvent e) {
            if (!isValidCell(row, col)) {
                return;
            }
            table.changeSelection(row, col, e.isControlDown(), e.isShiftDown());
            table.setFocusedCell(row, col);
        }

        public void handleDrag(int row, int col) {
            if (!isValidCell(row, col)) {
                return;
            }
            table.changeSelection(row, col, false, true);
        }

        public void handleRelease() {
            // La sélection est déjà à jour en continu — rien à ré-appliquer.
        }

        public void selectAll() {
            table.getCellSelectionModel().selectAll(table.getRowCount(), table.getColumnCount());
            table.refreshUI();
        }

        public void clear() {
            table.clearSelection();
        }

        public void ensureAnchorFor(int row, int col) {
            if (!table.isCellSelected(row, col)) {
                table.changeSelection(row, col, false, false);
            }
        }

        public void deleteSelectedRows() {
            int[] rows = table.getSelectedRowsArray();
            if (rows.length == 0) {
                return;
            }
            table.deleteRows(rows);
            table.setSelection(null);
        }

        public void navigate(int dr, int dc, boolean extend) {
            int focusRow = table.getFocusedRow();
            int focusCol = table.getFocusedColumn();
            if (focusRow < 0 || focusCol < 0) {
                return;
            }

            int newRow = Math.max(0, Math.min(table.getRowCount() - 1, focusRow + dr));
            int newCol = Math.max(0, Math.min(table.getColumnCount() - 1, focusCol + dc));

            table.changeSelection(newRow, newCol, false, extend);
            table.setFocusedCell(newRow, newCol);
        }

        private boolean isValidCell(int row, int col) {
            return row >= 0 && row < table.getRowCount()
                    && col >= 0 && col < table.getColumnCount();
        }
    }

}