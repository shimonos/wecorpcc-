package com.wecorpcc;

import java.awt.*;
import java.util.*;
import javax.swing.*;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.LinkBrowser;

/** Independent, session-only FFA statistics. All UI state is owned by the EDT. */
public final class FfaPanel extends PluginPanel {
    private static final String FFA_GUIDE = String.join("\n",
        "GETTING STARTED",
        "Select FFA mode and enter Corp. World 310 is our official home world. Other worlds are supported; change worlds manually.",
        "",
        "RULES AND EQUIPMENT",
        "Agree on rules with your group. Configure body and leg tiers independently: Karil/Masori/D'hide, then Bandos/Blood Moon, Oathplate, Torva, or Anything. Helmet and Infernal cape permissions are separate. Default Settings applies recommended local rules without resetting statistics.",
        "",
        "SPECIAL ATTACKS",
        "If DWH / Elder Maul is required, aim for two combined special attempts per kill. Otherwise configure Voidwaker and halberd permissions. Detection is based on observable game events and may be incomplete.",
        "",
        "PLAYER INDICATORS",
        "Green: observed rules satisfied. Red: observed violation or missing required specs. Gray: insufficient evidence. Gear violations can remain flagged until the next kill. Indicators are informational, not proof of misconduct.",
        "",
        "ATTENDANCE AND STATISTICS",
        "Attendance KC counts observed kills attended, not loot wins. A 15-minute absence resets temporary attendance. Use Kill History, Inspect Player, Personal Records, Session Summary and Rare Drop History for more detail. Reset FFA Trip clears trip statistics.",
        "",
        "ACTIVE WORLDS AND PRIVACY",
        "World monitoring is optional and off by default. When enabled and configured, reports contain world and visible player count only; the server can see your connection IP. Counts are estimates and expire after five minutes without updates. No automatic world hopping. Party membership is separately optional and shares anonymous tokens, world and rules. Shared rule enforcement is not yet enabled.");
    private static final Color GOLD = new Color(198,160,71);
    private final JTextArea activeWorlds = new JTextArea("FFA world monitoring disabled or not configured", 3, 18);
    void updateActiveWorlds(String value) { SwingUtilities.invokeLater(() -> setFfaTextIfChanged(activeWorlds, value)); }
    private final JLabel[] metrics = new JLabel[6];
    private static final Color CARD = ColorScheme.DARKER_GRAY_COLOR;
    private static final Color VALUE = new Color(235,235,235);
    private final JButton defaults = new JButton("Default Settings");
    private final JLabel timing = new JLabel();
    private long lastDuration, fastestDuration, durationSum, currentDuration = -1;
    private int timedKills;
    private final JPanel livePlayers = new JPanel();
    private final Map<JLabel, Integer> liveColors = new HashMap<>();
    private final javax.swing.Timer flashTimer = new javax.swing.Timer(500, e -> refreshLiveColors());
    private final JTextArea leaderboard = new JTextArea();
    private final Map<String,Integer> wins = new HashMap<>();
    private final Map<String,Long> loot = new HashMap<>();
    private final Map<String,Integer> currentWin = new HashMap<>(), bestWin = new HashMap<>();
    private final Map<String,Integer> lastWin = new HashMap<>(), longestDry = new HashMap<>();
    private final JComboBox<String> sort = new JComboBox<>(new String[]{"Wins", "Win rate", "Loot", "Best win streak", "Longest dry streak"});
    private final FfaHistory history = new FfaHistory();
    private final FfaRareHistory rareHistory = new FfaRareHistory();
    private java.util.List<FfaLiveTracker.Row> latestRows = Collections.emptyList();
    private long start;
    private int total;
    private String local = "";

    private final FfaPartyManager partyManager;

