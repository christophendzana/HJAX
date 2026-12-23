package hsupertable.view;

import hsupertable.HTable;
import hsupertable.geometry.TableStructureIntegrity;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;

/**
 * Démarre le drag depuis le bord gauche de la première colonne : un survol
 * prolongé « arme » la poignée (bordure épaissie), puis un appui saisit la ligne.
 */
public class LeftEdgeRowDragTrigger implements RowDragTrigger {

    /** Largeur de la zone sensible (px). */
    private static final int EDGE_WIDTH = 10;

    /** Épaisseur de la bordure une fois la poignée armée (px). */
    private static final int HANDLE_THICKNESS = 5;

    private static final Color HANDLE_COLOR = new Color(13, 110, 253);

    private final HBasicTableUI.RowDragHandler handler;
    private final HTable table;
    private final javax.swing.Timer hoverTimer;

    /** Première ligne du bloc survolé, ou -1 hors de la zone sensible. */
    private int hoveredBlock = -1;

    /** Point survolé, qui désigne le bloc à surligner. */
    private Point hoverPoint;

    private boolean armed;

    /** Mouvement toléré entre l'appui et le début du drag (px) : en deçà, c'est un clic. */
    private static final int DRAG_TOLERANCE = 5;

    /** Point d'appui sur la poignée, ou null si aucun appui n'est en cours. */
    private Point pressPoint;

    public LeftEdgeRowDragTrigger(HBasicTableUI.RowDragHandler handler, HTable table) {
        this.handler = handler;
        this.table = table;
        this.hoverTimer = new javax.swing.Timer(0, e -> arm());
        this.hoverTimer.setRepeats(false);
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        int block = blockAt(e.getPoint());
        if (block < 0) {
            cancel();
            return;
        }
        if (block != hoveredBlock) { // bouger dans le même bloc ne relance pas l'attente
            cancel();
            hoveredBlock = block;
            hoverTimer.setInitialDelay(table.getRowDragHandleDelay());
            hoverTimer.restart();
        }
        hoverPoint = e.getPoint();
    }

    @Override
    public void mouseExited(MouseEvent e) {
        cancel();
    }

    @Override
    public boolean interceptPress(MouseEvent e) {
        boolean grab = armed && SwingUtilities.isLeftMouseButton(e)
                && blockAt(e.getPoint()) == hoveredBlock
                && (!table.isEditing() || table.getCellEditor().stopCellEditing());
        int[] block = grab ? TableStructureIntegrity.getRowBlockRange(table, table.rowAtPoint(e.getPoint())) : null;
        cancel(); // la bordure disparaît ; elle ne doit pas figurer sur le cliché d'un drag
        if (!grab) {
            return false;
        }
        table.selectRows(block[0], block[1]); // un clic sur la poignée sélectionne la ligne (le bloc, si fusion)
        pressPoint = e.getPoint(); // le drag ne démarrera que si la souris bouge
        return true;
    }

    @Override
    public boolean mouseDragged(MouseEvent e) {
        if (pressPoint == null) {
            return false;
        }
        if (e.getPoint().distance(pressPoint) > DRAG_TOLERANCE) {
            Point anchor = pressPoint;
            if (!handler.startDrag(anchor, e.getY())) {
                cancel();
            }
        }
        return true; // pas de sélection par glisser depuis la poignée
    }

    @Override
    public void cancel() {
        hoverTimer.stop();
        hoveredBlock = -1;
        hoverPoint = null;
        pressPoint = null;
        if (armed) {
            armed = false;
            table.repaint();
        }
    }

    @Override
    public void paint(Graphics2D g) {
        if (!armed || blockAt(hoverPoint) < 0) {
            return;
        }
        int[] block = TableStructureIntegrity.getRowBlockRange(table, table.rowAtPoint(hoverPoint));
        Rectangle first = table.getCellRect(block[0], 0, true);
        Rectangle last = table.getCellRect(block[1], 0, true);
        g.setColor(HANDLE_COLOR);
        g.fillRect(0, first.y, HANDLE_THICKNESS, last.y + last.height - first.y);
    }

    private void arm() {
        if (hoverPoint != null && blockAt(hoverPoint) == hoveredBlock) {
            armed = true;
            table.repaint();
        }
    }

    /** Première ligne du bloc saisissable en ce point, ou -1. */
    private int blockAt(Point p) {
        if (p == null || p.x < 0 || p.x >= EDGE_WIDTH
                || !table.isRowDragHandleEnabled()
                || table.getResizeRowIndex() >= 0 || table.getResizeColIndex() >= 0 // le resize est prioritaire
                || !handler.canStartDrag(p)) {
            return -1;
        }
        return TableStructureIntegrity.getRowBlockRange(table, table.rowAtPoint(p))[0];
    }
}