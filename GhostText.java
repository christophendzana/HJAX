package hsupertable.completion;

import javax.swing.text.BadLocationException;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.geom.Rectangle2D;

/**
 * Dessine un texte grisé après la saisie, sans modifier le contenu du champ.
 * Ne sait rien des suggestions : il affiche le suffixe qu'on lui donne.
 */
final class GhostText implements Highlighter.HighlightPainter {

    private static final Color COLOR = new Color(150, 150, 150);

    private final JTextComponent field;
    private String suffix = "";
    private Object tag;
    private int offset; // position après laquelle dessiner

    GhostText(JTextComponent field) {
        this.field = field;
    }

    void show(String text, int position) {
        clear();
        Highlighter highlighter = field.getHighlighter();
        if (highlighter == null) {
            return;
        }
        try {
            tag = highlighter.addHighlight(0, 0, this);
            suffix = text;
            offset = position;
            field.repaint();
        } catch (BadLocationException e) {
            throw new IllegalStateException(e); // la position 0 existe toujours
        }
    }

    void clear() {
        if (tag != null) {
            field.getHighlighter().removeHighlight(tag);
            tag = null;
            suffix = "";
            field.repaint();
        }
    }

    /** Visible si le curseur est resté à sa place, en fin de ligne, sans sélection. */
    boolean isShown() {
        if (suffix.isEmpty() || field.getCaret().getDot() != offset
                || field.getCaret().getMark() != offset) {
            return false;
        }
        try {
            return offset == field.getDocument().getLength()
                    || "\n".equals(field.getDocument().getText(offset, 1));
        } catch (BadLocationException e) {
            return false;
        }
    }

    @Override
    public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
        if (!isShown()) {
            return;
        }
        try {
            Rectangle2D end = c.modelToView2D(offset);
            if (end == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(COLOR);
            g2.setFont(c.getFont());
            g2.drawString(suffix, (float) end.getX(),
                    (float) end.getY() + g2.getFontMetrics().getAscent());
            g2.dispose();
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }
}