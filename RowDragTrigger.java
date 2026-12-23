package hsupertable.view;

import java.awt.Graphics2D;
import java.awt.event.MouseEvent;

/**
 * Façon de démarrer un déplacement de lignes. Un déclencheur décide QUAND le
 * drag commence, puis appelle RowDragHandler.startDrag.
 */
public interface RowDragTrigger {

    /**
     * Appui, AVANT la sélection et l'édition.
     *
     * @return vrai si le déclencheur prend l'appui pour lui
     */
    default boolean interceptPress(MouseEvent e) {
        return false;
    }

    /** Appui non intercepté, après la sélection et l'édition. */
    default void mousePressed(MouseEvent e) {
    }

    /**
     * Glissement, tant qu'aucun drag n'est actif.
     *
     * @return vrai si l'événement est consommé
     */
    default boolean mouseDragged(MouseEvent e) {
        return false;
    }

    /** Survol, bouton relâché. */
    default void mouseMoved(MouseEvent e) {
    }

    /** La souris quitte le tableau. */
    default void mouseExited(MouseEvent e) {
    }

    /** Dessin d'un repère visuel par-dessus le tableau. */
    default void paint(Graphics2D g) {
    }

    /** Abandonne toute attente en cours. */
    void cancel();
}