    public FfaPanel(Runnable applyDefaultRules, java.util.function.Supplier<String> violationHistory, FfaPartyManager partyManager) {
        this.partyManager = partyManager;
        setLayout(new BorderLayout());
        JPanel page = new JPanel();
        page.setLayout(new BoxLayout(page, BoxLayout.Y_AXIS));
        page.setBackground(ColorScheme.DARK_GRAY_COLOR);
        page.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
        JLabel title = heading("CORP FFA");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 19f));
        page.add(title);
        JLabel brand = heading("WeCorpCC");
        brand.setForeground(new Color(180,180,180));
        page.add(brand);
        JPanel home = section("OFFICIAL HOME WORLD");
        JLabel world = heading("310");
        world.setFont(world.getFont().deriveFont(Font.BOLD, 25f));
        home.add(world);
        home.setToolTipText("Join manually; other worlds are supported.");
        append(page, home);
        JPanel party = section("FFA PARTY");
        JLabel partyStatus = heading("No active FFA party");
        party.add(partyStatus);
        JTextArea partyMessage = new JTextArea("Enable FFA parties and enter the public Corp room.", 2, 18);
        partyMessage.setEditable(false);
        if (partyMessage.getCaret() instanceof javax.swing.text.DefaultCaret) {
            ((javax.swing.text.DefaultCaret) partyMessage.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        partyMessage.setLineWrap(true);
        partyMessage.setWrapStyleWord(true);
        partyMessage.setBackground(CARD);
        party.add(partyMessage);
        JButton createParty = new JButton("Create FFA Party");
        createParty.setForeground(GOLD);
        createParty.setAlignmentX(Component.CENTER_ALIGNMENT);
        createParty.setToolTipText("Requires an eligible public Corp room and configured server");
        createParty.addActionListener(e -> createPartySetup());
        party.add(createParty);
        JButton partyRules = new JButton("Party Rules");
        partyRules.setForeground(GOLD);
        partyRules.setAlignmentX(Component.CENTER_ALIGNMENT);
        partyRules.addActionListener(e -> showPartyRules());
        party.add(partyRules);
        partyRules.setEnabled(false);
        partyManager.setListener(value -> setFfaTextIfChanged(partyMessage, value));
        Runnable refreshParty = () -> {
            boolean active = partyManager.hasParty();
            boolean general = active && partyManager.isGeneral();
            partyStatus.setText(active
                ? (partyManager.getGeneralName() != null ? "\u265B General: " + partyManager.getGeneralName() : (general ? "\u265B General" : "Member")) + " | Members: " + partyManager.memberCount()
                : "No active FFA party");
            partyStatus.setForeground(active ? ((general || partyManager.getGeneralName() != null) ? GOLD : Color.GREEN) : Color.GRAY);
            createParty.setEnabled(!active && !partyManager.isCreatingParty());
            partyRules.setEnabled(active);
            if (!partyManager.isEligible()) {
                setFfaTextIfChanged(partyMessage, "Enable FFA parties and enter the public Corp room with a configured server.");
            }
        };
        javax.swing.Timer partyTimer = new javax.swing.Timer(1000, e -> refreshParty.run());
        party.addHierarchyListener(e -> {
            if (party.isShowing()) {
                refreshParty.run();
                partyTimer.start();
            } else {
                partyTimer.stop();
            }
        });
        append(page, party);
        JPanel worlds = section("ACTIVE FFA WORLDS");
        activeWorlds.setEditable(false);
        if (activeWorlds.getCaret() instanceof javax.swing.text.DefaultCaret) {
            ((javax.swing.text.DefaultCaret) activeWorlds.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        activeWorlds.setLineWrap(true);
        activeWorlds.setWrapStyleWord(true);
        activeWorlds.setBackground(CARD);
        activeWorlds.setRows(2);
        activeWorlds.setFont(new JLabel().getFont().deriveFont(Font.PLAIN, 12f));
        worlds.add(activeWorlds);
        append(page, worlds);
        JPanel session = section("SESSION STATISTICS");
        JPanel cards = new JPanel(new GridLayout(0, 2, 4, 4));
        cards.setOpaque(false);
        String[] labels = {"Total KC", "Your wins", "Win rate", "Kills / hour", "Trip duration", "Your loot"};
        for (int i = 0; i < labels.length; i++) {
            JPanel card = section(labels[i]);
            card.setBackground(ColorScheme.DARK_GRAY_COLOR);
            ((JLabel) card.getComponent(0)).setForeground(new Color(185,185,185));
            metrics[i] = heading("0");
            metrics[i].setFont(metrics[i].getFont().deriveFont(Font.BOLD, 16f));
            metrics[i].setForeground(VALUE);
            card.add(metrics[i]);
            cards.add(card);
        }
        session.add(cards);
        append(page, session);
        JPanel performance = section("KILL PERFORMANCE");
        timing.setAlignmentX(Component.CENTER_ALIGNMENT);
        performance.add(timing);
        append(page, performance);
        JPanel players = section("LIVE PLAYERS");
        livePlayers.setOpaque(false);
        livePlayers.setLayout(new BoxLayout(livePlayers, BoxLayout.Y_AXIS));
        players.add(livePlayers);
        append(page, players);
        JPanel rankings = section("FFA LEADERBOARD");
        rankings.add(sort);
        sort.addActionListener(e -> refresh());
        leaderboard.setEditable(false);
        if (leaderboard.getCaret() instanceof javax.swing.text.DefaultCaret) {
            ((javax.swing.text.DefaultCaret) leaderboard.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        leaderboard.setLineWrap(true);
        leaderboard.setWrapStyleWord(true);
        leaderboard.setBackground(CARD);
        leaderboard.setForeground(new Color(220,220,220));
        rankings.add(leaderboard);
        append(page, rankings);
        JButton reset = new JButton("Reset FFA Trip");
        reset.addActionListener(e -> {
            history.endKill(); wins.clear(); loot.clear(); currentWin.clear(); bestWin.clear(); lastWin.clear(); longestDry.clear(); total = 0; start = 0; timedKills = 0; lastDuration = fastestDuration = durationSum = 0; currentDuration = -1; refresh();
        });
        JPanel actions = new JPanel(new GridLayout(0, 2, 4, 4));
        JButton historyButton = new JButton("Kill History");
        historyButton.addActionListener(e -> showDetails("FFA Kill History", history.describe()));
        JButton inspect = new JButton("Inspect Player");
        inspect.addActionListener(e -> inspectPlayer());

        defaults.setToolTipText("Apply recommended FFA rules without resetting statistics");
        defaults.addActionListener(e -> {
            applyDefaultRules.run();
            JOptionPane.showMessageDialog(this, "Recommended FFA rules applied. Statistics are unchanged.");
        });
        JButton records = new JButton("Personal Records");
        records.addActionListener(e -> showPersonalRecords());
        JButton discord = new JButton("Join WeCorpCC Discord");
        discord.addActionListener(e -> LinkBrowser.browse("https://discord.gg/54NnsDFRdE"));
        actions.add(historyButton); actions.add(inspect); actions.add(defaults);
        JButton guide = new JButton("FFA Guide");
        guide.setForeground(GOLD);
        guide.addActionListener(e -> showDetails("WeCorpCC FFA Guide", FFA_GUIDE));
        actions.add(guide);
        JButton summary = new JButton("Session Summary");
        summary.addActionListener(e -> showSessionSummary());
        JButton violations = new JButton("Violation History");
        violations.addActionListener(e -> showDetails("FFA Violation History", violationHistory.get()));
        actions.add(violations);
        JButton rares = new JButton("Rare Drop History");
        rares.addActionListener(e -> showDetails("FFA Rare Drop History", rareHistory.describe()));
        actions.add(rares);
        actions.add(records); actions.add(summary);
        for (Component component : actions.getComponents()) {
            JButton button = (JButton) component;
            String label = button.getText();
            button.setToolTipText(label);
            button.setFont(button.getFont().deriveFont(11f));
            button.setMargin(new Insets(5, 2, 5, 2));
            if (label.equals("Default Settings")) button.setText("Defaults");
            if (label.equals("Violation History")) button.setText("Violations");
            if (label.equals("Rare Drop History")) button.setText("Rare Drops");
            if (label.equals("Personal Records")) button.setText("Records");
            if (label.equals("Session Summary")) button.setText("Summary");
        }
        JPanel tools = section("TOOLS & HISTORY");
        tools.add(actions);
        append(page, tools);
        discord.setForeground(GOLD);
        reset.setForeground(new Color(230,130,130));
        JPanel footer = new JPanel(new GridLayout(0, 1, 0, 5));
        footer.add(discord); footer.add(reset);
        append(page, footer);
        add(page, BorderLayout.CENTER);
        installWheel(this);
        refresh();
    }
    private void createPartySetup() {
        JComboBox<FfaGearTier> body = new JComboBox<>(FfaGearTier.values());
        JComboBox<FfaGearTier> legs = new JComboBox<>(FfaGearTier.values());
        body.setSelectedItem(FfaGearTier.ANYTHING);
        legs.setSelectedItem(FfaGearTier.ANYTHING);
        JCheckBox torva = new JCheckBox("Allow Torva helmet", true);
        JCheckBox oathplate = new JCheckBox("Allow Oathplate helmet", true);
        JCheckBox infernal = new JCheckBox("Allow Infernal cape", true);
        JCheckBox required = new JCheckBox("Require 2 DWH / Elder Maul specs");
        JCheckBox voidwaker = new JCheckBox("Allow Voidwaker specs", true);
        JCheckBox halberd = new JCheckBox("Allow halberd specs", true);
        Runnable update = () -> {
            if (required.isSelected()) {
                voidwaker.setSelected(false);
                halberd.setSelected(false);
            }
            voidwaker.setEnabled(!required.isSelected());
            halberd.setEnabled(!required.isSelected());
        };
        required.addActionListener(e -> update.run());
        JButton preset = new JButton("Default Rules");
        preset.addActionListener(e -> {
            body.setSelectedItem(FfaGearTier.BASIC);
            legs.setSelectedItem(FfaGearTier.BASIC);
            torva.setSelected(true); oathplate.setSelected(true); infernal.setSelected(true);
            required.setSelected(true); update.run();
        });
        JPanel form = new JPanel(new GridLayout(0, 1, 3, 3));
        form.add(new JLabel("Choose the rules for this world."));
        form.add(new JLabel("Maximum body tier")); form.add(body);
        form.add(new JLabel("Maximum leg tier")); form.add(legs);
        form.add(torva); form.add(oathplate); form.add(infernal);
        form.add(required); form.add(voidwaker); form.add(halberd); form.add(preset);
        int choice = JOptionPane.showOptionDialog(this, form, "Create FFA Party",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null,
            new Object[]{"Review Rules", "Cancel"}, "Review Rules");
        if (choice != 0) return;
        com.google.gson.JsonObject partyConfig =
            new com.google.gson.JsonObject();

        partyConfig.addProperty("bodyTier",
            ((FfaGearTier) body.getSelectedItem()).ordinal() + 1);

        partyConfig.addProperty("legTier",
            ((FfaGearTier) legs.getSelectedItem()).ordinal() + 1);

        partyConfig.addProperty("torvaHelmet", torva.isSelected());
        partyConfig.addProperty("oathplateHelmet", oathplate.isSelected());
        partyConfig.addProperty("infernalCape", infernal.isSelected());
        partyConfig.addProperty("requireSpecs", required.isSelected());

        partyConfig.addProperty("allowVoidwaker",
            !required.isSelected() && voidwaker.isSelected());

        partyConfig.addProperty("allowHalberd",
            !required.isSelected() && halberd.isSelected());

        String rules = "Body: " + tierDescription((FfaGearTier) body.getSelectedItem())
            + "\nLegs: " + tierDescription((FfaGearTier) legs.getSelectedItem())
            + "\nTorva helmet: " + allowed(torva.isSelected())
            + "\nOathplate helmet: " + allowed(oathplate.isSelected())
            + "\nInfernal cape: " + allowed(infernal.isSelected())
            + "\nDWH / Elder Maul: " + (required.isSelected() ? "2 combined attempts required" : "Not required")
            + "\nVoidwaker specs: " + (required.isSelected() ? "Not allowed" : allowed(voidwaker.isSelected()))
            + "\nHalberd specs: " + (required.isSelected() ? "Not allowed" : allowed(halberd.isSelected()));
        JTextArea review = new JTextArea(rules + "\n\nRules are locked at creation, including for the General.\nAnonymous membership and rules are sent to the configured server.", 14, 32);
        review.setEditable(false);
        review.setLineWrap(true);
        review.setWrapStyleWord(true);
        if (JOptionPane.showConfirmDialog(this, new JScrollPane(review), "Confirm FFA Party",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            partyManager.createParty(partyConfig);
        }
    }
    private void showPartyRules() {
        com.google.gson.JsonObject rules =
            partyManager.getRules();

        if (rules == null) {
            showDetails("Party Rules",
                "No active FFA party connected.");
            return;
        }

        try {
            FfaGearTier[] tiers = FfaGearTier.values();

            String details =
                "Body: " + tierDescription(
                    tiers[rules.get("bodyTier").getAsInt() - 1])
                + "\nLegs: " + tierDescription(
                    tiers[rules.get("legTier").getAsInt() - 1])
                + "\nTorva helmet: " +
                    allowed(rules.get("torvaHelmet").getAsBoolean())
                + "\nOathplate helmet: " +
                    allowed(rules.get("oathplateHelmet").getAsBoolean())
                + "\nInfernal cape: " +
                    allowed(rules.get("infernalCape").getAsBoolean())
                + "\nDWH / Elder Maul: " +
                    (rules.get("requireSpecs").getAsBoolean()
                        ? "2 combined attempts required"
                        : "Not required")
                + "\nVoidwaker specs: " +
                    allowed(rules.get("allowVoidwaker").getAsBoolean())
                + "\nHalberd specs: " +
                    allowed(rules.get("allowHalberd").getAsBoolean())
                + "\n\nParty rules are locked at creation.";

            showDetails("Party Rules", details);

        } catch (RuntimeException e) {
            showDetails("Party Rules",
                "Unable to read active party rules.");
        }
    }
    private static String allowed(boolean value) { return value ? "Allowed" : "Not allowed"; }
    private static String tierDescription(FfaGearTier tier) {
        if (tier == FfaGearTier.ANYTHING) return "Anything";
        StringBuilder result = new StringBuilder();
        for (FfaGearTier item : FfaGearTier.values()) {
            if (result.length() > 0) result.append(" ");
            result.append(item);
            if (item == tier) break;
        }
        return result.toString();
    }
    private static JLabel heading(String text) {
        JLabel label = new JLabel(text, SwingConstants.CENTER);
        label.setForeground(GOLD);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 11f));
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        return label;
    }
    private static JPanel section(String title) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(CARD);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ColorScheme.MEDIUM_GRAY_COLOR),
                BorderFactory.createEmptyBorder(6, 5, 6, 5)));
        panel.add(heading(title));
        panel.add(Box.createVerticalStrut(5));
        return panel;
    }
    private static void append(JPanel page, JPanel section) {
        section.setAlignmentX(Component.CENTER_ALIGNMENT);
        page.add(Box.createVerticalStrut(5));
        page.add(section);
    }
    private void installWheel(Component component) {
        if (component instanceof JComponent) {
            JComponent c = (JComponent) component;
            if (Boolean.TRUE.equals(c.getClientProperty("wecorp.ffa.wheel"))) return;
            c.putClientProperty("wecorp.ffa.wheel", Boolean.TRUE);
        }
        component.addMouseWheelListener(event -> {
            if (event.isConsumed()) return;
            int rotation = event.getWheelRotation();
            if (rotation == 0) return;
            JScrollBar bar = null;
            // Prefer RuneLite's outer scrollbar, as in MassPanel.
            Container parent = getParent();
            while (parent != null) {
                if (parent instanceof JScrollPane) {
                    JScrollBar outer = ((JScrollPane) parent).getVerticalScrollBar();
                    if (outer.getMaximum() - outer.getVisibleAmount() > outer.getMinimum()) {
                        bar = outer;
                        break;
                    }
                }
                parent = parent.getParent();
            }
            if (bar == null) return;
            int max = Math.max(bar.getMinimum(), bar.getMaximum() - bar.getVisibleAmount());
            int next = Math.max(bar.getMinimum(), Math.min(max, bar.getValue() + rotation * 48));
            bar.setValue(next);
            event.consume();
        });
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) installWheel(child);
        }
    }
    @Override public void addNotify() { super.addNotify(); flashTimer.start(); }
    @Override public void removeNotify() { flashTimer.stop(); super.removeNotify(); }
    private void refreshLiveColors() {
        for (Map.Entry<JLabel, Integer> entry : liveColors.entrySet())
            entry.getKey().setForeground(FfaLiveTracker.displayColor(entry.getValue()));
    }
    void live(java.util.List<FfaLiveTracker.Row> rows) {
        SwingUtilities.invokeLater(() -> renderLiveRows(rows));
    }
    private java.util.List<Object> lastLiveRenderKey;
    private void renderLiveRows(java.util.List<FfaLiveTracker.Row> rows) {
            latestRows = rows;
            java.util.List<Object> renderKey = new java.util.ArrayList<>();
        for (FfaLiveTracker.Row row : rows) {
            renderKey.add(row.name);
            renderKey.add(row.kc);
            renderKey.add(row.status);
            renderKey.add(row.reason);
        }
        if (renderKey.equals(lastLiveRenderKey)) return;
        lastLiveRenderKey = renderKey;
        livePlayers.removeAll();
            liveColors.clear();
            livePlayers.add(new JLabel("Players at Corp: " + rows.size()));
        long green = rows.stream().filter(r -> r.status > 0).count();
        long red = rows.stream().filter(r -> r.status < 0).count();
        JLabel counts = new JLabel("<html><font color='#73C987'>OK: " + green + "</font> &nbsp; <font color='#E77C7C'>Red: " + red + "</font> &nbsp; Unknown: " + (rows.size()-green-red) + "</html>");
        livePlayers.add(counts);
            for (FfaLiveTracker.Row r : rows) {
                JLabel label = new JLabel(r.name + " | " + r.kc + " KC");
                liveColors.put(label, r.status);
                label.setForeground(FfaLiveTracker.displayColor(r.status));
                JPanel nameRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
                nameRow.setOpaque(false); nameRow.add(label); livePlayers.add(nameRow); livePlayers.add(new JLabel(r.reason));
            }
            for (Component child : livePlayers.getComponents()) installWheel(child);
            livePlayers.revalidate(); livePlayers.repaint();
    }
    void updateKillClock(long elapsed) {
        SwingUtilities.invokeLater(() -> { currentDuration = elapsed; refreshTiming(); });
    }
    void recordKillDuration(long elapsed) {
        if (elapsed <= 0) return;
        SwingUtilities.invokeLater(() -> {
            lastDuration = elapsed;
            fastestDuration = timedKills == 0 ? elapsed : Math.min(fastestDuration, elapsed);
            durationSum += elapsed;
            timedKills++;
            currentDuration = -1;
            refreshTiming();
        });
    }
    private static String formatDuration(long millis) {
        if (millis < 0) return "--:--";
        long seconds = millis / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
    private void refreshTiming() {
        timing.setText("<html>Current kill: " + formatDuration(currentDuration)
                + "<br>Last kill: " + formatDuration(timedKills == 0 ? -1 : lastDuration)
                + "<br>Average kill: " + formatDuration(timedKills == 0 ? -1 : durationSum / timedKills)
                + "<br>Fastest kill: " + formatDuration(timedKills == 0 ? -1 : fastestDuration)
                + "<br>Timed kills: " + timedKills + "</html>");
    }
    void tick() {
        SwingUtilities.invokeLater(() -> {
            if (start == 0) start = System.currentTimeMillis();
            refresh();
        });
    }
    void record(String player, String me, boolean won, long value, String item, long quantity, int world, boolean killCounted) {
        SwingUtilities.invokeLater(() -> {
            if (start == 0) start = System.currentTimeMillis();
            local = me;
            history.record(player, won, value, item, quantity);
            if (won) {
                total++;
                int previous = lastWin.getOrDefault(player, 0);
                int streak = previous == total - 1 ? currentWin.getOrDefault(player, 0) + 1 : 1;
                currentWin.put(player, streak);
                bestWin.merge(player, streak, Math::max);
                longestDry.merge(player, total - previous - 1, Math::max);
                lastWin.put(player, total);
                wins.merge(player, 1, Integer::sum);
            }
            rareHistory.record(player, item, quantity, value, world, killCounted && total > 0 ? total : -1);
            if (value > 0) loot.merge(player,value,Long::sum);
            refresh();
        });
    }
    void endHistoryKill() { SwingUtilities.invokeLater(history::endKill); }
    private void showDetails(String title, String content) {
        JTextArea area = new JTextArea(content, 22, 40);
        area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true);
        area.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new JScrollPane(area), title, JOptionPane.PLAIN_MESSAGE);
    }
    private void inspectPlayer() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(wins.keySet()); names.addAll(loot.keySet()); names.addAll(history.names());
        for (FfaLiveTracker.Row row : latestRows) names.add(row.name);
        if (names.isEmpty()) { showDetails("Inspect Player", "No observed players yet."); return; }
        String name = (String) JOptionPane.showInputDialog(this, "Select player", "Inspect Player",
                JOptionPane.PLAIN_MESSAGE, null, names.toArray(new String[0]), names.iterator().next());
        if (name == null) return;
        String key = wins.keySet().stream().filter(n -> n.equalsIgnoreCase(name)).findFirst().orElse(name);
        int count = wins.getOrDefault(key, 0), dry = total - lastWin.getOrDefault(key, 0);
        String status = "Not currently observed";
        for (FfaLiveTracker.Row row : latestRows) if (row.name.equalsIgnoreCase(name)) {
            status = (row.status < 0 ? "Noncompliant" : row.status > 0 ? "Compliant" : "Unverified") + ": " + row.reason + " | Attendance: " + row.kc;
        }
        showDetails(name, String.format(Locale.ROOT,
                "Current session%nWins: %d%nWin rate: %.1f%%%nLoot: %,d GP%nWin streak: %d / Best: %d%nDry streak: %d / Longest: %d%nCompliance: %s%n%n%s",
                count, total == 0 ? 0 : 100.0 * count / total, loot.getOrDefault(key, 0L),
                dry == 0 ? currentWin.getOrDefault(key, 0) : 0, bestWin.getOrDefault(key, 0), dry,
                longestDryFor(key), status, history.describePlayer(name)));
    }
    private void showSessionSummary() {
        long seconds = start == 0 ? 0 : Math.max(0, (System.currentTimeMillis() - start) / 1000);
        int mine = wins.getOrDefault(local, 0);
        long myLoot = loot.getOrDefault(local, 0L);
        long groupLoot = loot.values().stream().mapToLong(Long::longValue).sum();
        String summary = String.format(Locale.ROOT,
                "Current FFA trip (observed statistics)%nDuration: %dh %02dm %02ds%nTotal Corp KC: %d%nKPH: %.1f%nYour wins: %d%nWin rate: %.1f%%%nYour detected loot: %,d GP%nYour GP/hour: %,.0f%nGroup detected loot: %,d GP%nAverage kill: %s%nFastest kill: %s%nTimed kills: %d%nBest win streak: %d%nLongest dry streak: %d%n",
                seconds / 3600, (seconds / 60) % 60, seconds % 60, total,
                seconds == 0 ? 0.0 : 3600.0 * total / seconds, mine,
                total == 0 ? 0.0 : 100.0 * mine / total, myLoot,
                seconds == 0 ? 0.0 : 3600.0 * myLoot / seconds, groupLoot,
                formatDuration(timedKills == 0 ? -1 : durationSum / timedKills),
                formatDuration(timedKills == 0 ? -1 : fastestDuration), timedKills,
                bestWin.getOrDefault(local, 0), local.isEmpty() ? 0 : longestDryFor(local));
        showDetails("FFA Session Summary", summary + "\nDuration is elapsed trip time, including breaks. Loot and KC reflect detected announcements only.");
    }
    private void showPersonalRecords() {
        if (local.isEmpty()) {
            showDetails("Personal Records", "Your character will be identified after the first observed loot announcement.");
            return;
        }
        int count = wins.getOrDefault(local, 0);
        int dry = total - lastWin.getOrDefault(local, 0);
        showDetails("Personal Records", String.format(Locale.ROOT,
                "%s%nCurrent FFA trip (observed kills)%nWins: %d%nWin rate: %.1f%%%nLoot: %,d GP%nBest win streak: %d%nLongest dry streak: %d%nCurrent dry streak: %d%n%n%s",
                local, count, total == 0 ? 0 : 100.0 * count / total,
                loot.getOrDefault(local, 0L), bestWin.getOrDefault(local, 0),
                longestDryFor(local), dry, history.describePlayer(local)));
    }
    private int longestDryFor(String name) {
        return Math.max(longestDry.getOrDefault(name, 0), total - lastWin.getOrDefault(name, 0));
    }
    private void refresh() {
        refreshTiming();
        long seconds = start == 0 ? 0 : Math.max(0,(System.currentTimeMillis()-start)/1000);
        int mine = wins.getOrDefault(local,0);
        metrics[0].setText(Integer.toString(total));
        metrics[1].setText(Integer.toString(mine));
        metrics[2].setText(String.format(Locale.ROOT, "%.1f%%", total == 0 ? 0 : 100.0 * mine / total));
        metrics[3].setText(String.format(Locale.ROOT, "%.1f", seconds == 0 ? 0 : 3600.0 * total / seconds));
        metrics[4].setText(String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60));
        long gp = loot.getOrDefault(local, 0L);
        metrics[5].setText(gp >= 1000000 ? String.format(Locale.ROOT, "%.2fM", gp / 1000000.0) : gp >= 1000 ? String.format(Locale.ROOT, "%.1fK", gp / 1000.0) : gp + " GP");
        metrics[5].setToolTipText(String.format(Locale.ROOT, "%,d GP", gp));
        Set<String> names = new HashSet<>(wins.keySet()); names.addAll(loot.keySet());
        java.util.List<String> sorted = new ArrayList<>(names);
        Comparator<String> order;
        switch (sort.getSelectedIndex()) {
            case 2: order = Comparator.comparingLong(n -> loot.getOrDefault(n, 0L)); break;
            case 3: order = Comparator.comparingInt(n -> bestWin.getOrDefault(n, 0)); break;
            case 4: order = Comparator.comparingInt(this::longestDryFor); break;
            default: order = Comparator.comparingInt(n -> wins.getOrDefault(n, 0));
        }
        sorted.sort(order.reversed().thenComparing(Comparator.naturalOrder()));
        StringBuilder text = new StringBuilder("Observed session kills only\nStreaks include all observed kills\n\n");
        int rank = 0;
        for (String name : sorted) {
            int count = wins.getOrDefault(name, 0);
            int dry = total - lastWin.getOrDefault(name, 0);
            int streak = dry == 0 ? currentWin.getOrDefault(name, 0) : 0;
            text.append(++rank).append(". ").append(name).append(" | Wins ").append(count).append('\n');
            text.append(String.format(Locale.ROOT, "Win rate: %.1f%% | %,d GP%n", total == 0 ? 0 : 100.0 * count / total, loot.getOrDefault(name, 0L)));
            text.append("Win streak: ").append(streak).append(" / Best: ").append(bestWin.getOrDefault(name, 0)).append('\n');
            text.append("Dry: ").append(dry).append(" / Longest: ").append(longestDryFor(name)).append("\n\n");
        }
        String leaderboardText = text.toString();
        if (!leaderboardText.equals(leaderboard.getText())) {
            leaderboard.setText(leaderboardText);
        }
    }
    private static void setFfaTextIfChanged(JTextArea area, String value) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setFfaTextIfChanged(area, value));
            return;
        }
        String next = value == null ? String.valueOf((char)0).substring(0,0) : value;
        if (!next.equals(area.getText())) area.setText(next);
    }
}
