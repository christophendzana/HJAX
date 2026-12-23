package hsupertable.view;

import hcomponents.*;
import hcomponents.models.HListModel;
import hsupertable.HTable;
import hsupertable.filter.ValueSetFilter;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Collator;
import java.util.*;
import java.util.List;

/**
 * Popup « filtre Excel » d'une colonne. Elle ne fait que modifier le
 * TableFilterModel : rien n'est appliqué avant OK.
 */
public class FilterPopup {

    private static final String BLANK_LABEL = "(Vides)";

    private final HTable table;
    private final int viewColumn;
    private final int modelColumn;

    /** Toutes les valeurs proposées, triées. */
    private final List<String> values;
    /** Valeurs cochées, indépendamment de la recherche en cours. */
    private final Set<String> checked = new HashSet<>();

    private final HPopupMenu popup = new HPopupMenu();
    private final HTextField search = new HTextField(18);
    private final HListModel<String> shown = new HListModel<>();
    private final HList<String> list = new HList<>(shown);
    private final HCheckBox selectAll = new HCheckBox("(Tout sélectionner)");
    private final HButton okButton = new HButton("OK");

    /** Prépare la popup de la colonne VUE donnée. */
    public FilterPopup(HTable table, int viewColumn) {
        this.table = table;
        this.viewColumn = viewColumn;
        this.modelColumn = table.toModelColumn(viewColumn);
        this.values = new ArrayList<>(table.getFilterValues(viewColumn));
        values.sort(valueOrder());

        checked.addAll(values);
        if (table.getFilterModel().getFilter(modelColumn) instanceof ValueSetFilter current) {
            checked.retainAll(current.getAllowedValues());
        }
        build();
        refreshList();
    }

    /** Affiche la popup sous l'en-tête de la colonne. */
    public void show() {
        JTableHeader header = table.getTableHeader();
        if (header != null && header.isShowing()) {
            Rectangle r = header.getHeaderRect(viewColumn);
            popup.show(header, r.x, r.height);
        } else {
            popup.show(table, 0, 0);
        }
        SwingUtilities.invokeLater(search::requestFocusInWindow);
    }

    /** Assemble les actions, la recherche, la liste et les boutons. */
    private void build() {
        JPanel actions = new JPanel(new GridLayout(0, 1, 0, 2));
        if (table.isSortingEnabled()) {
            actions.add(actionButton("Trier A → Z", () -> table.sortByColumn(modelColumn, SortOrder.ASCENDING)));
            actions.add(actionButton("Trier Z → A", () -> table.sortByColumn(modelColumn, SortOrder.DESCENDING)));
        }
        HButton clearButton = actionButton("Effacer le filtre",
                () -> table.getFilterModel().setFilter(modelColumn, null));
        clearButton.setEnabled(table.getFilterModel().getFilter(modelColumn) != null);
        actions.add(clearButton);

        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refreshList();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refreshList();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        search.addActionListener(e -> apply());
        search.setToolTipText("Rechercher une valeur");

        selectAll.addActionListener(e -> setAllShown(selectAll.isSelected()));

        list.setCellRenderer(checkRenderer());
        list.setVisibleRowCount(10);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int index = list.locationToIndex(e.getPoint());
                if (index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())) {
                    toggle(index);
                }
            }
        });
        list.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_SPACE && list.getSelectedIndex() >= 0) {
                    toggle(list.getSelectedIndex());
                }
            }
        });

        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(actions, BorderLayout.NORTH);
        top.add(search, BorderLayout.CENTER);
        top.add(selectAll, BorderLayout.SOUTH);

        okButton.addActionListener(e -> apply());
        HButton cancelButton = new HButton("Annuler");
        cancelButton.addActionListener(e -> popup.setVisible(false));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(okButton);
        buttons.add(cancelButton);

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        content.add(top, BorderLayout.NORTH);
        content.add(new JScrollPane(list), BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        popup.add(content);
    }

    /** Bouton d'action immédiate : ferme la popup puis agit. */
    private HButton actionButton(String label, Runnable action) {
        HButton button = new HButton(label);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.addActionListener(e -> {
            popup.setVisible(false);
            action.run();
        });
        return button;
    }

    /** Dessine chaque valeur comme une case à cocher. */
    private ListCellRenderer<String> checkRenderer() {
        HCheckBox box = new HCheckBox("");
        return (source, value, index, selected, focus) -> {
            box.setText(value.isEmpty() ? BLANK_LABEL : value);
            box.setSelected(checked.contains(value));
            box.setOpaque(true);
            box.setBackground(selected ? source.getSelectionBackground() : source.getBackground());
            box.setForeground(selected ? source.getSelectionForeground() : source.getForeground());
            return box;
        };
    }

    /** Ne garde à l'écran que les valeurs contenant le texte recherché. */
    private void refreshList() {
        String query = search.getText().trim().toLowerCase();
        shown.clear();
        for (String value : values) {
            String label = value.isEmpty() ? BLANK_LABEL : value;
            if (label.toLowerCase().contains(query)) {
                shown.addElement(value);
            }
        }
        refreshState();
    }

    /** Coche ou décoche une valeur affichée. */
    private void toggle(int index) {
        String value = shown.get(index);
        if (!checked.remove(value)) {
            checked.add(value);
        }
        refreshState();
    }

    /** Coche ou décoche toutes les valeurs affichées. */
    private void setAllShown(boolean selected) {
        for (int i = 0; i < shown.size(); i++) {
            if (selected) {
                checked.add(shown.get(i));
            } else {
                checked.remove(shown.get(i));
            }
        }
        refreshState();
    }

    /** Valeurs que OK retiendrait : cochées ET visibles dans la recherche. */
    private Set<String> selection() {
        Set<String> result = new LinkedHashSet<>();
        for (int i = 0; i < shown.size(); i++) {
            if (checked.contains(shown.get(i))) {
                result.add(shown.get(i));
            }
        }
        return result;
    }

    /** Synchronise « Tout sélectionner », le bouton OK et la liste. */
    private void refreshState() {
        int count = selection().size();
        selectAll.setSelected(!shown.isEmpty() && count == shown.size());
        okButton.setEnabled(count > 0);
        list.repaint();
    }

    /** Pose le filtre choisi ; tout coché revient à ne pas filtrer. */
    private void apply() {
        Set<String> selection = selection();
        if (selection.isEmpty()) {
            return;
        }
        popup.setVisible(false);
        table.getFilterModel().setFilter(modelColumn,
                selection.size() == values.size() ? null : new ValueSetFilter(selection));
    }

    /** Nombres par valeur, puis textes selon la langue, les vides à la fin. */
    private static Comparator<String> valueOrder() {
        Collator collator = Collator.getInstance();
        Comparator<String> blanksLast = Comparator.comparing(String::isEmpty);
        return blanksLast.thenComparing((a, b) -> {
            Double x = asNumber(a);
            Double y = asNumber(b);
            if (x != null && y != null) {
                return x.compareTo(y);
            }
            if (x != null || y != null) {
                return x != null ? -1 : 1;
            }
            return collator.compare(a, b);
        });
    }

    /** Valeur numérique du texte (virgule acceptée), ou null. */
    private static Double asNumber(String text) {
        if (!text.matches("-?\\d+([.,]\\d+)?")) {
            return null;
        }
        return Double.valueOf(text.replace(',', '.'));
    }
}
