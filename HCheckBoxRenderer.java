package hsupertable.view;

import hcomponents.HCheckBox;

import javax.swing.*;
import javax.swing.plaf.UIResource;
import javax.swing.table.TableCellRenderer;
import java.awt.*;

public class HCheckBoxRenderer extends HCheckBox
        implements TableCellRenderer, UIResource {

    @Override
    public Component getTableCellRendererComponent(
            JTable table, Object value, boolean isSelected,
            boolean hasFocus, int row, int column) {

        setText("");
        setSelected(Boolean.TRUE.equals(value));
        setHorizontalAlignment(SwingConstants.CENTER);
        setOpaque(false);
        return this;
    }
}