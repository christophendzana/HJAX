package hsupertable.view;

import hcomponents.HCheckBox;

import javax.swing.*;

public class HCheckBoxEditor extends DefaultCellEditor {

    public HCheckBoxEditor() {
        super(new HCheckBox());
        HCheckBox box = (HCheckBox) getComponent();
        box.setHorizontalAlignment(SwingConstants.CENTER);
        box.setOpaque(false);
    }
}