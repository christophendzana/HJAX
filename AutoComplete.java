package hsupertable;

import hcomponents.HWindow;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.*;
import java.util.Collection;
import java.util.List;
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
    private final JTextComponent field;

    // Le modèle de données interne qui stocke et gère la liste des suggestions filtrées à afficher.
    private final DefaultListModel<String> listModel = new DefaultListModel<>();

    // Le composant graphique qui affiche visuellement les suggestions contenues dans le 'listModel'.
    private final JList<String> list = new JList<>(listModel);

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

    // Vrai pendant qu'on écrit nous-mêmes dans le champ (évite de se rappeler soi-même)
    private boolean adjusting;

    private AutoComplete(JTextComponent field) {
        this.field = field;
        field.putClientProperty(CLIENT_KEY, this);
        initList();
        initFieldListeners();
    }

    // ── API publique ─────────────────────────────────────────────────────────
    /**
     * Branche la complétion sur le champ. Sans effet (renvoie l'instance
     * existante) si le champ est déjà équipé.
     */
    public static AutoComplete install(JTextComponent field) {
        AutoComplete existing = of(field);
        return existing != null ? existing : new AutoComplete(field);
    }

    /**
     * Instance branchée sur ce champ, ou null s'il n'a jamais été équipé.
     */
    public static AutoComplete of(JTextComponent field) {
        return (AutoComplete) field.getClientProperty(CLIENT_KEY);
    }

    /**
     * Démarre une session d'édition : la source est interrogée à chaque
     * frappe, donc toujours à jour.
     */
    public void begin(Supplier<? extends Collection<String>> source) {
        this.source = source;
        hide();
    }

    /**
     * Termine la session : plus aucune suggestion tant qu'on n'appelle pas
     * begin() à nouveau.
     */
    public void end() {
        this.source = null;
        hide();
    }

    /**
     * Nombre maximum de suggestions affichées (8 par défaut).
     */
    public void setMaxSuggestions(int maxSuggestions) {
        this.maxSuggestions = Math.max(1, maxSuggestions);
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

    /**
     * Écoute du champ : frappe, clavier, perte de focus, déplacement ou
     * disparition (le popup ne doit jamais rester orphelin).
     */
    private void initFieldListeners() {
        field.getDocument().addDocumentListener(new DocumentListener() {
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
        });

        // Un KeyListener passe avant les raccourcis (InputMap) : en consommant
        // l'événement, on prend la main sans toucher aux actions de la table,
        // et en ne le consommant pas on la lui laisse intacte.
        field.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                onKeyPressed(e);
            }
        });

        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                hide();
            }
        });

        field.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentHidden(ComponentEvent e) {
                hide();
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                hide();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                hide();
            }
        });

        // Défilement du tableau : le champ ne bouge pas dans son parent mais
        // bouge à l'écran, ce que seul un AncestorListener signale.
        field.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent event) {
            }

            @Override
            public void ancestorRemoved(AncestorEvent event) {
                hide();
            }

            @Override
            public void ancestorMoved(AncestorEvent event) {
                hide();
            }
        });
    }

    // ── Réactions ────────────────────────────────────────────────────────────
    /**
     * Le texte a changé : on recalcule les suggestions, sauf si c'est nous qui
     * écrivons, s'il n'y a pas de session ou si le champ n'a pas le focus
     * (setText programmatique au début d'une édition).
     */
    private void onTextChanged() {
        if (adjusting || source == null || !field.hasFocus()) {
            return;
        }
        String typed = field.getText();
        if (typed == null || typed.isEmpty()) {
            hide();
            return;
        }
        List<String> matches = findMatches(typed);
        if (matches.isEmpty()) {
            hide();
        } else {
            show(matches);
        }
    }

    /**
     * Navigation clavier quand le popup est ouvert.
     */
    private void onKeyPressed(KeyEvent e) {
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
        return candidates.stream()
                .filter(c -> c != null && !c.equals(typed)
                        && c.regionMatches(true, 0, typed, 0, typed.length()))
                .distinct()
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .limit(maxSuggestions)
                .toList();
    }

    /**
     * Remplit la liste et place le popup sous le champ.
     */
    private void show(List<String> matches) {
        if (!field.isShowing()) {
            return;
        }
        listModel.clear();
        listModel.addAll(matches);
        list.setFont(field.getFont());
        list.clearSelection();

        JWindow window = ensurePopup();
        window.pack();
        window.setSize(Math.max(window.getWidth(), field.getWidth()), window.getHeight());
        Point p = field.getLocationOnScreen();
        window.setLocation(p.x, p.y + field.getHeight());
        if (!window.isVisible()) {
            window.setVisible(true);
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
     * Remplace le texte du champ par la suggestion et ferme le popup.
     * L'édition n'est pas validée : l'utilisateur peut encore retoucher.
     */
    private void accept(String suggestion) {
        adjusting = true;
        try {
            field.setText(suggestion);
            field.setCaretPosition(suggestion.length());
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
        if (popup != null && popup.isVisible()) {
            popup.setVisible(false);
        }
        list.clearSelection();
    }

    private boolean isPopupVisible() {
        return popup != null && popup.isVisible();
    }
}