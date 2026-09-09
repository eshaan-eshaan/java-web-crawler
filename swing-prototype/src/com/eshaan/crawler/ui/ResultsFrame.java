package com.eshaan.crawler.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

/**
 * Third screen: the crawled URLs for one {@link Job}, with a URL filter and a
 * "Download report" action that saves the list as CSV.
 */
@SuppressWarnings("serial")
final class ResultsFrame extends JFrame {

    private final Job job;
    private final DefaultTableModel model;
    private final TableRowSorter<TableModel> sorter;
    private final JTextField filterField = new JTextField(22);
    private final JLabel countLabel = Theme.label("", Theme.plain(11.5f), Theme.INK_MUTED);

    ResultsFrame(Job job, Runnable onBack) {
        super("Web Crawler — Crawl #" + job.id + " results");
        this.job = job;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(920, 600);
        setMinimumSize(new Dimension(760, 500));
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                onBack.run();
            }
        });

        model = new DefaultTableModel(new Object[]{"URL", "HTTP", "Depth", "Title", "Fetched at"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        for (Job.Page p : job.visiblePages()) {
            model.addRow(new Object[]{p.url(), p.httpStatus(), p.depth(), p.title(), p.fetchedAt()});
        }

        JTable table = new JTable(model);
        sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        styleTable(table);

        setContentPane(buildContent(table, onBack));
        setLocationRelativeTo(null);
        refreshCount();

        filterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });
    }

    private JComponent buildContent(JTable table, Runnable onBack) {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(header(onBack), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBackground(Theme.BG);
        body.setBorder(new EmptyBorder(18, 24, 18, 24));
        body.add(toolbar(), BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(new LineBorder(Theme.BORDER, 1, true));
        body.add(scroll, BorderLayout.CENTER);
        body.add(countLabel, BorderLayout.SOUTH);

        root.add(body, BorderLayout.CENTER);
        return root;
    }

    private JComponent header(Runnable onBack) {
        JPanel h = new JPanel(new BorderLayout());
        h.setBackground(Theme.ACCENT);
        h.setBorder(new EmptyBorder(16, 24, 16, 24));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        JLabel title = Theme.label("Crawl #" + job.id + "  —  Results", Theme.bold(17f), Color.WHITE);
        JLabel sub = Theme.label(
                job.pages.size() + " pages  ·  scope " + job.scope + "  ·  started " + job.startedAt,
                Theme.plain(12f), Theme.ON_ACCENT_SOFT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        left.add(title);
        left.add(javax.swing.Box.createVerticalStrut(2));
        left.add(sub);

        JButton back = Theme.linkButton("Back to control panel");
        back.setForeground(Color.WHITE);
        back.addActionListener(e -> dispose());

        h.add(left, BorderLayout.WEST);
        h.add(back, BorderLayout.EAST);
        return h;
    }

    private JComponent toolbar() {
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setBackground(Theme.BG);

        JPanel filterGroup = new JPanel(new BorderLayout(8, 0));
        filterGroup.setBackground(Theme.BG);
        filterGroup.add(Theme.label("FILTER BY URL", Theme.bold(11f), Theme.INK_MUTED), BorderLayout.WEST);
        Theme.styleField(filterField);
        filterGroup.add(filterField, BorderLayout.CENTER);

        Theme.FlatButton download = new Theme.FlatButton("Download report  (CSV)");
        download.addActionListener(e -> downloadReport());

        bar.add(filterGroup, BorderLayout.CENTER);
        bar.add(download, BorderLayout.EAST);
        return bar;
    }

    private void styleTable(JTable table) {
        table.setRowHeight(26);
        table.setFont(Theme.plain(12.5f));
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        table.setSelectionBackground(new Color(0xE9, 0xEF, 0xFC));
        table.setSelectionForeground(Theme.INK);
        table.getTableHeader().setFont(Theme.bold(11.5f));
        table.getTableHeader().setReorderingAllowed(false);

        int[] widths = {380, 60, 60, 190, 150};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.getColumnModel().getColumn(1).setCellRenderer(new HttpStatusRenderer());
    }

    private void applyFilter() {
        String query = filterField.getText().trim();
        if (query.isEmpty()) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(query), 0));
        }
        refreshCount();
    }

    private void refreshCount() {
        int shown = sorter.getViewRowCount();
        int total = model.getRowCount();
        countLabel.setText(shown == total
                ? total + " pages"
                : shown + " of " + total + " pages shown");
    }

    private void downloadReport() {
        javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
        chooser.setDialogTitle("Save crawl report");
        chooser.setSelectedFile(new File("crawl-" + job.id + "-report.csv"));
        chooser.setFileFilter(new FileNameExtensionFilter("CSV spreadsheet (*.csv)", "csv"));
        if (chooser.showSaveDialog(this) != javax.swing.JFileChooser.APPROVE_OPTION) {
            return;
        }
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase().endsWith(".csv")) {
            file = new File(file.getParentFile(), file.getName() + ".csv");
        }
        try {
            Job.writeReport(file, job);
            JOptionPane.showMessageDialog(this,
                    "Saved " + job.visiblePages().size() + " crawled URLs to:\n" + file.getAbsolutePath(),
                    "Report saved", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Could not save the report:\n" + ex.getMessage(),
                    "Save failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Green for 2xx, amber for 3xx, red for 4xx/5xx. */
    @SuppressWarnings("serial")
    private static final class HttpStatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focused, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            int code = value instanceof Integer ? (Integer) value : 0;
            if (!selected) {
                comp.setForeground(code >= 400 ? Theme.DANGER
                        : code >= 300 ? new Color(0x98, 0x6A, 0x12)
                        : Theme.OK);
            }
            setHorizontalAlignment(SwingConstants.CENTER);
            return comp;
        }
    }
}
