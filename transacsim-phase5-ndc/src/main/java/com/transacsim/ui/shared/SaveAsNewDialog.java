package com.transacsim.ui.shared;

import com.transacsim.db.BatchTagDAO;
import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.util.List;

/**
 * "Guardar como nueva transacción" dialog.
 *
 * Layout (MigLayout-free, pure Swing):
 *
 *   ┌──────────────────────────────────────────────────────┐
 *   │  Guardar como nueva transacción                      │
 *   ├──────────────────────────────────────────────────────┤
 *   │                                                      │
 *   │  Nombre de la transacción *                          │
 *   │  ┌──────────────────────────────────────────────┐   │
 *   │  │ compra en pesos (copia)                      │   │
 *   │  └──────────────────────────────────────────────┘   │
 *   │                                                      │
 *   │  Grupo (batch)                                       │
 *   │  ┌──────────────────────────────────────────────┐   │
 *   │  │ — seleccione el grupo —                    ▼ │   │
 *   │  └──────────────────────────────────────────────┘   │
 *   │                                                      │
 *   │  ℹ Agrupa transacciones para Stress Test,           │
 *   │    Replay y Regression.                              │
 *   │                                                      │
 *   ├──────────────────────────────────────────────────────┤
 *   │                  [ 💾 Guardar ]  [ Cancelar ]        │
 *   └──────────────────────────────────────────────────────┘
 */
public class SaveAsNewDialog extends JDialog {

    private static final String NONE_OPTION   = "— seleccione el grupo —";
    private static final String MANAGE_OPTION = "⚙  Gestionar grupos...";

    private final Transaction   sourceTx;
    private final TransactionDAO txDao  = new TransactionDAO();
    private final BatchTagDAO    tagDao = new BatchTagDAO();

    private JTextField        fName;
    private JComboBox<String> cbBatch;

    private boolean     confirmed = false;
    private Transaction result    = null;

    // ─────────────────────────────────────────────────────

    public SaveAsNewDialog(Window owner, Transaction source) {
        super(owner, "Guardar como nueva transacción", ModalityType.APPLICATION_MODAL);
        this.sourceTx = source;
        buildUI();
        pack();
        setMinimumSize(new Dimension(460, getHeight()));
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    // ── Build ─────────────────────────────────────────────

    private void buildUI() {
        setLayout(new BorderLayout());
        add(buildForm(),    BorderLayout.CENTER);
        add(buildButtons(), BorderLayout.SOUTH);
        reloadBatchCombo(sourceTx != null ? sourceTx.getBatchName() : null);
    }

    private JPanel buildForm() {
        // Outer panel with padding
        JPanel outer = new JPanel();
        outer.setLayout(new BoxLayout(outer, BoxLayout.Y_AXIS));
        outer.setBorder(new EmptyBorder(18, 20, 10, 20));

        // ── Nombre ──────────────────────────────────────
        outer.add(fieldLabel("Nombre de la transacción *"));
        outer.add(Box.createRigidArea(new Dimension(0, 4)));

        fName = new JTextField(sourceTx != null && sourceTx.getName() != null
            ? sourceTx.getName() + " (copia)" : "");
        fName.setFont(UIConstants.FONT_SMALL);
        fName.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        outer.add(fName);
        outer.add(Box.createRigidArea(new Dimension(0, 14)));

        // ── Grupo (batch) ────────────────────────────────
        outer.add(fieldLabel("Grupo (batch)"));
        outer.add(Box.createRigidArea(new Dimension(0, 4)));

        cbBatch = new JComboBox<>();
        cbBatch.setFont(UIConstants.FONT_SMALL);
        cbBatch.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        cbBatch.addActionListener(e -> onBatchSelected());
        outer.add(cbBatch);
        outer.add(Box.createRigidArea(new Dimension(0, 12)));

        // ── Hint ────────────────────────────────────────
        JLabel hint = new JLabel(
            "<html><font color='#888888'><i>ℹ  El grupo agrupa transacciones para "
            + "Stress Test, Replay y Regression Runner.</i></font></html>");
        hint.setFont(new Font("Arial", Font.PLAIN, 11));
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        outer.add(hint);
        outer.add(Box.createRigidArea(new Dimension(0, 4)));

        return outer;
    }

    private JPanel buildButtons() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        p.setBorder(new MatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));

