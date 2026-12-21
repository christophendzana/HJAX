/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package hsupertable.menu;

import hsupertable.formula.FormulaEngine;
import hsupertable.formula.FormulaFunction;
import hsupertable.formula.FormulaResult;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.Font;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static javax.swing.WindowConstants.DISPOSE_ON_CLOSE;

/**
 * Boîte de dialogue « Insérer une formule ».
 *
 * <p>
 * Elle ne connaît AUCUNE fonction en dur : la liste « Insérer une fonction »
 * est lue dans le {@link FormulaEngine} fourni. Ajouter une fonction au moteur
 * (register) la fait donc apparaître ici sans modifier cette classe.
 *
 * <p>
 * La syntaxe est vérifiée à chaque frappe : le bouton OK reste inactif tant
 * que la formule est invalide, et la raison est affichée sous le champ.
 *
 * @author FIDELE
 */
public class FormulaDialog extends JDialog {

        /**
         * Vrai si l'utilisateur a cliqué OK.
         */
        private boolean confirmed = false;

        /**
         * Champ de saisie de la formule.
         */
        private final JTextField formulaField;

        /**
         * Liste des formats de nombre.
         */
        private final JComboBox<String> numberFormatCombo;

        /**
         * Liste des fonctions disponibles (lues dans le moteur).
         */
        private final JComboBox<Object> functionCombo;

        /**
         * Moteur qui valide la syntaxe et fournit le catalogue de fonctions.
         */
        private final FormulaEngine engine;

        /**
         * Message de validation affiché sous le champ formule. Une zone de
         * texte (et non un JLabel HTML) : son retour à la ligne suit la largeur
         * réelle du composant, et le texte saisi par l'utilisateur qu'un
         * message peut citer n'a pas à être échappé.
         */
        private final JTextArea statusArea = new JTextArea();

        /**
         * Bouton OK : actif seulement si la formule est valide.
         */
        private final JButton okBtn = new JButton("OK");

        /**
         * Formule finale saisie par l'utilisateur.
         */
        private String formula = "";

        /**
         * Format de nombre sélectionné.
         */
        private String numberFormat = "";

        /**
         * Crée la boîte de dialogue.
         *
         * @param parent fenêtre parente
         * @param initialFormula formule pré-remplie (ex: "=SUM(ABOVE)")
         * @param engine moteur du tableau : valide la syntaxe et fournit la
         * liste des fonctions
         */
        public FormulaDialog(java.awt.Window parent, String initialFormula,
                FormulaEngine engine) {
            super(parent, "Formule", ModalityType.APPLICATION_MODAL);
            this.engine = Objects.requireNonNull(engine, "engine");

            setResizable(false);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);

            // ── Panneau principal ─────────────────────────────────────────
            JPanel main = new JPanel(new BorderLayout(10, 12));
            main.setBorder(BorderFactory.createEmptyBorder(20, 24, 16, 24));
            main.setBackground(Color.WHITE);

            // ── Titre ─────────────────────────────────────────────────────
            JLabel title = new JLabel("Insérer une formule");
            title.setFont(new Font("Segoe UI", Font.BOLD, 14));
            title.setForeground(new Color(15, 23, 42));
            main.add(title, BorderLayout.NORTH);

            // ── Formulaire central ────────────────────────────────────────
            JPanel form = new JPanel();
            form.setLayout(new java.awt.GridBagLayout());
            form.setBackground(Color.WHITE);
            java.awt.GridBagConstraints gbc = new java.awt.GridBagConstraints();
            gbc.insets = new java.awt.Insets(6, 0, 6, 8);
            gbc.anchor = java.awt.GridBagConstraints.WEST;

