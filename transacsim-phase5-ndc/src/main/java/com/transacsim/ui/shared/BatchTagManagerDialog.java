package com.transacsim.ui.shared;

import com.transacsim.db.BatchTagDAO;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.util.List;

/**
 * Modal dialog for managing batch tags (Alta / Baja / Modificación).
 *
 * Accessible from:
 *   - EmitterWindow toolbar → "🏷 Gestionar Batches"
 *   - AcquirerWindow toolbar → "🏷 Gestionar Batches"
 *   - Save As New dialog → link "Gestionar..."
 */
public class BatchTagManagerDialog extends JDialog {

    private final BatchTagDAO dao = new BatchTagDAO();

    private JTable  table;
    private TagModel model;

    private JTextField fName, fDesc, fColor;
    private JButton btnAdd, btnUpdate, btnDelete, btnClose;
    private JLabel  lblStatus;

    private int selectedId = -1;  // id of the row being edited

    public BatchTagManagerDialog(Window owner) {
        super(owner, "Gestionar Grupos de Transacciones (Batch Tags)", ModalityType.APPLICATION_MODAL);
        initUI();
        setSize(700, 480);
        setMinimumSize(new Dimension(560, 380));
        setLocationRelativeTo(owner);
        loadData();
    }

    // ── UI ────────────────────────────────────────────────────

    private void initUI() {
        setLayout(new BorderLayout(8, 8));
        getRootPane().setBorder(new EmptyBorder(12, 12, 12, 12));

        add(buildTablePanel(), BorderLayout.CENTER);
        add(buildFormPanel(),  BorderLayout.SOUTH);
    }

