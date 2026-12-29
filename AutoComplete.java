package hsupertable.completion;

import hcomponents.HList;
import hcomponents.HWindow;
import hcomponents.models.HListModel;
import hcomponents.view.styles.HListTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.beans.PropertyChangeListener;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * Complétion automatique, ajoute une fonctionnalité
 * d'auto-completions à tout objet JTextComponent.
 *
 */
public class AutoComplete {

    // Clé unique utilisée pour attacher cette instance d'auto-complétion au composant (via putClientProperty).
    // Cela permet de vérifier si le champ possède déjà l'auto-complétion pour éviter les doublons.
    private static final String CLIENT_KEY = "hsupertable.autoComplete";

    // Couleur principale (ici un bleu vif) utilisée pour le style visuel de la liste (bordures, sélection...).
    private static final Color ACCENT = new Color(217, 221, 231);

    // Le champ de texte (ex: JTextField) sur lequel l'auto-complétion est activée et où l'utilisateur tape.
    private JTextComponent field; // null tant que rien n'est branché

    // Le modèle de données interne qui stocke et gère la liste des suggestions filtrées à afficher.
    private final HListModel<String> listModel = new HListModel<>();

    // Le composant graphique qui affiche visuellement les suggestions contenues dans le 'listModel'.
    private final HList<String> list = new HList<>(listModel);

    // La fenêtre flottante (sans bordure ni barre de titre) qui apparaît sous le champ de texte pour afficher la JList.
    private HWindow popup;

    /**
     * La source dynamique des données (fournisseur de suggestions).
     *
     * - Supplier<...> : Interface fonctionnelle Java (java.util.function.Supplier) qui représente une
     *   fonction sans argument retournant un résultat (via la méthode .get()).
     * - ? extends Collection<String> : Signifie que cette fonction peut renvoyer n'importe quel type
     *   de collection de chaînes de caractères (une List<String>, un Set<String>, etc.).
     *
     * Rôle : Au lieu de figer une liste statique au démarrage, ce Supplier permet de récupérer
     * les données à jour à chaque fois que l'utilisateur tape (ex: relire les valeurs actuelles
     * d'une colonne de JTable ou interroger une base de données en temps réel).
     */
    private Supplier<? extends Collection<String>> source;

    private int maxSuggestions = 15;

    private GhostText ghost; // lié au champ branché
    private String ghostSuggestion;
    private int anchor; // position du curseur pour laquelle on propose
    private boolean traversalKeysEnabled; // réglage d'origine du champ

    // Vrai pendant qu'on écrit nous-mêmes dans le champ (évite de se rappeler soi-même)
    private boolean adjusting;

    public AutoComplete() {
        initList();
        list.setHTheme(new HListTheme(new Color(183, 206, 214)));
    }

    // ── API publique ─────────────────────────────────────────────────────────
    /**
     * Branche la complétion sur un champ, après avoir détaché le précédent.
     * null détache. Un champ n'a jamais qu'une complétion à la fois.
     */
    public void setComponent(JTextComponent component) {
        if (component == field) {
            return;
        }
        detach();
        if (component != null) {
            attach(component);
        }
    }

    /** Champ branché, ou null. */
    public JTextComponent getComponent() {
        return field;
    }

    /** Valeurs proposées, relues à chaque frappe. null : aucune proposition. */
    public void setSource(Supplier<? extends Collection<String>> source) {
        this.source = source;
        hide();
    }

    /** Nombre maximum de suggestions affichées (15 par défaut). */
    public void setMaxSuggestions(int maxSuggestions) {
        this.maxSuggestions = Math.max(1, maxSuggestions);
    }

    // ── Branchement ──────────────────────────────────────────────────────────
    private void attach(JTextComponent component) {
        if (component.getClientProperty(CLIENT_KEY) instanceof AutoComplete other) {
            other.setComponent(null);
        }
        field = component;
        field.putClientProperty(CLIENT_KEY, this);
        ghost = new GhostText(field);
        traversalKeysEnabled = field.getFocusTraversalKeysEnabled();

        field.addCaretListener(caretListener);
        field.getDocument().addDocumentListener(documentListener);
        field.addPropertyChangeListener("document", documentSwapListener);
        field.addKeyListener(keyListener);
        field.addFocusListener(focusListener);
        field.addComponentListener(componentListener);
        field.addAncestorListener(ancestorListener);
    }