            // ── Ligne 1 : Formule ─────────────────────────────────────────
            gbc.gridx = 0;
            gbc.gridy = 0;
            gbc.weightx = 0;
            JLabel formulaLabel = new JLabel("Formule :");
            formulaLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            formulaLabel.setForeground(new Color(51, 65, 85));
            form.add(formulaLabel, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1;
            gbc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            formulaField = new JTextField(
                    initialFormula != null && !initialFormula.isEmpty()
                    ? initialFormula : "=");
            formulaField.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            formulaField.setPreferredSize(new Dimension(300, 30));
            formulaField.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(203, 213, 225), 1),
                    BorderFactory.createEmptyBorder(4, 8, 4, 8)));
            form.add(formulaField, gbc);

            // ── Ligne 1 bis : validation de la syntaxe ────────────────────
            gbc.gridx = 1;
            gbc.gridy = 1;
            gbc.weightx = 1;
            gbc.insets = new java.awt.Insets(0, 0, 4, 8);
            statusArea.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            statusArea.setEditable(false);
            statusArea.setFocusable(false);
            statusArea.setOpaque(false);
            statusArea.setBorder(null);
            statusArea.setLineWrap(true);
            statusArea.setWrapStyleWord(true);
            // Taille FIXE (2 lignes, largeur du champ) : un message long passe
            // à la ligne au lieu d'élargir ou de déformer la boîte, qui n'est
            // pas redimensionnable. Le texte complet est en info-bulle.
            statusArea.setPreferredSize(new Dimension(300, 34));
            form.add(statusArea, gbc);
            gbc.insets = new java.awt.Insets(6, 0, 6, 8);

            // ── Ligne 2 : Format de nombre ────────────────────────────────
            gbc.gridx = 0;
            gbc.gridy = 2;
            gbc.weightx = 0;
            gbc.fill = java.awt.GridBagConstraints.NONE;
            JLabel formatLabel = new JLabel("Format de nombre :");
            formatLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            formatLabel.setForeground(new Color(51, 65, 85));
            form.add(formatLabel, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1;
            gbc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            numberFormatCombo = new JComboBox<>(new String[]{
                "",
                "0",
                "0.00",
                "0.000",
                "#,##0",
                "#,##0.00",
                "0%",
                "0.00%",
                "0.00E+00",
                "$#,##0.00",
                "FCFA #,##0"
            });
            numberFormatCombo.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            form.add(numberFormatCombo, gbc);

            // ── Ligne 3 : Insérer une fonction ────────────────────────────
            gbc.gridx = 0;
            gbc.gridy = 3;
            gbc.weightx = 0;
            gbc.fill = java.awt.GridBagConstraints.NONE;
            JLabel funcLabel = new JLabel("Insérer une fonction :");
            funcLabel.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            funcLabel.setForeground(new Color(51, 65, 85));
            form.add(funcLabel, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1;
            gbc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            functionCombo = new JComboBox<>();
            functionCombo.addItem(FUNCTION_PLACEHOLDER);
            for (FormulaFunction function : engine.getFunctions()) {
                functionCombo.addItem(new FunctionItem(function));
            }
            functionCombo.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            functionCombo.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list,
                        Object value, int index, boolean isSelected,
                        boolean cellHasFocus) {
                    JLabel label = (JLabel) super.getListCellRendererComponent(
                            list, value, index, isSelected, cellHasFocus);
                    // La description de la fonction s'affiche en info-bulle
                    label.setToolTipText(value instanceof FunctionItem item
                            && !item.description().isBlank()
                            ? item.description() : null);
                    return label;
                }
            });

            // Insertion de la fonction dans le champ formule au clic
            functionCombo.addActionListener(e -> {
                if (functionCombo.getSelectedItem() instanceof FunctionItem item) {
                    insertIntoFormula(item.insertText());
                    functionCombo.setSelectedIndex(0);
                }
            });
            form.add(functionCombo, gbc);

            // ── Ligne 4 : Aide sur les arguments de position ──────────────
            gbc.gridx = 0;
            gbc.gridy = 4;
            gbc.gridwidth = 2;
            gbc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            JLabel hint = new JLabel(
                    "<html><small><i>Arguments de position : "
                    + "LEFT, RIGHT, ABOVE, BELOW<br>"
                    + "Références : A1, B2:D5, R1C2, R1C1:R3C3</i></small></html>");
            hint.setForeground(new Color(100, 116, 139));
            hint.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
            form.add(hint, gbc);

            main.add(form, BorderLayout.CENTER);

            // ── Boutons ───────────────────────────────────────────────────
            JPanel buttons = new JPanel(
                    new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
            buttons.setBackground(Color.WHITE);

            JButton cancelBtn = new JButton("Annuler");
            cancelBtn.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            cancelBtn.setForeground(new Color(51, 65, 85));
            cancelBtn.setBackground(new Color(241, 245, 249));
            cancelBtn.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(203, 213, 225), 1),
                    BorderFactory.createEmptyBorder(6, 16, 6, 16)));
            cancelBtn.setFocusPainted(false);
            cancelBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            cancelBtn.addActionListener(e -> dispose());

            okBtn.setFont(new Font("Segoe UI", Font.BOLD, 13));
            okBtn.setForeground(Color.WHITE);
            okBtn.setBackground(new Color(13, 110, 253));
            okBtn.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(9, 88, 217), 1),
                    BorderFactory.createEmptyBorder(6, 20, 6, 20)));
            okBtn.setFocusPainted(false);
            okBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            okBtn.addActionListener(e -> {
                formula = formulaField.getText().trim();
                numberFormat = (String) numberFormatCombo.getSelectedItem();
                confirmed = true;
                dispose();
            });

            getRootPane().setDefaultButton(okBtn);

            // Validation de la syntaxe à chaque modification du champ
            formulaField.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    refreshValidation();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    refreshValidation();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    refreshValidation();
                }
            });
            refreshValidation();

            buttons.add(cancelBtn);
            buttons.add(okBtn);
            main.add(buttons, BorderLayout.SOUTH);

            setContentPane(main);
            pack();
            setMinimumSize(new Dimension(460, 0));
            setLocationRelativeTo(parent);

            // Focus initial sur le champ formule, curseur en fin de texte
            formulaField.requestFocusInWindow();
            formulaField.setCaretPosition(formulaField.getText().length());
        }

        /**
         * Texte de la première entrée de la liste (aucune fonction choisie).
         */
        private static final String FUNCTION_PLACEHOLDER
                = "-- Sélectionner une fonction --";

        /**
         * Une fonction du catalogue, telle qu'affichée dans la liste : on y lit
         * sa syntaxe (« IF(condition; si_vrai; si_faux) »), et on en déduit le
         * texte à insérer.
         */
        private record FunctionItem(FormulaFunction function) {

            String description() {
                return function.description();
            }

            /**
             * Texte inséré dans le champ : « NOM() » (curseur entre les
             * parenthèses), ou « NOM » pour une constante comme TRUE.
             */
            String insertText() {
                return function.callableWithoutParentheses()
                        ? function.name() : function.name() + "()";
            }

            @Override
            public String toString() {
                return function.syntax();
            }
        }

        /**
         * Vérifie qu'un texte peut être enregistré comme formule de cellule :
         * il doit commencer par « = », contenir une expression, et avoir une
         * syntaxe valide pour ce moteur (parenthèses, plages, fonctions
         * connues...).
         *
         * <p>
         * Méthode statique et sans interface graphique : c'est la règle qui
         * active ou non le bouton OK, utilisable et testable seule.
         *
         * @param engine le moteur du tableau
         * @param text le texte saisi
         * @return null si la formule est acceptable, sinon la raison du refus
         */
        public static String checkEntry(FormulaEngine engine, String text) {
            String trimmed = text == null ? "" : text.trim();
            if (trimmed.isEmpty() || trimmed.equals("=")) {
                return "Saisissez une formule après le signe « = ».";
            }
            if (!trimmed.startsWith("=")) {
                return "Une formule commence par « = ».";
            }
            FormulaResult result = engine.validate(trimmed);
            return result.isError() ? result.getErrorMessage() : null;
        }

        /**
         * Met à jour le message de validation et l'état du bouton OK.
         */
        private void refreshValidation() {
            String text = formulaField.getText();
            String problem = checkEntry(engine, text);
            okBtn.setEnabled(problem == null);
            statusArea.setToolTipText(problem);
            if (problem == null) {
                statusArea.setForeground(new Color(22, 101, 52));
                statusArea.setText("✓ Syntaxe valide");
            } else {
                // Formule pas encore commencée : information neutre, pas erreur
                boolean notStarted = text.trim().length() <= 1;
                statusArea.setForeground(notStarted
                        ? new Color(100, 116, 139) : new Color(185, 28, 28));
                statusArea.setText(problem);
            }
        }

        /**
         * Insère le texte de la fonction sélectionnée dans le champ formule à
         * la position du curseur.
         */
        private void insertIntoFormula(String funcText) {
            int caretPos = formulaField.getCaretPosition();
            String current = formulaField.getText();
            String newText = current.substring(0, caretPos)
                    + funcText
                    + current.substring(caretPos);
            formulaField.setText(newText);
            // Positionner le curseur à l'intérieur des parenthèses
            int newPos = caretPos + funcText.indexOf('(') + 1;
            if (funcText.contains("(")) {
                formulaField.setCaretPosition(
                        Math.min(newPos, newText.length()));
            } else {
                formulaField.setCaretPosition(
                        caretPos + funcText.length());
            }
            formulaField.requestFocus();
        }

        /**
         * Vrai si l'utilisateur a cliqué OK.
         */
        public boolean isConfirmed() {
            return confirmed;
        }

        /**
         * Retourne la formule saisie.
         */
        public String getFormula() {
            return formula;
        }

        /**
         * Retourne le format de nombre sélectionné.
         */
        public String getNumberFormat() {
            return numberFormat;
        }
    }