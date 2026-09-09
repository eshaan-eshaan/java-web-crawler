package com.eshaan.crawler.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

/**
 * The one extra screen: start a crawl and watch jobs run.
 *
 * <p>The form mirrors {@code POST /crawls} from the REST API. Crawl progress here
 * is simulated with a {@link Timer} so the interface can be shown before the
 * back end is wired in.
 */
@SuppressWarnings("serial")
final class DashboardFrame extends JFrame {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final String username;
    private final Random random = new Random();
    private int nextJobId = 1;

    private final JTextArea seedArea = new JTextArea(
            "https://example.com/\nhttps://books.toscrape.com/");
    private final JSpinner depthSpinner = new JSpinner(new SpinnerNumberModel(2, 0, 10, 1));
    private final JSpinner pagesSpinner = new JSpinner(new SpinnerNumberModel(100, 1, 5000, 50));
    private final JComboBox<String> scopeCombo =
            new JComboBox<>(new String[]{"SAME_DOMAIN", "SUBDOMAINS", "ANY"});

    private final DefaultTableModel jobsModel = new DefaultTableModel(
            new Object[]{"#", "Seed URL(s)", "Status", "Pages", "Errors", "Started"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable jobsTable = new JTable(jobsModel);
    private final JTextArea logArea = new JTextArea();

    /** Full data for every job started this session, keyed by job id. */
    private final Map<Integer, Job> jobsById = new LinkedHashMap<>();

    DashboardFrame(String username) {
        super("Web Crawler — Control Panel");
        this.username = username;
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(960, 640);
        setMinimumSize(new Dimension(840, 560));
        setContentPane(build());
        setLocationRelativeTo(null);
        log("Ready. Configure a crawl on the left and press Start crawl.  (prototype — results are simulated)");
    }

    private JComponent build() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(header(), BorderLayout.NORTH);

        JPanel columns = new JPanel(new BorderLayout());
        columns.setBackground(Theme.BG);
        columns.add(formColumn(), BorderLayout.WEST);
        columns.add(resultsColumn(), BorderLayout.CENTER);
        root.add(columns, BorderLayout.CENTER);

        root.add(statusBar(), BorderLayout.SOUTH);
        return root;
    }

    private JComponent header() {
        JPanel h = new JPanel(new BorderLayout());
        h.setBackground(Theme.ACCENT);
        h.setBorder(new EmptyBorder(16, 24, 16, 24));

        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        JLabel title = Theme.label("Web Crawler", Theme.bold(17f), Color.WHITE);
        JLabel sub = Theme.label("Control Panel", Theme.plain(12f), Theme.ON_ACCENT_SOFT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        left.add(title);
        left.add(Box.createVerticalStrut(2));
        left.add(sub);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 6));
        right.setOpaque(false);
        right.add(Theme.label("Signed in as " + username, Theme.plain(12f), Theme.ON_ACCENT_SOFT));
        JButton signOut = Theme.linkButton("Sign out");
        signOut.setForeground(Color.WHITE);
        signOut.addActionListener(e -> {
            // Show the login window before disposing this one, so a displayable
            // window always exists and the app doesn't shut down.
            new LoginFrame().setVisible(true);
            dispose();
        });
        right.add(signOut);

        h.add(left, BorderLayout.WEST);
        h.add(right, BorderLayout.EAST);
        return h;
    }