    /** Rend le champ tel qu'il était : tout ce qu'attach() ajoute est retiré ici. */
    private void detach() {
        if (field == null) {
            return;
        }
        hide(); // ferme la liste, efface le texte gris, rétablit Tab

        field.removeCaretListener(caretListener);
        field.getDocument().removeDocumentListener(documentListener);
        field.removePropertyChangeListener("document", documentSwapListener);
        field.removeKeyListener(keyListener);
        field.removeFocusListener(focusListener);
        field.removeComponentListener(componentListener);
        field.removeAncestorListener(ancestorListener);

        field.putClientProperty(CLIENT_KEY, null);
        ghost = null;
        field = null;
    }

    // ── Initialisation ───────────────────────────────────────────────────────
    /**
     * Apparence de la liste et clic sur une suggestion.
     */
    private void initList() {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value,
                                                          int index, boolean selected, boolean hasFocus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(l, value, index, selected, false);
                label.setBorder(new EmptyBorder(4, 8, 4, 8));
                if (selected) {
                    label.setBackground(ACCENT);
                    label.setForeground(Color.WHITE);
                }
                return label;
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0 && list.getCellBounds(i, i).contains(e.getPoint())) {
                    accept(listModel.get(i));
                }
            }
        });
    }

    // ── Écouteurs ────────────────────────────────────────────────────────────
    // Conservés en champs : il faut la même référence pour pouvoir les retirer.
    private final CaretListener caretListener = e -> {
        if (ghostSuggestion != null) {
            syncTraversalKeys();
            field.repaint();
        }
        if (isWordMode()) {
            // Différé : lors d'une frappe, le recalcul doit passer avant ce contrôle
            SwingUtilities.invokeLater(this::hideIfCaretLeft);
        }
    };

    private final DocumentListener documentListener = new DocumentListener() {
        @Override
        public void insertUpdate(DocumentEvent e) {
            onTextChanged();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            onTextChanged();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
        }
    };

    // setDocument() remplace le modèle du champ : l'écoute doit le suivre
    private final PropertyChangeListener documentSwapListener = e -> {
        if (e.getOldValue() instanceof Document old) {
            old.removeDocumentListener(documentListener);
        }
        if (e.getNewValue() instanceof Document current) {
            current.addDocumentListener(documentListener);
        }
        hide();
    };

    // Un KeyListener passe avant les raccourcis (InputMap) : en consommant
    // l'événement, on prend la main sans toucher aux actions de l'hôte.
    private final KeyListener keyListener = new KeyAdapter() {
        @Override
        public void keyPressed(KeyEvent e) {
            onKeyPressed(e);
        }
    };

    private final FocusListener focusListener = new FocusAdapter() {
        @Override
        public void focusLost(FocusEvent e) {
            hide();
        }
    };

    private final ComponentListener componentListener = new ComponentAdapter() {
        @Override
        public void componentHidden(ComponentEvent e) {
            hide();
        }

        @Override
        public void componentMoved(ComponentEvent e) {
            onLayoutChanged();
        }

        @Override
        public void componentResized(ComponentEvent e) {
            onLayoutChanged();
        }
    };

    // Défilement : le champ ne bouge pas dans son parent mais bouge à l'écran
    private final AncestorListener ancestorListener = new AncestorListener() {
        @Override
        public void ancestorAdded(AncestorEvent event) {
        }

        @Override
        public void ancestorRemoved(AncestorEvent event) {
            hide();
        }

        @Override
        public void ancestorMoved(AncestorEvent event) {
            onLayoutChanged();
        }
    };

    // ── Réactions ────────────────────────────────────────────────────────────
    /**
     * Le texte a changé. Le recalcul est différé : à ce stade, le curseur
     * n'a pas encore été déplacé.
     */
    private void onTextChanged() {
        if (adjusting) {
            return;
        }
        clearGhost();
        if (source == null || !field.hasFocus()) {
            return; // notamment un setText programmatique en début d'édition
        }
        SwingUtilities.invokeLater(this::refresh);
    }

    private void refresh() {
        if (field == null || source == null || !field.hasFocus()) {
            return;
        }
        clearGhost();
        String typed = typedPrefix();
        if (typed.isEmpty()) {
            hide();
            return;
        }
        anchor = isWordMode() ? field.getCaretPosition() : field.getDocument().getLength();
        List<String> matches = findMatches(typed);
        if (matches.isEmpty()) {
            hide();
        } else if (matches.size() == 1 && matches.get(0).length() > typed.length()
                && isEndOfLine(anchor)) {
            showGhost(typed, matches.get(0));
        } else {
            show(matches);
        }
    }

    // ── Texte : champ entier ou mot en cours ─────────────────────────────────
    /** Un JTextField contient une valeur ; les autres composants, du texte. */
    private boolean isWordMode() {
        return !(field instanceof JTextField);
    }

    /** Ce que la suggestion doit compléter ; vide s'il n'y a rien à proposer. */
    private String typedPrefix() {
        if (!isWordMode()) {
            String text = field.getText();
            return text == null ? "" : text;
        }
        if (field.getSelectionStart() != field.getSelectionEnd()) {
            return "";
        }
        // Lu dans le Document : ses positions sont celles du curseur
        String text = documentText(0, field.getDocument().getLength());
        int caret = field.getCaretPosition();
        if (caret < text.length() && isWordChar(text.codePointAt(caret))) {
            return ""; // curseur au milieu d'un mot
        }
        int start = caret;
        while (start > 0 && isWordChar(text.codePointBefore(start))) {
            start -= Character.charCount(text.codePointBefore(start));
        }
        return text.substring(start, caret);
    }

    private static boolean isWordChar(int c) {
        return Character.isLetterOrDigit(c) || c == '-';
    }

    private boolean isEndOfLine(int offset) {
        return offset >= field.getDocument().getLength() || "\n".equals(documentText(offset, 1));
    }

    private String documentText(int offset, int length) {
        try {
            return field.getDocument().getText(offset, length);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void hideIfCaretLeft() {
        if (field != null && (isPopupVisible() || ghostSuggestion != null)
                && field.getCaretPosition() != anchor) {
            hide();
        }
    }

    /**
     * Une valeur seule : on ferme. Un texte multiligne grandit et défile
     * pendant la frappe : la liste suit le curseur.
     */
    private void onLayoutChanged() {
        if (!isWordMode()) {
            hide();
        } else if (isPopupVisible()) {
            placePopup();
        }
    }

    /**
     * Navigation clavier quand le popup est ouvert.
     */
    private void onKeyPressed(KeyEvent e) {

        if (ghost.isShown()) {
            onGhostKeyPressed(e);
            return;
        }

        if (!isPopupVisible()) {
            return;
        }
        switch (e.getKeyCode()) {
            case KeyEvent.VK_DOWN -> {
                moveSelection(1);
                e.consume();
            }
            case KeyEvent.VK_UP -> {
                // Sans sélection, haut garde son sens normal (navigation du tableau)
                if (list.getSelectedIndex() >= 0) {
                    moveSelection(-1);
                    e.consume();
                }
            }
            case KeyEvent.VK_ENTER -> {
                // Sans sélection, Entrée valide l'édition comme d'habitude
                String chosen = list.getSelectedValue();
                if (chosen != null) {
                    accept(chosen);
                    e.consume();
                }
            }
            case KeyEvent.VK_ESCAPE -> {
                hide();
                e.consume();
            }
            default -> {
            }
        }
    }

    private void onGhostKeyPressed(KeyEvent e) {
        if (e.getModifiersEx() != 0) {
            return;
        }
        switch (e.getKeyCode()) {
            case KeyEvent.VK_TAB, KeyEvent.VK_RIGHT, KeyEvent.VK_KP_RIGHT -> {
                accept(ghostSuggestion);
                e.consume();
            }
            case KeyEvent.VK_ESCAPE -> {
                clearGhost();
                e.consume();
            }
            default -> {
            }
        }
    }

    private void showGhost(String typed, String suggestion) {
        hidePopup();
        ghostSuggestion = suggestion;
        ghost.show(suggestion.substring(typed.length()), anchor);
        syncTraversalKeys();
    }

    private void clearGhost() {
        if (ghostSuggestion != null) {
            ghostSuggestion = null;
            ghost.clear();
            syncTraversalKeys();
        }
    }

    /** Tab doit arriver au champ seulement quand il peut accepter le texte gris. */
    private void syncTraversalKeys() {
        field.setFocusTraversalKeysEnabled(!ghost.isShown() && traversalKeysEnabled);
    }

    // ── Calcul et affichage ──────────────────────────────────────────────────
    /**
     * Candidats qui commencent par la saisie (casse ignorée), hors valeur
     * identique, sans doublon, triés, limités à maxSuggestions.
     */
    private List<String> findMatches(String typed) {
        Collection<String> candidates = source.get();
        if (candidates == null) {
            return List.of();
        }
        TreeSet<String> matches = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String c : candidates) {
            if (c != null && !c.equals(typed)
                    && c.regionMatches(true, 0, typed, 0, typed.length())) {
                matches.add(c);
            }
        }
        return List.copyOf(matches);
    }

    /**
     * Remplit la liste et place le popup sous le champ.
     */
    private void show(List<String> matches) {
        if (!field.isShowing()) {
            return;
        }
        listModel.clear();
        listModel.addAll(matches.subList(0, Math.min(matches.size(), maxSuggestions)));
        list.setFont(field.getFont());
        list.clearSelection();

        ensurePopup().pack();
        placePopup();
    }

    /** Sous le champ pour une valeur, sous le mot en cours pour un texte. */
    private void placePopup() {
        if (!field.isShowing()) {
            hidePopup();
            return;
        }
        Point p;
        int width = popup.getPreferredSize().width;
        if (isWordMode()) {
            try {
                Rectangle2D caret = field.modelToView2D(anchor);
                if (caret == null || !field.getVisibleRect().intersects(
                        caret.getX(), caret.getY(), 1, caret.getHeight())) {
                    hidePopup();
                    return;
                }
                Rectangle2D word = field.modelToView2D(Math.max(0, anchor - typedPrefix().length()));
                p = new Point((int) word.getX(), (int) (caret.getY() + caret.getHeight()));
                SwingUtilities.convertPointToScreen(p, field);
            } catch (BadLocationException e) {
                hidePopup(); // le texte a changé entre-temps
                return;
            }
        } else {
            p = field.getLocationOnScreen();
            p.y += field.getHeight();
            width = Math.max(width, field.getWidth());
        }
        popup.setSize(width, popup.getPreferredSize().height);
        popup.setLocation(p);
        if (!popup.isVisible()) {
            popup.setVisible(true);
        }
    }

    /**
     * Fenêtre du popup, créée à la demande. Jamais focalisable : le focus doit
     * rester dans le champ, sinon l'éditeur se fermerait (focusLost).
     */
    private JWindow ensurePopup() {
        Window owner = SwingUtilities.getWindowAncestor(field);
        if (popup == null || popup.getOwner() != owner) {
            if (popup != null) {
                popup.dispose();
            }
            popup = new HWindow(owner);
            popup.setFocusableWindowState(false);
            popup.setAutoRequestFocus(false);
            JComponent content = (JComponent) popup.getContentPane();
            content.setBorder(new LineBorder(new Color(206, 212, 218)));
            content.setLayout(new BorderLayout());
            content.add(list, BorderLayout.CENTER);
        }
        return popup;
    }

    /**
     * Remplace le champ entier ou le mot en cours, selon le composant.
     * L'édition n'est pas validée : l'utilisateur peut encore retoucher.
     */
    private void accept(String suggestion) {
        if (field == null) {
            return;
        }
        String typed = typedPrefix();
        adjusting = true;
        try {
            if (!isWordMode()) {
                field.setText(suggestion);
                field.setCaretPosition(suggestion.length());
            } else if (!typed.isEmpty()) {
                int caret = field.getCaretPosition();
                field.select(caret - typed.length(), caret);
                field.replaceSelection(suggestion);
            }
        } finally {
            adjusting = false;
        }
        hide();
    }

    /**
     * Déplace la sélection (-1 = aucune), sans boucler.
     */
    private void moveSelection(int delta) {
        int i = Math.max(-1, Math.min(listModel.size() - 1, list.getSelectedIndex() + delta));
        if (i < 0) {
            list.clearSelection();
        } else {
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
        }
    }

    /**
     * Ferme le popup s'il est ouvert.
     */
    private void hide() {
        clearGhost();
        hidePopup();
    }

    private void hidePopup() {
        if (popup != null && popup.isVisible()) {
            popup.setVisible(false);
        }
        list.clearSelection();
    }

    private boolean isPopupVisible() {
        return popup != null && popup.isVisible();
    }
}