    private JPanel buildTablePanel() {
        JPanel p = new JPanel(new BorderLayout());

        JLabel title = new JLabel("Grupos disponibles:");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setBorder(new EmptyBorder(0, 0, 6, 0));
        p.add(title, BorderLayout.NORTH);

        model = new TagModel();
        table = new JTable(model);
        table.setFont(UIConstants.FONT_MONO_SMALL);
        table.setRowHeight(28);
        table.setShowGrid(false);
        table.setBackground(UIConstants.COLOR_PANEL_BG);
        table.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        table.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        table.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        table.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        table.getTableHeader().setFont(UIConstants.FONT_SMALL);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setMaxWidth(45);
        table.getColumnModel().getColumn(1).setPreferredWidth(180);
        table.getColumnModel().getColumn(2).setPreferredWidth(280);
        table.getColumnModel().getColumn(3).setMaxWidth(60);

        // Color swatch renderer for the color column
        table.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(
                    JTable t, Object v, boolean sel, boolean f, int r, int c) {
                JLabel l = new JLabel("  ");
                String hex = v != null ? v.toString() : "#607D8B";
                try { l.setBackground(Color.decode(hex)); l.setOpaque(true); }
                catch (Exception ignored) {}
                return l;
            }
        });

        // Row striping
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(
                    JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(
                    r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return comp;
            }
        });

        // Selection → populate form
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = table.getSelectedRow();
                if (row >= 0) populateForm(row);
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildFormPanel() {
        JPanel outer = new JPanel(new BorderLayout(0, 8));

        // Form fields
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
                "Datos del grupo"),
            new EmptyBorder(8, 8, 8, 8)));

        GridBagConstraints lc = new GridBagConstraints();
        lc.anchor = GridBagConstraints.WEST;
        lc.insets = new Insets(4, 4, 4, 8);
        GridBagConstraints fc = new GridBagConstraints();
        fc.fill = GridBagConstraints.HORIZONTAL;
        fc.weightx = 1.0;
        fc.insets = new Insets(4, 0, 4, 4);
        fc.gridwidth = GridBagConstraints.REMAINDER;

        fName  = new JTextField();
        fDesc  = new JTextField();
        fColor = new JTextField("#607D8B");
        fColor.setPreferredSize(new Dimension(90, 26));

        addFormRow(form, "Nombre *:",         fName,  lc, fc, 0);
        addFormRow(form, "Descripción:",      fDesc,  lc, fc, 1);

        // Color row with preview button
        GridBagConstraints lc2 = (GridBagConstraints) lc.clone(); lc2.gridy = 2;
        GridBagConstraints fc2 = (GridBagConstraints) fc.clone();
        fc2.gridy = 2; fc2.gridwidth = 1; fc2.fill = GridBagConstraints.NONE;
        JLabel colorLbl = new JLabel("Color (HEX):");
        colorLbl.setFont(UIConstants.FONT_SMALL);
        colorLbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        form.add(colorLbl, lc2);
        JPanel colorRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        colorRow.setOpaque(false);
        colorRow.add(fColor);
        JButton pickColor = new JButton("🎨");
        pickColor.setFont(UIConstants.FONT_SMALL);
        pickColor.setToolTipText("Elegir color");
        pickColor.addActionListener(e -> {
            Color chosen = JColorChooser.showDialog(this, "Elegir color del grupo", parseColor(fColor.getText()));
            if (chosen != null)
                fColor.setText(String.format("#%02X%02X%02X", chosen.getRed(), chosen.getGreen(), chosen.getBlue()));
        });
        colorRow.add(pickColor);
        form.add(colorRow, fc2);

        outer.add(form, BorderLayout.CENTER);

        // Action buttons + status
        JPanel actions = new JPanel(new BorderLayout(8, 0));
        actions.setOpaque(false);

        lblStatus = new JLabel(" ");
        lblStatus.setFont(UIConstants.FONT_SMALL);
        lblStatus.setForeground(UIConstants.COLOR_TEXT_MUTED);
        actions.add(lblStatus, BorderLayout.WEST);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnPanel.setOpaque(false);

        btnAdd    = actionBtn("+ Agregar",  UIConstants.COLOR_SUCCESS);
        btnUpdate = actionBtn("✎ Guardar",  UIConstants.COLOR_ACCENT);
        btnDelete = actionBtn("✕ Eliminar", UIConstants.COLOR_DANGER);
        btnClose  = actionBtn("Cerrar",     UIConstants.COLOR_TEXT_SECONDARY);

        btnUpdate.setEnabled(false);
        btnDelete.setEnabled(false);

        btnAdd.addActionListener(e    -> doAdd());
        btnUpdate.addActionListener(e -> doUpdate());
        btnDelete.addActionListener(e -> doDelete());
        btnClose.addActionListener(e  -> dispose());

        btnPanel.add(btnAdd);
        btnPanel.add(btnUpdate);
        btnPanel.add(btnDelete);
        btnPanel.add(new JSeparator(JSeparator.VERTICAL));
        btnPanel.add(btnClose);
        actions.add(btnPanel, BorderLayout.EAST);

        outer.add(actions, BorderLayout.SOUTH);
        return outer;
    }

    private void addFormRow(JPanel p, String label, JComponent field,
                             GridBagConstraints lc, GridBagConstraints fc, int row) {
        GridBagConstraints l2 = (GridBagConstraints) lc.clone(); l2.gridy = row;
        GridBagConstraints f2 = (GridBagConstraints) fc.clone(); f2.gridy = row;
        JLabel lbl = new JLabel(label);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(lbl, l2);
        field.setFont(UIConstants.FONT_SMALL);
        p.add(field, f2);
    }

    // ── Actions ───────────────────────────────────────────────

    private void doAdd() {
        String name = fName.getText().trim();
        if (name.isBlank()) { status("✗ El nombre es obligatorio", UIConstants.COLOR_DANGER); return; }
        try {
            if (dao.exists(name)) { status("✗ Ya existe un grupo con ese nombre", UIConstants.COLOR_DANGER); return; }
            dao.insert(name, fDesc.getText().trim(), fColor.getText().trim());
            status("✓ Grupo '" + name + "' creado", UIConstants.COLOR_SUCCESS);
            clearForm();
            loadData();
        } catch (Exception ex) {
            status("✗ Error: " + ex.getMessage(), UIConstants.COLOR_DANGER);
        }
    }

    private void doUpdate() {
        if (selectedId < 0) return;
        String name = fName.getText().trim();
        if (name.isBlank()) { status("✗ El nombre es obligatorio", UIConstants.COLOR_DANGER); return; }
        try {
            String oldName = model.getTag(table.getSelectedRow()).name();
            dao.update(selectedId, name, fDesc.getText().trim(), fColor.getText().trim());
            if (!oldName.equals(name)) dao.renameBatch(oldName, name);
            status("✓ Grupo actualizado", UIConstants.COLOR_SUCCESS);
            loadData();
        } catch (Exception ex) {
            status("✗ Error: " + ex.getMessage(), UIConstants.COLOR_DANGER);
        }
    }

    private void doDelete() {
        if (selectedId < 0) return;
        String name = model.getTag(table.getSelectedRow()).name();
        int confirm = JOptionPane.showConfirmDialog(this,
            "<html>¿Eliminar el grupo <b>" + name + "</b>?<br>" +
            "Las transacciones de este grupo quedarán sin grupo asignado.<br>" +
            "<font color='red'>Esta acción no se puede deshacer.</font></html>",
            "Confirmar eliminación", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;
        try {
            dao.delete(selectedId, name);
            status("✓ Grupo eliminado", UIConstants.COLOR_SUCCESS);
            clearForm();
            loadData();
        } catch (Exception ex) {
            status("✗ Error: " + ex.getMessage(), UIConstants.COLOR_DANGER);
        }
    }

    // ── Helpers ───────────────────────────────────────────────

    private void loadData() {
        try {
            List<BatchTagDAO.BatchTag> tags = dao.findAll();
            model.setTags(tags);
        } catch (Exception e) {
            status("✗ Error cargando datos: " + e.getMessage(), UIConstants.COLOR_DANGER);
        }
    }

    private void populateForm(int row) {
        BatchTagDAO.BatchTag tag = model.getTag(row);
        selectedId = tag.id();
        fName.setText(tag.name());
        fDesc.setText(tag.description() != null ? tag.description() : "");
        fColor.setText(tag.color() != null ? tag.color() : "#607D8B");
        btnUpdate.setEnabled(true);
        btnDelete.setEnabled(true);
    }

    private void clearForm() {
        selectedId = -1;
        fName.setText("");
        fDesc.setText("");
        fColor.setText("#607D8B");
        btnUpdate.setEnabled(false);
        btnDelete.setEnabled(false);
        table.clearSelection();
    }

    private void status(String msg, Color color) {
        lblStatus.setText(msg);
        lblStatus.setForeground(color);
        Timer t = new Timer(4000, e -> lblStatus.setText(" "));
        t.setRepeats(false);
        t.start();
    }

    private Color parseColor(String hex) {
        try { return Color.decode(hex); } catch (Exception e) { return Color.GRAY; }
    }

    private JButton actionBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_SMALL);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(4, 10, 4, 10)));
        return b;
    }

    // ── Table model ───────────────────────────────────────────

    static class TagModel extends AbstractTableModel {
        private static final String[] COLS = {"ID", "Nombre", "Descripción", "Color"};
        private List<BatchTagDAO.BatchTag> tags = new java.util.ArrayList<>();

        void setTags(List<BatchTagDAO.BatchTag> t) { tags = t; fireTableDataChanged(); }
        BatchTagDAO.BatchTag getTag(int r) { return tags.get(r); }

        @Override public int getRowCount()    { return tags.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }

        @Override public Object getValueAt(int r, int c) {
            BatchTagDAO.BatchTag t = tags.get(r);
            return switch (c) {
                case 0 -> t.id();
                case 1 -> t.name();
                case 2 -> t.description() != null ? t.description() : "";
                case 3 -> t.color() != null ? t.color() : "#607D8B";
                default -> "";
            };
        }
    }
}