    private JComponent formColumn() {
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setBackground(Theme.BG);
        wrap.setBorder(new EmptyBorder(20, 24, 20, 12));
        wrap.setPreferredSize(new Dimension(340, 10));

        JPanel card = new JPanel(new GridBagLayout());
        card.setBackground(Theme.SURFACE);
        card.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(22, 22, 22, 22)));

        int row = 0;
        addRow(card, Theme.label("Start a new crawl", Theme.bold(15f), Theme.INK), row++, 0);
        addRow(card, Theme.label("Mirrors POST /crawls in the REST API",
                Theme.plain(11.5f), Theme.INK_MUTED), row++, 2);

        seedArea.setFont(Theme.plain(13f));
        seedArea.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane seedScroll = new JScrollPane(seedArea);
        seedScroll.setBorder(new LineBorder(Theme.BORDER, 1, true));
        seedScroll.setPreferredSize(new Dimension(10, 92));
        addRow(card, fieldLabel("Seed URLs  —  one per line"), row++, 16);
        addRow(card, seedScroll, row++, 5);

        depthSpinner.setFont(Theme.plain(13f));
        pagesSpinner.setFont(Theme.plain(13f));

        addRow(card, fieldLabel("Max depth"), row++, 16);
        addRow(card, depthSpinner, row++, 5);

        addRow(card, fieldLabel("Max pages"), row++, 16);
        addRow(card, pagesSpinner, row++, 5);

        addRow(card, fieldLabel("Domain scope"), row++, 16);
        scopeCombo.setFont(Theme.plain(13f));
        scopeCombo.setBackground(Theme.SURFACE);
        addRow(card, scopeCombo, row++, 5);

        Theme.FlatButton start = new Theme.FlatButton("Start crawl");
        start.addActionListener(e -> startCrawl());
        addRow(card, start, row++, 22);

        wrap.add(card, BorderLayout.NORTH);
        return wrap;
    }

    private JComponent resultsColumn() {
        JPanel wrap = new JPanel(new BorderLayout(0, 14));
        wrap.setBackground(Theme.BG);
        wrap.setBorder(new EmptyBorder(20, 12, 20, 24));

        wrap.add(Theme.label("Crawl jobs", Theme.bold(15f), Theme.INK), BorderLayout.NORTH);

        jobsTable.setRowHeight(28);
        jobsTable.setFont(Theme.plain(12.5f));
        jobsTable.setShowGrid(false);
        jobsTable.setIntercellSpacing(new Dimension(0, 0));
        jobsTable.setFillsViewportHeight(true);
        jobsTable.setSelectionBackground(new Color(0xE9, 0xEF, 0xFC));
        jobsTable.setSelectionForeground(Theme.INK);
        jobsTable.getTableHeader().setFont(Theme.bold(11.5f));
        jobsTable.getTableHeader().setReorderingAllowed(false);
        int[] widths = {36, 250, 96, 58, 58, 82};
        for (int i = 0; i < widths.length; i++) {
            jobsTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        jobsTable.getColumnModel().getColumn(2).setCellRenderer(new StatusRenderer());
        jobsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && jobsTable.getSelectedRow() >= 0) {
                    openSelectedResults();
                }
            }
        });

        JScrollPane tableScroll = new JScrollPane(jobsTable);
        tableScroll.setBorder(new LineBorder(Theme.BORDER, 1, true));

        JButton viewResults = Theme.linkButton("Open results");
        viewResults.addActionListener(e -> openSelectedResults());
        JPanel tableActions = new JPanel(new BorderLayout());
        tableActions.setBackground(Theme.BG);
        tableActions.add(Theme.label("Double-click a job to open its results",
                Theme.plain(11f), Theme.INK_MUTED), BorderLayout.WEST);
        tableActions.add(viewResults, BorderLayout.EAST);

        JPanel tableWrap = new JPanel(new BorderLayout(0, 6));
        tableWrap.setBackground(Theme.BG);
        tableWrap.add(tableScroll, BorderLayout.CENTER);
        tableWrap.add(tableActions, BorderLayout.SOUTH);
        wrap.add(tableWrap, BorderLayout.CENTER);

        logArea.setEditable(false);
        logArea.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
        logArea.setForeground(Theme.INK_MUTED);
        logArea.setBackground(Theme.SURFACE);
        logArea.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER, 1, true), new EmptyBorder(0, 0, 0, 0)));
        logScroll.setPreferredSize(new Dimension(10, 140));

        JPanel logWrap = new JPanel(new BorderLayout(0, 6));
        logWrap.setBackground(Theme.BG);
        logWrap.add(Theme.label("Activity", Theme.bold(12.5f), Theme.INK_MUTED), BorderLayout.NORTH);
        logWrap.add(logScroll, BorderLayout.CENTER);
        wrap.add(logWrap, BorderLayout.SOUTH);
        return wrap;
    }

    private JComponent statusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Theme.SURFACE);
        bar.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
                new EmptyBorder(7, 24, 7, 24)));
        bar.add(Theme.label("Prototype UI  ·  not connected to the crawler back end",
                Theme.plain(11.5f), Theme.INK_MUTED), BorderLayout.WEST);
        bar.add(Theme.label("Advanced Java", Theme.plain(11.5f), Theme.INK_MUTED), BorderLayout.EAST);
        return bar;
    }

    private JLabel fieldLabel(String text) {
        return Theme.label(text.toUpperCase(), Theme.bold(11f), Theme.INK_MUTED);
    }

    private void addRow(JPanel card, JComponent comp, int gridY, int topInset) {
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = gridY;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;
        gc.insets = new Insets(topInset, 0, 0, 0);
        card.add(comp, gc);
    }

    private void startCrawl() {
        List<String> seeds = new ArrayList<>();
        for (String line : seedArea.getText().split("\\R")) {
            String s = line.trim();
            if (!s.isEmpty()) {
                seeds.add(s);
            }
        }
        if (seeds.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Add at least one seed URL.", "Nothing to crawl",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        int id = nextJobId++;
        int depth = (Integer) depthSpinner.getValue();
        int maxPages = (Integer) pagesSpinner.getValue();
        String scope = (String) scopeCombo.getSelectedItem();
        int target = Math.min(maxPages, 25 + random.nextInt(95));

        Job job = new Job(id, seeds, depth, maxPages, scope, LocalTime.now().format(CLOCK));
        job.pages.addAll(Job.fakePages(seeds, target, depth, random));
        jobsById.put(id, job);

        String seedLabel = seeds.get(0) + (seeds.size() > 1 ? "  +" + (seeds.size() - 1) + " more" : "");
        int rowIndex = jobsModel.getRowCount();
        jobsModel.addRow(new Object[]{id, seedLabel, "RUNNING", 0, 0, job.startedAt});
        jobsTable.setRowSelectionInterval(rowIndex, rowIndex);

        log(String.format("▶  Job #%d started  —  depth=%d, maxPages=%d, scope=%s, seeds=%d",
                id, depth, maxPages, scope, seeds.size()));

        simulateProgress(job, rowIndex);
    }

    private void simulateProgress(Job job, int rowIndex) {
        final int target = job.pages.size();
        final int[] pages = {0};
        Timer timer = new Timer(340, null);
        timer.addActionListener(ev -> {
            pages[0] = Math.min(target, pages[0] + 4 + random.nextInt(14));
            job.pagesFound = pages[0];
            jobsModel.setValueAt(pages[0], rowIndex, 3);
            if (pages[0] >= target) {
                job.status = "COMPLETED";
                job.pagesFound = target;
                jobsModel.setValueAt("COMPLETED", rowIndex, 2);
                log(String.format("✔  Job #%d complete  —  %d pages, 0 errors", job.id, target));
                ((Timer) ev.getSource()).stop();
            }
        });
        timer.setInitialDelay(300);
        timer.start();
    }

    private void openSelectedResults() {
        int viewRow = jobsTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Select a crawl job first.",
                    "No job selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object idValue = jobsModel.getValueAt(jobsTable.convertRowIndexToModel(viewRow), 0);
        Job job = jobsById.get(((Number) idValue).intValue());
        if (job == null) {
            return;
        }
        new ResultsFrame(job, () -> setVisible(true)).setVisible(true);
        setVisible(false);
    }

    private void log(String line) {
        logArea.append(LocalTime.now().format(CLOCK) + "  " + line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    /** Colours the Status cell: blue while running, green when complete. */
    @SuppressWarnings("serial")
    private static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focused, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            String status = String.valueOf(value);
            if (!selected) {
                comp.setForeground("COMPLETED".equals(status) ? Theme.OK
                        : "RUNNING".equals(status) ? Theme.ACCENT : Theme.INK);
            }
            comp.setFont(Theme.bold(12f));
            setHorizontalAlignment(SwingConstants.LEFT);
            return comp;
        }
    }
}
