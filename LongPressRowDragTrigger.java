package hsupertable.view;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;

/** Démarre le drag après un appui long et immobile sur une ligne. */
public class LongPressRowDragTrigger implements RowDragTrigger {

    /** Durée par défaut de l'appui long avant que le déplacement s'active (ms). */
    private static final int DEFAULT_HOLD_DELAY_MS = 1000;

    /** Mouvement toléré pendant l'attente (px) : au-delà, c'est une sélection par glisser. */
    private static final int HOLD_TOLERANCE = 5;

    private final HBasicTableUI.RowDragHandler handler;

    /** Minuteur à un coup qui déclenche l'activation après l'appui long. */
    private final javax.swing.Timer holdTimer;

    /** Point de l'appui, ou null si aucun appui n'est en attente. */
    private Point pressPoint;

    /** Dernière ordonnée connue de la souris pendant l'attente. */
    private int lastMouseY;

    public LongPressRowDragTrigger(HBasicTableUI.RowDragHandler handler) {
        this.handler = handler;
        this.holdTimer = new javax.swing.Timer(DEFAULT_HOLD_DELAY_MS, e -> fire());
        this.holdTimer.setRepeats(false);
    }

    /** Règle la durée de l'appui long (ms). */
    public void setHoldDelay(int millis) {
        holdTimer.setInitialDelay(Math.max(0, millis));
    }

    @Override
    public void mousePressed(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1
                || !handler.canStartDrag(e.getPoint())) {
            return;
        }
        pressPoint = e.getPoint();
        lastMouseY = e.getY();
        holdTimer.restart();
    }

    @Override
    public boolean mouseDragged(MouseEvent e) {
        if (pressPoint == null) {
            return false;
        }
        lastMouseY = e.getY();
        if (e.getPoint().distance(pressPoint) > HOLD_TOLERANCE) {
            cancel();
            return false;
        }
        return true;
    }

    @Override
    public void cancel() {
        holdTimer.stop();
        pressPoint = null;
    }

    private void fire() {
        Point anchor = pressPoint;
        pressPoint = null;
        if (anchor != null) {
            handler.startDrag(anchor, lastMouseY);
        }
    }
}
