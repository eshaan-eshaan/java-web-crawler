package com.eshaan.crawler.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;

/**
 * Sign-in screen. Demo credentials: {@code admin} / {@code crawler123}.
 * On success it opens the {@link DashboardFrame}.
 */
@SuppressWarnings("serial")
final class LoginFrame extends JFrame {

    private static final String DEMO_USER = "admin";
    private static final String DEMO_PASS = "crawler123";

    private final JTextField userField = new JTextField();
    private final JPasswordField passField = new JPasswordField();
    private final JLabel errorLabel = Theme.label(" ", Theme.plain(12.5f), Theme.DANGER);
    private Theme.FlatButton signInButton;

    LoginFrame() {
        super("Web Crawler — Sign in");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(440, 560);
        setMinimumSize(new Dimension(400, 520));
        setContentPane(buildContent());
        getRootPane().setDefaultButton(signInButton);
        setLocationRelativeTo(null);
    }

    private JComponent buildContent() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(header(), BorderLayout.NORTH);

        JPanel body = new JPanel(new GridBagLayout());
        body.setBackground(Theme.BG);
        body.setBorder(new EmptyBorder(26, 32, 18, 32));
        body.add(card());
        root.add(body, BorderLayout.CENTER);

        JLabel foot = Theme.label("Advanced Java project · prototype interface",
                Theme.plain(11.5f), Theme.INK_MUTED);
        foot.setHorizontalAlignment(SwingConstants.CENTER);
        foot.setBorder(new EmptyBorder(0, 0, 16, 0));
        root.add(foot, BorderLayout.SOUTH);
        return root;
    }

    private JComponent header() {
        JPanel h = new JPanel();
        h.setLayout(new BoxLayout(h, BoxLayout.Y_AXIS));
        h.setBackground(Theme.ACCENT);
        h.setBorder(new EmptyBorder(26, 32, 26, 32));

        JLabel title = Theme.label("Web Crawler", Theme.bold(21f), Color.WHITE);
        JLabel sub = Theme.label("Concurrent crawler & content extractor",
                Theme.plain(12.5f), Theme.ON_ACCENT_SOFT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);

        h.add(title);
        h.add(Box.createVerticalStrut(4));
        h.add(sub);
        return h;
    }

    private JComponent card() {
        JPanel c = new JPanel();
        c.setLayout(new BoxLayout(c, BoxLayout.Y_AXIS));
        c.setBackground(Theme.SURFACE);
        c.setBorder(new CompoundBorder(
                new LineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(26, 26, 26, 26)));
        c.setPreferredSize(new Dimension(336, 356));

        JLabel heading = Theme.label("Sign in", Theme.bold(17f), Theme.INK);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);

        Theme.styleField(userField);
        Theme.styleField(passField);

        JCheckBox showPass = new JCheckBox("Show password");
        showPass.setBackground(Theme.SURFACE);
        showPass.setFont(Theme.plain(12f));
        showPass.setForeground(Theme.INK_MUTED);
        showPass.setFocusPainted(false);
        showPass.setAlignmentX(Component.LEFT_ALIGNMENT);
        final char echo = passField.getEchoChar();
        showPass.addActionListener(e -> passField.setEchoChar(showPass.isSelected() ? (char) 0 : echo));

        signInButton = new Theme.FlatButton("Sign in");
        signInButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        signInButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        signInButton.addActionListener(e -> attemptLogin());

        errorLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        c.add(heading);
        c.add(Box.createVerticalStrut(18));
        c.add(fieldBlock("USERNAME", userField));
        c.add(Box.createVerticalStrut(12));
        c.add(fieldBlock("PASSWORD", passField));
        c.add(Box.createVerticalStrut(8));
        c.add(showPass);
        c.add(Box.createVerticalStrut(6));
        c.add(errorLabel);
        c.add(Box.createVerticalStrut(10));
        c.add(signInButton);
        c.add(Box.createVerticalStrut(16));
        c.add(hint());
        return c;
    }

    private JComponent fieldBlock(String labelText, JComponent field) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(Theme.SURFACE);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));

        JLabel l = Theme.label(labelText, Theme.bold(11f), Theme.INK_MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

        p.add(l);
        p.add(Box.createVerticalStrut(5));
        p.add(field);
        return p;
    }

    private JComponent hint() {
        JLabel l = Theme.label(
                "<html>Demo login &nbsp;&#183;&nbsp; <b>admin</b> / <b>crawler123</b></html>",
                Theme.plain(11.5f), Theme.INK_MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private void attemptLogin() {
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());

        if (user.isEmpty() || pass.isEmpty()) {
            errorLabel.setText("Enter both username and password.");
            return;
        }
        if (!user.equals(DEMO_USER) || !pass.equals(DEMO_PASS)) {
            errorLabel.setText("Incorrect username or password.");
            passField.setText("");
            return;
        }

        errorLabel.setText(" ");
        // Open the next window before disposing this one so a displayable window
        // always exists (otherwise the AWT event thread can shut the app down).
        new DashboardFrame(user).setVisible(true);
        dispose();
    }
}