        JButton btnSave = new JButton("💾  Guardar");
        btnSave.setFont(UIConstants.FONT_BUTTON);
        btnSave.setForeground(UIConstants.COLOR_SUCCESS);
        btnSave.setFocusPainted(false);
        btnSave.setDefaultCapable(true);
        getRootPane().setDefaultButton(btnSave);
        btnSave.addActionListener(e -> doSave());

        JButton btnCancel = new JButton("Cancelar");
        btnCancel.setFont(UIConstants.FONT_SMALL);
        btnCancel.setFocusPainted(false);
        btnCancel.addActionListener(e -> dispose());

        p.add(btnSave);
        p.add(btnCancel);
        return p;
    }

    // ── Helpers ───────────────────────────────────────────

    private JLabel fieldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(UIConstants.FONT_SMALL);
        l.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private void onBatchSelected() {
        if (MANAGE_OPTION.equals(cbBatch.getSelectedItem())) {
            SwingUtilities.invokeLater(() -> {
                cbBatch.setSelectedIndex(0);          // reset to "— seleccione —"
                new BatchTagManagerDialog(this).setVisible(true);
                reloadBatchCombo(null);               // reload after manager closes
            });
        }
    }

    // ── Data ──────────────────────────────────────────────

    private void reloadBatchCombo(String preselect) {
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() throws Exception {
                return tagDao.findAllNames();
            }
            protected void done() {
                try {
                    List<String> names = get();
                    cbBatch.removeAllItems();
                    cbBatch.addItem(NONE_OPTION);
                    names.forEach(cbBatch::addItem);
                    cbBatch.addItem(MANAGE_OPTION);

                    // Pre-select if editing an existing transaction
                    if (preselect != null && !preselect.isBlank()) {
                        for (int i = 0; i < cbBatch.getItemCount(); i++) {
                            if (preselect.equals(cbBatch.getItemAt(i))) {
                                cbBatch.setSelectedIndex(i);
                                return;
                            }
                        }
                    }
                    cbBatch.setSelectedIndex(0);    // default: "— seleccione —"
                } catch (Exception ex) {
                    cbBatch.removeAllItems();
                    cbBatch.addItem(NONE_OPTION);
                    cbBatch.addItem(MANAGE_OPTION);
                }
            }
        }.execute();
    }

    // ── Save ──────────────────────────────────────────────

    private void doSave() {
        String name = fName.getText().trim();
        if (name.isBlank()) {
            JOptionPane.showMessageDialog(this,
                "El nombre no puede estar vacío.", "Atención", JOptionPane.WARNING_MESSAGE);
            fName.requestFocus();
            return;
        }

        String batch = (String) cbBatch.getSelectedItem();
        if (NONE_OPTION.equals(batch) || MANAGE_OPTION.equals(batch)) batch = null;

        Transaction tx = sourceTx != null ? sourceTx.copy() : new Transaction();
        tx.setId(null);
        tx.setName(name);
        tx.setBatchName(batch);

        new SwingWorker<Transaction, Void>() {
            protected Transaction doInBackground() throws Exception {
                return txDao.save(tx);
            }
            protected void done() {
                try {
                    result    = get();
                    confirmed = true;
                    dispose();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(SaveAsNewDialog.this,
                        "Error al guardar: " + ex.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    // ── Public API ────────────────────────────────────────

    /** Opens the dialog and blocks. Returns true if the user saved. */
    public boolean showAndWait() {
        setVisible(true);      // blocks because modal
        return confirmed;
    }

    public Transaction getSavedTransaction() { return result; }
}
