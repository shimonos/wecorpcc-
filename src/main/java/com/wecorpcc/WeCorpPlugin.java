package com.wecorpcc;

import com.google.inject.Provides;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import net.runelite.api.events.HitsplatApplied;
import java.util.List;
import java.util.Map;
import net.runelite.api.events.VarbitChanged;
import net.runelite.client.events.ConfigChanged;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.api.gameval.ItemID;

@PluginDescriptor(
        name = "WeCorpCC",
        description = "Corp Beast helper for WeCorpCC - tracks players, specs, KPH and more",
        tags = {
                "corp",
                "corporeal beast",
                "wecorpcc",
                "corp beast",
                "corp helper",
                "corp tracker",
                "boosting",
                "boost",
                "solo",
                "mass",
                "ffa",
                "team competition",
                "pvm",
                "bossing",
                "dwh",
                "dragon warhammer",
                "elder maul",
                "bgs",
                "bandos godsword",
                "arclight",
                "emberlight",
                "spec",
                "special attack",
                "damage",
                "damage tracker",
                "sigil",
                "elysian",
                "arcane",
                "spectral",
                "onyx",
                "kc",
                "kill count",
                "kph",
                "trip",
                "tracker",
                "group",
                "team",
                "discord",
                "split",
                "corp ffa",
                "boosting corp",
                "corp mass",
                "corp solo",
                "corp team",
                "corp lobby",
                "loot split",
                "corp boosting",
                "special attack tracker",
                "gear",
                "rules",
                "corporeal beast ffa"
        }
)
public class WeCorpPlugin extends Plugin {
    private static final int CORP_REGION = 11844;
    private static final int CORP_ID = 319;

    private boolean pendingSoloDwh;
    private boolean pendingSoloBgs;
    private boolean pendingSoloArclight;
    private boolean pendingSoloMaul;

    private boolean pendingOverlayDwh;
    private boolean pendingOverlayMaul;
    private int pendingOverlaySpecGameCycle = 0;

    private int overlayDwhLanded = 0;
    private int overlayMaulLanded = 0;
    private int localCorpDamage = 0;
    private int pendingSoloSpecGameCycle = 0;

    private boolean pendingMassBgs;
    private int pendingMassBgsGameCycle = 0;

    private static final int FANG_SPEC_ANIM = 11222;
    private static final int DWH_ANIM = 1378;
    private static final int BGS_ANIM = 7642;
    private static final int BGS_ANIM_2 = 7643;
    private static final int ELDER_MAUL_ANIM = 7516;
    private static final int VOIDWAKER_ANIM = 11275;
    private static final int ELDER_MAUL_SPEC_ANIM = 11124;
    private static final int ELDER_MAUL_SPEC_GRAPHIC = 2804;


    private static final int CORP_RESPAWN_SECONDS = 30;
    private long lastAtCorpTime;
    private int lastSpecialEnergy = -1;
    private long killStartTime;
    private long ffaTimingStart, ffaTimingLastTick;
    private int ffaTimingWorld = -1;
    private boolean ffaTimingPreviousAbsent;

    private void invalidateFfaTiming() {
        ffaTimingStart = 0;
        ffaTimingLastTick = 0;
        ffaTimingWorld = -1;
        ffaTimingPreviousAbsent = false;
        if (ffaPanel != null) ffaPanel.updateKillClock(-1);
    }

    private void updateFfaTiming(boolean corpFound) {
        if (config.pluginMode() != PluginMode.FFA || !atCorp || ffaPanel == null) {
            if (ffaTimingLastTick != 0) invalidateFfaTiming();
            return;
        }
        long now = System.nanoTime();
        int world = client.getWorld();
        if (ffaTimingWorld != world || ffaTimingLastTick == 0 || now - ffaTimingLastTick > 3_000_000_000L) {
            invalidateFfaTiming();
            ffaTimingWorld = world;
        }
        ffaTimingLastTick = now;
        if (!corpFound) {
            ffaTimingStart = 0;
            ffaTimingPreviousAbsent = true;
        } else if (ffaTimingPreviousAbsent) {
            ffaTimingPreviousAbsent = false;
            ffaTimingStart = now;
        }
        ffaPanel.updateKillClock(ffaTimingStart == 0 ? -1 : (now - ffaTimingStart) / 1_000_000L);
    }

    private long tripStartTime;
    private long lastDropTime;
    private long corpDeathTime;
    private static final int ARCLIGHT_ID = 19675;
    private String lastDropMessage = "";

    @Inject
    private ItemManager itemManager;
    private final Map<String, Long> massLootValues = new HashMap<>();
    private final Set<String> massLootLines = new HashSet<>();
    private static final java.util.regex.Pattern MASS_DROP = java.util.regex.Pattern.compile(
            "^(.+?) received a drop: (?:(\\d[\\d,]*) x )?(.+)$",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private boolean corpAlive;
    // Locks one KC to one real Corp spawn/death cycle.
    private boolean corpKillProcessed;
    private boolean atCorp;

    private int totalKills;
    private long firstKillTime = 0;
    private int notAtCorpTicks;
    private int lastAnnouncedTarget;
    private int tickCounter;

    private final Set<String> customers = new HashSet<>();
    private final Set<String> hiddenPlayers = new HashSet<>();
    private final Set<String> lastKillAttendees = new HashSet<>();
    private final Set<String> lowHpWarned = new HashSet<>();
    private final Set<String> lowHpPlayers = new HashSet<>();
    private final Set<String> currentKillAttendees = new HashSet<>();

    private final Map<String, Long> lastSeenAtCorp = new HashMap<>();

    private final Map<String, Integer> dwhCount = new HashMap<>();
    private final Map<String, Integer> bgsCount = new HashMap<>();
    private final Map<String, Integer> maulCount = new HashMap<>();
    private final Map<String, Integer> voidwakerCount = new HashMap<>();
    private final Map<String, Integer> fangCount =
            new HashMap<>();
    private final Map<String, Integer> killCount = new HashMap<>();
    private final Map<String, Integer> massFangCount =
            new HashMap<>();

    private final Map<String, Integer> massVoidwakerCount =
            new HashMap<>();

    private final Map<String, Integer> massDwhCount =
            new HashMap<>();

    @Inject
    private Client client;


    @Inject
    private ClientThread clientThread;

    @Inject
    private WeCorpConfig config;

    @Inject
    private ConfigManager configManager;

    @Inject
    private ClientToolbar clientToolbar;
    @Inject
    private OverlayManager overlayManager;

    @Inject
    private WeCorpOverlay weCorpOverlay;

    private WeCorpPanel panel;
    private MassPanel massPanel;
    private SoloPanel soloPanel;
    private ModePanel modePanel;
    private FfaPanel ffaPanel;
    private FfaSharedClient sharedFfa;
    private FfaPartyClient partyFfa;
    private FfaPartyManager partyManager;
    @Inject
    private okhttp3.OkHttpClient ffaHttpClient;
    @Inject
    private com.google.gson.Gson ffaGson;
    
private WeCorpConfig ffaRules() {
    if (partyManager == null
        || config.pluginMode() != PluginMode.FFA
        || !config.ffaPartyEnabled()) {
        return config;
    }

    final com.google.gson.JsonObject rules =
        partyManager.getRules();

    if (rules == null) return config;

    try {
        int bodyTier = rules.get("bodyTier").getAsInt();
        int legTier = rules.get("legTier").getAsInt();

        if (bodyTier < 1
            || bodyTier > FfaGearTier.values().length
            || legTier < 1
            || legTier > FfaGearTier.values().length) {
            return config;
        }

        String[] booleanKeys = {
            "torvaHelmet",
            "oathplateHelmet",
            "infernalCape",
            "requireSpecs",
            "allowVoidwaker",
            "allowHalberd"
        };

        for (String key : booleanKeys) {
            if (!rules.has(key)
                || !rules.get(key).isJsonPrimitive()
                || !rules.get(key).getAsJsonPrimitive().isBoolean()) {
                return config;
            }
        }

        return new WeCorpConfig() { public FfaGearTier ffaBodyTier() { return FfaGearTier.values()[bodyTier - 1]; } public FfaGearTier ffaLegTier() { return FfaGearTier.values()[legTier - 1]; } public boolean ffaAllowTorvaHelmet() { return rules.get("torvaHelmet").getAsBoolean(); } public boolean ffaAllowOathplateHelmet() { return rules.get("oathplateHelmet").getAsBoolean(); } public boolean ffaAllowInfernalCape() { return rules.get("infernalCape").getAsBoolean(); } public boolean ffaRequireDwhMaul() { return rules.get("requireSpecs").getAsBoolean(); } public boolean ffaAllowVoidwakerSpec() { return rules.get("allowVoidwaker").getAsBoolean(); } public boolean ffaAllowHalberdSpec() { return rules.get("allowHalberd").getAsBoolean(); } };

    } catch (RuntimeException e) {
        return config;
    }
}

    private boolean isPublicCorpPartyRoom(Player p) {
        return p != null && p.getWorldLocation() != null && p.getWorldLocation().getRegionID() == CORP_REGION && !client.isInInstancedRegion();
    }

    private void updateFfaParty(Player p) {
        if (partyManager == null) return;

        if (!config.ffaPartyEnabled()) {
            partyManager.disable();
            return;
        }

        boolean eligible =
            p != null
            && config.pluginMode() == PluginMode.FFA
            && config.ffaPartyEnabled()
            && isPublicCorpPartyRoom(p);

       partyManager.update(
    eligible ? config.ffaServerUrl() : "",
    eligible ? client.getWorld() : 0,
    eligible,
    eligible && config.ffaShareUsername()
        ? p.getName()
        : null
);
    }
    private void updateSharedFfa(Player p){
        updateFfaParty(p);
        if(sharedFfa==null)return;
        boolean monitoring=config.pluginMode()==PluginMode.FFA && config.ffaSharedEnabled();
        sharedFfa.directory(config.ffaServerUrl(),monitoring);
        boolean enabled=p!=null && atCorp && monitoring;
        sharedFfa.update(enabled?config.ffaServerUrl():"",enabled?client.getWorld():0,enabled?ffaRows.size():0);
    }
    private final FfaLiveTracker ffaLive = new FfaLiveTracker();
    private volatile List<FfaLiveTracker.Row> ffaRows = java.util.Collections.emptyList();
    List<FfaLiveTracker.Row> getFfaRows() { return ffaRows; }
    String getFfaGeneralName() { FfaPartyManager manager = partyManager; return manager == null ? null : manager.getGeneralName(); }
    private boolean ffaKillCounted;
    private final Set<String> ffaLootLines = new HashSet<>();

    private NavigationButton navButton;
    private boolean navigationAdded;


    @Override
    protected void startUp() {
        sharedFfa=new FfaSharedClient(ffaHttpClient, ffaGson);
        partyFfa=new FfaPartyClient(ffaHttpClient, ffaGson);
        partyManager=new FfaPartyManager(partyFfa);
        partyManager.setPartyEndedListener(() -> clientThread.invoke(() -> { if (config.pluginMode() == PluginMode.FFA) { client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "WeCorpCC FFA: The party has ended.", null); } }));
        partyManager.setGeneralTransferListener(() -> clientThread.invoke(() -> { if (config.pluginMode() == PluginMode.FFA) { client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "WeCorpCC FFA: You are now the General.", null); } }));
        partyManager.setCreationListener(() -> clientThread.invoke(() -> { if (config.pluginMode() == PluginMode.FFA) { client.addChatMessage(ChatMessageType.GAMEMESSAGE, " ".trim(), "WeCorpCC FFA: Party created.", null); } }));

        panel = new WeCorpPanel();

        massPanel = new MassPanel();
        massPanel.setResetCallback(this::resetMassMode);

        soloPanel = new SoloPanel();

        soloPanel.setReadyCallback(() ->
                clientThread.invoke(() ->
                        sendNonFfaChatMessage(
                                ChatMessageType.GAMEMESSAGE,
                                "",
                                "<col=00ff00>WeCorpCC: Corp is ready to kill!</col>",
                                null
                        )
                )
        );

        ffaPanel = new FfaPanel(() -> {
            configManager.setConfiguration("wecorpcc", "ffaBodyTier", FfaGearTier.BASIC);
            configManager.setConfiguration("wecorpcc", "ffaLegTier", FfaGearTier.BASIC);
            configManager.setConfiguration("wecorpcc", "ffaAllowTorvaHelmet", true);
            configManager.setConfiguration("wecorpcc", "ffaAllowOathplateHelmet", true);
            configManager.setConfiguration("wecorpcc", "ffaAllowInfernalCape", true);
            configManager.setConfiguration("wecorpcc", "ffaRequireDwhMaul", true);
        }, ffaLive::violationHistory, partyManager);
        sharedFfa.setDirectoryListener(ffaPanel::updateActiveWorlds);
        sharedFfa.directory(config.ffaServerUrl(),config.pluginMode()==PluginMode.FFA && config.ffaSharedEnabled());
        modePanel = new ModePanel(
                panel,
                massPanel,
                soloPanel,
                ffaPanel,
                mode ->
                {
                    configManager.setConfiguration(
                            "wecorpcc",
                            "pluginMode",
                            mode
                    );

                    applyPluginMode();
                }
        );

        panel.setPackageCompleteCallback(message ->
                clientThread.invoke(() ->
                        sendNonFfaChatMessage(
                                ChatMessageType.GAMEMESSAGE,
                                "",
                                "<col=ffff00>" + message + "</col>",
                                null
                        )
                )
        );

        panel.setResetCallback(this::fullReset);

        panel.setGiveKillCallback(name ->
        {
            String cleanName = removeYouSuffix(name);

            killCount.put(
                    cleanName,
                    killCount.getOrDefault(cleanName, 0) + 1
            );

            if (massPanel != null) {
                massPanel.setTotalKills(totalKills);
            }

            updatePlayerList();
        });

        BufferedImage icon =
                new BufferedImage(
                        16,
                        16,
                        BufferedImage.TYPE_INT_ARGB
                );

        Graphics2D graphics =
                icon.createGraphics();

        try {
            graphics.setColor(
                    new Color(30, 30, 30)
            );

            graphics.fillRect(
                    0,
                    0,
                    16,
                    16
            );

            graphics.setColor(
                    Color.WHITE
            );

            graphics.setFont(
                    new Font(
                            "Arial",
                            Font.BOLD,
                            12
                    )
            );

            graphics.drawString(
                    "W",
                    2,
                    13
            );
        } finally {
            graphics.dispose();
        }

        navButton =
                NavigationButton.builder()
                        .tooltip("WeCorpCC")
                        .icon(icon)
                        .priority(5)
                        .panel(modePanel)
                        .build();

        updatePanelVisibility();

        overlayManager.add(weCorpOverlay);

        /*
         * Always start WeCorpCC in Boosting mode when RuneLite starts.
         * This changes only the initial selected panel.
         */
        configManager.setConfiguration(
                "wecorpcc",
                "pluginMode",
                PluginMode.BOOSTING
        );
        applyPluginMode();

        updateWaitingStatus();

        lastSpecialEnergy =
                client.getVarpValue(300);
    }

    private synchronized void updatePanelVisibility() {
        if (navButton == null) {
            return;
        }
        boolean visible = config.showPanelLayout();
        if (visible && !navigationAdded) {
            clientToolbar.addNavigation(navButton);
            navigationAdded = true;
        } else if (!visible && navigationAdded) {
            clientToolbar.removeNavigation(navButton);
            navigationAdded = false;
        }
    }

    private void applyPluginMode() {
        PluginMode mode =
                config.pluginMode();

        if (mode == null) {
            mode = PluginMode.BOOSTING;
        }

        if (modePanel != null) {
            modePanel.showMode(mode);
        }
    }

    @Subscribe
    public void onConfigChanged(
            ConfigChanged event) {
        if (event == null ||
                !"wecorpcc".equals(
                        event.getGroup()
                )) {
            return;
        }

        if (partyManager != null && "ffaShareUsername".equals(event.getKey())) { partyManager.consentChanged(); }
        if (partyManager != null && ("ffaPartyEnabled".equals(event.getKey()) || "ffaServerUrl".equals(event.getKey()) || "pluginMode".equals(event.getKey()))) {
            partyManager.disable();
        }
        if (sharedFfa != null && ("pluginMode".equals(event.getKey()) || "ffaAnonymousCountsEnabled".equals(event.getKey()) || "ffaServerUrl".equals(event.getKey()))) {
            sharedFfa.update("",0,0);
            sharedFfa.directory(config.ffaServerUrl(),config.pluginMode()==PluginMode.FFA && config.ffaSharedEnabled());
        }
        if ("pluginMode".equals(
                event.getKey()
        )) {
            invalidateFfaTiming();
            applyPluginMode();
        } else if ("showPanelLayout".equals(event.getKey())) {
            updatePanelVisibility();
        }
    }

    private void resetMassMode() {
        clearPendingMassBgs();

        /*
         * Clear Mass trip spec totals.
         */
        massFangCount.clear();
        massVoidwakerCount.clear();
        massDwhCount.clear();
        massLootValues.clear();
        massLootLines.clear();

        /*
         * Clear the Mass kill totals stored in the plugin.
         *
         * Without this, updatePlayerList() sends the previous
         * trip's KC back to the Mass panel after the next refresh.
         */
        killCount.clear();
        totalKills = 0;

        /*
         * Clear attendance and previous-drop information so the
         * new Mass begins completely fresh.
         */
        currentKillAttendees.clear();
        lastKillAttendees.clear();

        lastDropMessage = "";
        lastDropTime = 0;

        /*
         * Reset trip and kill timing.
         */
        tripStartTime = 0;
        killStartTime = 0;
        corpDeathTime = 0;
        corpAlive = false;
        corpKillProcessed = false;

        if (massPanel != null) {
            massPanel.resetPanel();
            massPanel.setTotalKills(0);
        }

        updatePlayerList();
    }

    @Override
    protected void shutDown() {
        if(sharedFfa!=null){sharedFfa.close();sharedFfa=null;}
        if(partyManager!=null){partyManager.close();partyManager=null;partyFfa=null;}
        if(partyFfa!=null){partyFfa.close();partyFfa=null;}
        synchronized (this) {
            if (navButton != null && navigationAdded) {
                clientToolbar.removeNavigation(navButton);
            }
            navigationAdded = false;
            navButton = null;
        }

        massLootValues.clear();
        massLootLines.clear();
        overlayManager.remove(weCorpOverlay);
        clearData();
        lastSpecialEnergy = -1;
        customers.clear();
        hiddenPlayers.clear();
        lastSeenAtCorp.clear();
        killCount.clear();
        lowHpPlayers.clear();
        lowHpWarned.clear();

    }

    private String normalizeName(String name) {
        if (name == null) {
            return "";
        }

        return removeYouSuffix(name)
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase();
    }

    private String removeYouSuffix(String name) {
        if (name == null) {
            return "";
        }

        return name.replace(" (You)", "").trim();
    }

    @Subscribe
    public void onGameTick(GameTick tick) {
        Player localPlayer = client.getLocalPlayer();

        if (localPlayer == null) {
            updateSharedFfa(null);
            if (ffaTimingLastTick != 0) invalidateFfaTiming();
            return;
        }
        if (pendingSoloDwh ||
                pendingSoloBgs ||
                pendingSoloArclight ||
                pendingSoloMaul) {
            int elapsedCycles =
                    client.getGameCycle() -
                            pendingSoloSpecGameCycle;

            if (elapsedCycles < 0 ||
                    elapsedCycles > 120) {
                clearPendingSoloSpec();
            }
        }

        if (pendingMassBgs) {
            int elapsedCycles =
                    client.getGameCycle() -
                            pendingMassBgsGameCycle;

            if (elapsedCycles < 0 ||
                    elapsedCycles > 120) {
                clearPendingMassBgs();
            }
        }

        WorldPoint location = localPlayer.getWorldLocation();

        boolean inCorpRegion =
                location != null && location.getRegionID() == CORP_REGION;

        boolean corpFound = false;

        for (NPC npc : client.getNpcs()) {
            if (npc != null && npc.getId() == CORP_ID) {
                corpFound = true;
                break;
            }
        }
        if (inCorpRegion) {
            atCorp = true;
            notAtCorpTicks = 0;
        } else {
            /*
             * The local player has left the Corp region.
             * Reset specs immediately instead of waiting several ticks.
             */
            if (atCorp) {
                atCorp = false;

                clearData();
                updatePlayerList();
            }
            notAtCorpTicks = 0;
        }


        updateFfaTiming(corpFound);
        if (!atCorp) {
            updateSharedFfa(null);
            ffaLive.leave();
            ffaRows = java.util.Collections.emptyList();
            if (ffaPanel != null) { ffaPanel.live(ffaRows); ffaPanel.endHistoryKill(); }
            handleOutsideCorp();
            return;
        }

        if (config.pluginMode() == PluginMode.FFA && ffaPanel != null) {
            ffaPanel.tick();
        }
        lastAtCorpTime = System.currentTimeMillis();

        if (tripStartTime == 0) {
            tripStartTime = System.currentTimeMillis();
        }

        if (!corpAlive &&
                corpFound &&
                (corpDeathTime == 0 ||
                        getRespawnSecondsRemaining() == 0)) {
            massLootLines.clear();
            ffaLootLines.clear();
            if (ffaPanel != null) ffaPanel.endHistoryKill();
            ffaKillCounted = false;
            if (config.pluginMode() == PluginMode.FFA) { ffaLive.scan(client, ffaRules(), itemManager); ffaLive.begin(); }
            corpAlive = true;
            corpKillProcessed = false;
            killStartTime = System.currentTimeMillis();
            corpDeathTime = 0;
            localCorpDamage = 0;
        }

        if (config.pluginMode() == PluginMode.FFA && ffaPanel != null) {
            ffaLive.scan(client, ffaRules(), itemManager);
            ffaRows = ffaLive.rows(ffaRules());
            ffaPanel.live(ffaRows);
        } else { ffaLive.leave(); ffaRows = java.util.Collections.emptyList(); }
        updateSharedFfa(localPlayer);
        String kphValue = calculateKph();

        long tripSeconds =
                (System.currentTimeMillis() - tripStartTime) / 1000;

        long minutes = tripSeconds / 60;
        long seconds = tripSeconds % 60;

        int playerCount = countVisiblePlayers();

        if (config.showKillTimer() && corpAlive && killStartTime > 0) {
            long killSeconds =
                    (System.currentTimeMillis() - killStartTime) / 1000;

            updateStatusPanel(playerCount, kphValue, killSeconds);
        } else if (!corpAlive && corpDeathTime > 0) {
            long remaining = getRespawnSecondsRemaining();

            panel.setStatus(
                    "<html><center>" +
                            "<b>At Corp</b><br>" +
                            "Respawn: " + remaining + "s<br>" +
                            "<font color='#0066CC'><b>Kills: " +
                            totalKills +
                            "</b></font><br>" +
                            "KPH: " + kphValue + "<br>" +
                            "Players: " + playerCount + "<br>" +
                            "Trip: " + minutes + "m " + seconds + "s" +
                            "</center></html>"
            );
        } else {
            panel.setStatus(
                    "<html><center>" +
                            "<b>At Corp</b><br>" +
                            "<font color='#0066CC'><b>Kills: " +
                            totalKills +
                            "</b></font><br>" +
                            "KPH: " + kphValue + "<br>" +
                            "Players: " + playerCount + "<br>" +
                            "Trip: " + minutes + "m " + seconds + "s" +
                            "</center></html>"
            );
        }

        int target = config.killTarget();

        if (target > 0 &&
                totalKills >= target &&
                lastAnnouncedTarget < target) {
            sendNonFfaChatMessage(
                    ChatMessageType.GAMEMESSAGE,
                    "",
                    "<col=0066CC>WeCorpCC: Target reached! " +
                            totalKills +
                            " kills.</col>",
                    null
            );

            lastAnnouncedTarget = target;
        }

        tickCounter++;

        if (tickCounter >= 10) {
            tickCounter = 0;
            updatePlayerList();
        }
    }

    private void handleOutsideCorp() {
        String kphValue = calculateKph();

        long tripSeconds =
                tripStartTime > 0
                        ? (System.currentTimeMillis() - tripStartTime) / 1000
                        : 0;

        long minutes = tripSeconds / 60;
        long seconds = tripSeconds % 60;

        if (!corpAlive && corpDeathTime > 0) {
            long remaining = getRespawnSecondsRemaining();

            panel.setStatus(
                    "<html><center>" +
                            "<b>Waiting for Corp...</b><br>" +
                            "Respawn: " + remaining + "s<br>" +
                            "<font color='#0066CC'><b>Kills: " +
                            totalKills +
                            "</b></font><br>" +
                            "KPH: " + kphValue + "<br>" +
                            "Players: 0<br>" +
                            "Trip: " + minutes + "m " + seconds + "s" +
                            "</center></html>"
            );
        } else {
            panel.setStatus(
                    "<html><center>" +
                            "<b>Waiting for Corp...</b><br>" +
                            "<font color='#0066CC'><b>Kills: " +
                            totalKills +
                            "</b></font><br>" +
                            "KPH: " + kphValue + "<br>" +
                            "Players: 0<br>" +
                            "Trip: " + minutes + "m " + seconds + "s" +
                            "</center></html>"
            );
        }

        if (config.autoReset() &&
                lastAtCorpTime > 0 &&
                System.currentTimeMillis() - lastAtCorpTime >
                        15 * 60 * 1000L) {
            fullReset();
            lastAtCorpTime = 0;
        }
    }

    private int countVisiblePlayers() {
        int playerCount = 0;
        Player localPlayer = client.getLocalPlayer();

        if (localPlayer != null) {
            playerCount++;
        }

        for (Player player : client.getPlayers()) {
            if (player != null &&
                    player.getName() != null &&
                    player != localPlayer) {
                playerCount++;
            }
        }

        return playerCount;
    }

    private long getRespawnSecondsRemaining() {
        long elapsed =
                (System.currentTimeMillis() - corpDeathTime) / 1000;

        return Math.max(0, CORP_RESPAWN_SECONDS - elapsed);
    }

    private String calculateKph() {
        if (tripStartTime <= 0 || totalKills <= 0) {
            return "0";
        }

        double hours =
                (System.currentTimeMillis() - tripStartTime) / 3_600_000.0;

        if (hours <= 0) {
            return "0";
        }

        return String.valueOf((int) (totalKills / hours));
    }

    @Subscribe
    public void onAnimationChanged(AnimationChanged event) {
        if (!atCorp ||
                !(event.getActor() instanceof Player)) {
            return;
        }

        Player player =
                (Player) event.getActor();

        String name =
                player.getName();

        if (name == null) {
            return;
        }

        int animation =
                player.getAnimation();
        if (config.pluginMode() == PluginMode.FFA) ffaLive.attack(player, animation, client.getGameCycle(), ffaRules(), itemManager);
        if (animation == FANG_SPEC_ANIM) {
            /*
             * Fang special: only count it for Corp when the visible player
             * is actually interacting with Corp. AnimationChanged is fired
             * for both the local player and visible remote players.
             */
            if (!(player.getInteracting() instanceof NPC) ||
                    ((NPC) player.getInteracting()).getId() != CORP_ID) {
                return;
            }

            fangCount.put(
                    name,
                    fangCount.getOrDefault(name, 0) + 1
            );

            massFangCount.put(
                    name,
                    massFangCount.getOrDefault(name, 0) + 1
            );

            if (config.pluginMode() == PluginMode.MASS &&
                    massPanel != null) {
                massPanel.addFangSpec();
            }
        } else if (animation == DWH_ANIM) {
            /*
             * Existing Boosting tracking.
             */
            massDwhCount.put(
                    name,
                    massDwhCount.getOrDefault(name, 0) + 1
            );
            dwhCount.put(
                    name,
                    dwhCount.getOrDefault(name, 0) + 1
            );

            /*
             * Optional Mass DWH counter.
             */
            if (config.pluginMode() == PluginMode.MASS &&
                    massPanel != null) {
                massPanel.addDwhSpec();
            }


            /*
             * Solo waits for a successful hitsplat.
             */
            if (config.pluginMode() == PluginMode.SOLO &&
                    soloPanel != null &&
                    player == client.getLocalPlayer()) {
                pendingSoloDwh = true;
                pendingSoloBgs = false;
                pendingSoloArclight = false;

                pendingSoloSpecGameCycle =
                        client.getGameCycle();
            }
            /*
             * Overlay:
             * Wait for the local player's real Corp hitsplat.
             * A 0 does NOT count as landed.
             */
            if (config.pluginMode() == PluginMode.BOOSTING &&
                    player == client.getLocalPlayer()) {
                pendingOverlayDwh = true;
                pendingOverlayMaul = false;

                pendingOverlaySpecGameCycle =
                        client.getGameCycle();
            }
        } else if (animation == ELDER_MAUL_SPEC_ANIM &&
                player.getInteracting() instanceof NPC &&
                ((NPC) player.getInteracting()).getId() == CORP_ID) {
            /*
             * Elder Maul special.
             *
             * Unlike the local special-energy varp, the animation is visible
             * for both the local player and remote players.
             */

            if (config.pluginMode() == PluginMode.BOOSTING) {
                maulCount.put(
                        name,
                        maulCount.getOrDefault(name, 0) + 1
                );
            }

            /*
             * Solo only counts the Maul after the local player's real
             * Corp hitsplat confirms that it successfully landed.
             */
            if (config.pluginMode() == PluginMode.SOLO &&
                    soloPanel != null &&
                    player == client.getLocalPlayer()) {
                pendingSoloMaul = true;
                pendingSoloDwh = false;
                pendingSoloBgs = false;
                pendingSoloArclight = false;

                pendingSoloSpecGameCycle =
                        client.getGameCycle();
            }
            /*
             * Overlay:
             * Wait for the local player's real Corp hitsplat.
             */
            if (config.pluginMode() == PluginMode.BOOSTING &&
                    player == client.getLocalPlayer()) {
                pendingOverlayMaul = true;
                pendingOverlayDwh = false;

                pendingOverlaySpecGameCycle =
                        client.getGameCycle();
            }
        } else if (animation == BGS_ANIM ||
                animation == BGS_ANIM_2) {
            /*
             * Existing Boosting tracking.
             */
            bgsCount.put(
                    name,
                    bgsCount.getOrDefault(name, 0) + 1
            );

            /*
             * Mass Mode tracks the local player's actual BGS damage.
             * Remote-player hitsplats cannot be safely assigned here.
             */
            if (config.pluginMode() == PluginMode.MASS &&
                    massPanel != null &&
                    player == client.getLocalPlayer()) {
                pendingMassBgs = true;
                pendingMassBgsGameCycle =
                        client.getGameCycle();
            }

            /*
             * Solo waits for the actual BGS damage hitsplat.
             */
            if (config.pluginMode() == PluginMode.SOLO &&
                    soloPanel != null &&
                    player == client.getLocalPlayer()) {
                pendingSoloBgs = true;
                pendingSoloDwh = false;
                pendingSoloArclight = false;

                pendingSoloSpecGameCycle =
                        client.getGameCycle();
            }
        } else if (animation == VOIDWAKER_ANIM) {
            /*
             * Voidwaker special: only count it for Corp when the visible
             * player is actually interacting with Corp. This includes the
             * local player and visible remote players.
             */
            if (!(player.getInteracting() instanceof NPC) ||
                    ((NPC) player.getInteracting()).getId() != CORP_ID) {
                return;
            }

            /*
             * Existing Boosting tracking.
             */
            voidwakerCount.put(
                    name,
                    voidwakerCount.getOrDefault(name, 0) + 1
            );

            massVoidwakerCount.put(
                    name,
                    massVoidwakerCount.getOrDefault(name, 0) + 1
            );

            /*
             * Mass current-kill and trip Voidwaker counter.
             */
            if (config.pluginMode() == PluginMode.MASS &&
                    massPanel != null) {
                massPanel.addVoidwakerSpec();
            }
        }

        updatePlayerList();
    }

    private boolean isElderMaulEquipped() {
        net.runelite.api.ItemContainer equipment =
                client.getItemContainer(
                        net.runelite.api.InventoryID.EQUIPMENT
                );

        if (equipment == null) {
            return false;
        }

        net.runelite.api.Item weapon =
                equipment.getItem(
                        net.runelite.api.EquipmentInventorySlot.WEAPON
                                .getSlotIdx()
                );

        if (weapon == null) {
            return false;
        }

        /*
         * RuneLite's Special Attack Counter identifies Elder Maul from
         * the equipped weapon when special-attack energy decreases.
         * 21003 = Elder maul, 27100 = Elder maul (ornament).
         */
        int weaponId = weapon.getId();

        return weaponId == 21003 ||
                weaponId == 27100;
    }

    private boolean isArclightEquipped() {
        net.runelite.api.ItemContainer equipment =
                client.getItemContainer(
                        net.runelite.api.InventoryID.EQUIPMENT
                );

        if (equipment == null) {
            return false;
        }

        net.runelite.api.Item weapon =
                equipment.getItem(
                        net.runelite.api.EquipmentInventorySlot.WEAPON
                                .getSlotIdx()
                );

        if (weapon == null) {
            return false;
        }

        int weaponId = weapon.getId();

        return weaponId == ARCLIGHT_ID ||
                weaponId == net.runelite.api.gameval.ItemID.EMBERLIGHT;
    }
    public boolean isCustomer(String playerName)
    {
        return customers.contains(
                normalizeName(playerName)
        );
    }
    @Subscribe
    public void onHitsplatApplied(HitsplatApplied event) {
        if (!(event.getActor() instanceof NPC) ||
                event.getHitsplat() == null) {
            return;
        }

        NPC npc = (NPC) event.getActor();

        if (npc.getId() != CORP_ID ||
                !event.getHitsplat().isMine()) {
            return;
        }

        int damage =
                event.getHitsplat().getAmount();

        /*
         * Current-kill damage dealt by this RuneLite client only.
         * This event is already restricted above to Corp hitsplats
         * marked as the local player's own hit.
         */
        if (damage > 0) {
            localCorpDamage += damage;
        }

        /*
         * Boosting overlay confirmed DWH / Elder Maul.
         *
         * HitsplatApplied is already restricted above to:
         * - Corp
         * - local player's hit
         *
         * A zero does NOT count.
         */
        if (config.pluginMode() == PluginMode.BOOSTING &&
                (pendingOverlayDwh || pendingOverlayMaul)) {
            int elapsedCycles =
                    client.getGameCycle() -
                            pendingOverlaySpecGameCycle;

            if (elapsedCycles >= 0 &&
                    elapsedCycles <= 120) {
                if (pendingOverlayDwh) {
                    if (damage > 0) {
                        overlayDwhLanded++;
                    }
                } else if (pendingOverlayMaul) {
                    if (damage > 0) {
                        overlayMaulLanded++;
                    }
                }
            }

            pendingOverlayDwh = false;
            pendingOverlayMaul = false;
            pendingOverlaySpecGameCycle = 0;
        }
        /*
         * Mass Mode: count the local player's real BGS damage only.
         */
        if (config.pluginMode() == PluginMode.MASS &&
                massPanel != null &&
                pendingMassBgs) {
            int elapsedCycles =
                    client.getGameCycle() -
                            pendingMassBgsGameCycle;

            clearPendingMassBgs();

            if (elapsedCycles >= 0 &&
                    elapsedCycles <= 120 &&
                    damage > 0) {
                massPanel.addBgsDamage(damage);
            }

            return;
        }

        /*
         * Solo Mode logic remains unchanged.
         */
        if (config.pluginMode() != PluginMode.SOLO ||
                soloPanel == null) {
            return;
        }

        int elapsedCycles =
                client.getGameCycle() -
                        pendingSoloSpecGameCycle;

        if (elapsedCycles < 0 ||
                elapsedCycles > 120) {
            clearPendingSoloSpec();
            return;
        }

        if (pendingSoloDwh) {
            clearPendingSoloSpec();

            if (damage > 0) {
                soloPanel.addDwhSpec();
            }

            return;
        }
        if (pendingSoloMaul) {
            clearPendingSoloSpec();

            if (damage > 0) {
                soloPanel.addDwhSpec();
            }

            return;
        }
        if (pendingSoloBgs) {
            clearPendingSoloSpec();

            if (damage > 0) {
                soloPanel.addBgsDamage(damage);
            }

            return;
        }

        if (pendingSoloArclight) {
            clearPendingSoloSpec();

            if (damage > 0) {
                soloPanel.addArclightHit();
            }
        }
    }

    private void clearPendingSoloSpec() {
        pendingSoloDwh = false;
        pendingSoloBgs = false;
        pendingSoloArclight = false;
        pendingSoloMaul = false;
        pendingSoloSpecGameCycle = 0;
    }

    private void clearPendingMassBgs() {
        pendingMassBgs = false;
        pendingMassBgsGameCycle = 0;
    }

    // Only known Corp loot, announced by the game, from a nearby player
    // during the current Corp encounter or its immediate death window.
    private boolean recordMassLoot(String message) {
        java.util.regex.Matcher match = MASS_DROP.matcher(message);
        if (!match.matches() || (!corpAlive && (corpDeathTime == 0 ||
                System.currentTimeMillis() - corpDeathTime > 6000))) {
            return false;
        }
        Player local = client.getLocalPlayer();
        if (local == null || local.getWorldLocation() == null ||
                local.getWorldLocation().getRegionID() != CORP_REGION) {
            return false;
        }
        String receiver = normalizeName(match.group(1));
        boolean nearby = receiver.equals(normalizeName(local.getName()));
        for (Player player : client.getPlayers()) {
            if (player != null && receiver.equals(normalizeName(player.getName()))) {
                nearby = true;
                break;
            }
        }
        if (!nearby) {
            return false;
        }
        String item = match.group(3).trim().replaceFirst("(?i)\\s*\\(Corporeal Beast\\)$", "");
        String key = item.toLowerCase(java.util.Locale.ROOT);
        boolean pet = key.equals("pet dark core");
        // Explicit allowlist avoids treating unrelated game announcements as Corp loot.
        if (!pet && !java.util.Arrays.asList(
                "elysian sigil", "arcane sigil", "spectral sigil", "spirit shield",
                "holy elixir", "jar of spirits", "zamorakian spear", "mystic fire staff",
                "mystic air staff", "mystic water staff", "mystic earth staff",
                "pure essence", "cannonball", "cannonballs", "runite ore", "adamantite bar",
                "runite bar", "onyx bolts (e)", "uncut onyx", "uncut sapphire", "uncut emerald",
                "uncut ruby", "uncut diamond", "uncut dragonstone", "coins", "soul rune",
                "death rune", "law rune", "cosmic rune", "nature rune", "blood rune",
                "raw shark", "raw summer pie", "tuna potato", "white berries", "magic logs",
                "teak plank", "mahogany logs", "green dragonhide", "blue dragonhide",
                "adamant arrow", "runite bolts", "dragon bones", "antidote++(4)"
        ).contains(key)) {
            return false;
        }
        long quantity;
        try {
            quantity = match.group(2) == null ? 1L : Long.parseLong(match.group(2).replace(",", ""));
        } catch (NumberFormatException ex) {
            return false;
        }
        if (quantity <= 0 || quantity > Integer.MAX_VALUE) {
            return false;
        }
        String signature = receiver + "|" + key + "|" + quantity;
        if (!massLootLines.add(signature)) {
            return false;
        }
        if (!pet) {
            long price = key.equals("coins") ? 1L : 0L;
            if (price == 0) {
                String lookup = key.equals("cannonballs") ? "cannonball" : item;
                for (var result : itemManager.search(lookup)) {
                    if (result.getName().equalsIgnoreCase(lookup)) {
                        price = itemManager.getItemPrice(itemManager.canonicalize(result.getId()));
                        if (price > 0) break;
                    }
                }
            }
            if (price > 0) {
                massLootValues.merge(receiver, quantity * price, Long::sum);
            }
        }
        return true;
    }

    private boolean recordFfaLoot(String message) {
        java.util.regex.Matcher match = MASS_DROP.matcher(message);
        if (!match.matches() || (!corpAlive && (corpDeathTime == 0 ||
                System.currentTimeMillis() - corpDeathTime > 6000))) {
            return false;
        }
        Player local = client.getLocalPlayer();
        if (local == null || local.getWorldLocation() == null ||
                local.getWorldLocation().getRegionID() != CORP_REGION) {
            return false;
        }
        String receiver = normalizeName(match.group(1));
        boolean nearby = receiver.equals(normalizeName(local.getName()));
        for (Player player : client.getPlayers()) {
            if (player != null && receiver.equals(normalizeName(player.getName()))) {
                nearby = true;
                break;
            }
        }
        if (!nearby) {
            return false;
        }
        String item = match.group(3).trim().replaceFirst("(?i)\\s*\\(Corporeal Beast\\)$", "");
        String key = item.toLowerCase(java.util.Locale.ROOT);
        boolean pet = key.equals("pet dark core");
        // Explicit allowlist avoids treating unrelated game announcements as Corp loot.
        if (!pet && !java.util.Arrays.asList(
                "elysian sigil", "arcane sigil", "spectral sigil", "spirit shield",
                "holy elixir", "jar of spirits", "zamorakian spear", "mystic fire staff",
                "mystic air staff", "mystic water staff", "mystic earth staff",
                "pure essence", "cannonball", "cannonballs", "runite ore", "adamantite bar",
                "runite bar", "onyx bolts (e)", "uncut onyx", "uncut sapphire", "uncut emerald",
                "uncut ruby", "uncut diamond", "uncut dragonstone", "coins", "soul rune",
                "death rune", "law rune", "cosmic rune", "nature rune", "blood rune",
                "raw shark", "raw summer pie", "tuna potato", "white berries", "magic logs",
                "teak plank", "mahogany logs", "green dragonhide", "blue dragonhide",
                "adamant arrow", "runite bolts", "dragon bones", "antidote++(4)"
        ).contains(key)) {
            return false;
        }
        long quantity;
        try {
            quantity = match.group(2) == null ? 1L : Long.parseLong(match.group(2).replace(",", ""));
        } catch (NumberFormatException ex) {
            return false;
        }
        if (quantity <= 0 || quantity > Integer.MAX_VALUE) {
            return false;
        }
        String signature = receiver + "|" + key + "|" + quantity;
        if (!ffaLootLines.add(signature)) {
            return false;
        }
        long value = 0L;
        if (!pet) {
            long price = key.equals("coins") ? 1L : 0L;
            if (price == 0) {
                String lookup = key.equals("cannonballs") ? "cannonball" : item;
                for (var result : itemManager.search(lookup)) {
                    if (result.getName().equalsIgnoreCase(lookup)) {
                        price = itemManager.getItemPrice(itemManager.canonicalize(result.getId()));
                        if (price > 0) break;
                    }
                }
            }
            if (price > 0) {
                value = quantity * price;
            }
        }
        boolean won = !pet && !ffaKillCounted;
        if (won) ffaKillCounted = true;
        ffaPanel.record(receiver, normalizeName(local.getName()), won, value, item, quantity, client.getWorld(), ffaKillCounted);
        return true;
    }

    @Subscribe
    public void onChatMessage(ChatMessage event) {
        if (event.getType() != ChatMessageType.GAMEMESSAGE &&
                event.getType() != ChatMessageType.SPAM) {
            return;
        }

        String message = event.getMessage();

        if (message == null) {
            return;
        }

        String cleanMessage = message
                .replaceAll("<[^>]*>", "")
                .trim();

        String lowerMessage =
                cleanMessage.toLowerCase();

        /*
         * Only process Corporeal Beast drop messages.
         */
        // Mass accepts the ordinary Corp loot announcements as well as the
        // existing explicitly labelled messages. Other modes keep their filter.
        if (config.pluginMode() == PluginMode.FFA && atCorp && ffaPanel != null) {
            boolean accepted = recordFfaLoot(cleanMessage);
            if (accepted && ffaKillCounted && corpAlive) {
                long now = System.nanoTime();
                if (ffaTimingStart != 0 && ffaTimingWorld == client.getWorld()
                        && now - ffaTimingLastTick <= 3_000_000_000L) {
                    ffaPanel.recordKillDuration((now - ffaTimingStart) / 1_000_000L);
                }
                ffaTimingStart = 0;
                ffaTimingPreviousAbsent = false;
                ffaPanel.updateKillClock(-1);
                if (ffaLive.finish(ffaRules())) {
                    clientThread.invoke(() -> {
                        if (config.pluginMode() == PluginMode.FFA) {
                            client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "WeCorpCC FFA: Rule violation detected. Check the FFA panel for details.", null);
                        }
                    });
                }
                corpAlive = false;
                corpDeathTime = System.currentTimeMillis();
                killStartTime = 0;
            }
            return;
        }
        boolean massDrop = config.pluginMode() == PluginMode.MASS && atCorp
                && recordMassLoot(cleanMessage);
        if (!lowerMessage.contains("received a drop") ||
                (!lowerMessage.contains("corporeal beast") && !massDrop)) {
            return;
        }

        /*
         * Prevent processing the same Corp drop message twice.
         */
        if (cleanMessage.equals(lastDropMessage) &&
                System.currentTimeMillis() - lastDropTime < 3000) {
            return;
        }

        lastDropMessage = cleanMessage;
        lastDropTime = System.currentTimeMillis();

        int index =
                lowerMessage.indexOf(" received a drop");

        if (index <= 0) {
            return;
        }

        String receiverName =
                cleanMessage
                        .substring(0, index)
                        .trim();

        String normalizedReceiverName =
                normalizeName(receiverName);

        /*
         * Corp can print several different loot lines for one death.
         * Award KC/package KC/total kills only once for this Corp spawn.
         */
        if (!corpKillProcessed) {
            corpKillProcessed = true;

            lastKillAttendees.clear();
            lastKillAttendees.addAll(
                    currentKillAttendees
            );

            currentKillAttendees.clear();

            boolean found = false;

            for (String existingName :
                    new HashSet<>(killCount.keySet())) {
                if (normalizeName(existingName)
                        .equals(normalizedReceiverName)) {
                    killCount.put(
                            existingName,
                            killCount.getOrDefault(
                                    existingName,
                                    0
                            ) + 1
                    );

                    found = true;
                    break;
                }
            }

            if (!found) {
                String cleanReceiverName =
                        removeYouSuffix(receiverName);

                killCount.put(
                        cleanReceiverName,
                        1
                );
            }

            panel.recordCustomerKill(
                    receiverName
            );

            totalKills++;
        }

        /*
         * Mass Mode total KC and valuable-drop tracking.
         */
        if (massPanel != null) {
            if (corpKillProcessed) {
                massPanel.setTotalKills(
                        totalKills
                );
            }

            if (lowerMessage.contains("elysian sigil")) {
                massPanel.addElysianSigil(
                        receiverName,
                        new HashSet<>(
                                lastKillAttendees
                        )
                );
            } else if (lowerMessage.contains("spectral sigil")) {
                massPanel.addSpectralSigil(
                        receiverName,
                        new HashSet<>(
                                lastKillAttendees
                        )
                );
            } else if (lowerMessage.contains("arcane sigil")) {
                massPanel.addArcaneSigil(
                        receiverName,
                        new HashSet<>(
                                lastKillAttendees
                        )
                );
            } else if (lowerMessage.contains("onyx")) {
                massPanel.addOnyx();
            }

            /*
             * Prepare the top counters for the next Corp kill.
             * Player trip totals remain saved.
             */
            massPanel.resetCurrentKillSpecs();
        }

        if (corpAlive) {
            /*
             * Corp has died.
             *
             * Start the respawn countdown and reset the current kill timer.
             */
            corpAlive = false;
            corpDeathTime =
                    System.currentTimeMillis();

            killStartTime = 0;

            clearPendingSoloSpec();
            clearPendingMassBgs();
            pendingOverlayDwh = false;
            pendingOverlayMaul = false;
            pendingOverlaySpecGameCycle = 0;

            overlayDwhLanded = 0;
            overlayMaulLanded = 0;
            localCorpDamage = 0;
            if (soloPanel != null) {
                soloPanel.resetProgress();
            }

            /*
             * Reset Boosting DWH, BGS, Elder Maul and Voidwaker
             * information for the next Corp kill.
             */
            clearData();

        }

        updatePlayerList();
    }

    private void updatePlayerList() {
        Map<String, String> playerInfo =
                new LinkedHashMap<>();

        Map<String, MassPanel.PlayerMassData> massPlayerInfo =
                new LinkedHashMap<>();

        lowHpPlayers.clear();

        if (atCorp) {
            long now =
                    System.currentTimeMillis();

            Player localPlayer =
                    client.getLocalPlayer();

            if (localPlayer != null &&
                    localPlayer.getName() != null) {
                String name =
                        localPlayer.getName();

                String normalizedName =
                        normalizeName(name);

                lastSeenAtCorp.put(
                        normalizedName,
                        now
                );

                /*
                 * Boosting panel:
                 * Keep the existing hidden-player behavior.
                 */
                if (!hiddenPlayers.contains(normalizedName)) {
                    playerInfo.put(
                            name + " (You)",
                            getSpecText(name)
                    );
                }

                /*
                 * Mass panel:
                 * MassPanel manages its own removed-player list.
                 */
                massPlayerInfo.put(
                        name + " (You)",
                        new MassPanel.PlayerMassData(
                                name + " (You)",
                                getKillCountForName(name),
                                massFangCount.getOrDefault(name, 0),
                                massVoidwakerCount.getOrDefault(name, 0),
                                massDwhCount.getOrDefault(name, 0),
                                massLootValues.getOrDefault(normalizedName, 0L)
                        )
                );

                checkLowHp(
                        localPlayer,
                        name
                );
            }

            for (Player player :
                    client.getPlayers()) {
                if (player == null ||
                        player.getName() == null ||
                        player == localPlayer) {
                    continue;
                }

                String name =
                        player.getName();

                String normalizedName =
                        normalizeName(name);

                lastSeenAtCorp.put(
                        normalizedName,
                        now
                );

                if (!hiddenPlayers.contains(normalizedName)) {
                    playerInfo.put(
                            name,
                            getSpecText(name)
                    );
                }

                massPlayerInfo.put(
                        name,
                        new MassPanel.PlayerMassData(
                                name,
                                getKillCountForName(name),
                                massFangCount.getOrDefault(name, 0),
                                massVoidwakerCount.getOrDefault(name, 0),
                                massDwhCount.getOrDefault(name, 0),
                                massLootValues.getOrDefault(normalizedName, 0L)
                        )
                );

                checkLowHp(
                        player,
                        name
                );
            }
        }

        /*
         * Update Boosting Mode exactly as before.
         */
        panel.updatePlayers(
                playerInfo,
                lowHpPlayers,
                lastKillAttendees,
                killCount,
                hiddenPlayers
        );

        /*
         * Update Mass Mode separately.
         */
        if (massPanel != null) {
            massPanel.setMassActive(atCorp);
            massPanel.updatePlayers(
                    massPlayerInfo
            );
        }
    }

    private int getKillCountForName(String name) {
        String normalizedName = normalizeName(name);

        for (Map.Entry<String, Integer> entry : killCount.entrySet()) {
            if (normalizeName(entry.getKey()).equals(normalizedName)) {
                return entry.getValue();
            }
        }

        return 0;
    }

    private String getSpecText(String name) {
        List<String> parts = new ArrayList<>();

        if (config.showSpecs()) {
            int dwh = dwhCount.getOrDefault(name, 0);
            int bgs = bgsCount.getOrDefault(name, 0);
            int maul = maulCount.getOrDefault(name, 0);
            int voidwaker =
                    voidwakerCount.getOrDefault(name, 0);

            if (dwh > 0) {
                parts.add("DWH:" + dwh);
            }

            if (bgs > 0) {
                parts.add("BGS:" + bgs);
            }

            if (maul > 0) {
                parts.add("Maul:" + maul);
            }

            if (voidwaker > 0) {
                parts.add("VW:" + voidwaker);
            }
        }

        return parts.isEmpty()
                ? ""
                : String.join(" ", parts);
    }

    private void updateStatusPanel(
            int playerCount,
            String kphValue,
            long killSeconds) {
        long tripSeconds = tripStartTime > 0
                ? (System.currentTimeMillis() - tripStartTime) / 1000
                : 0;

        long minutes = tripSeconds / 60;
        long seconds = tripSeconds % 60;

        panel.setStatus(
                "<html><center>" +
                        "<b>At Corp</b><br>" +
                        "<font color='#0066CC'><b>Kills: " +
                        totalKills +
                        "</b></font><br>" +
                        "KPH: " + kphValue + "<br>" +
                        "Trip: " + minutes + "m " + seconds + "s<br>" +
                        "Kill: " + killSeconds + "s<br>" +
                        "Players: " + playerCount +
                        "</center></html>"
        );
    }

    private void clearData() {
        dwhCount.clear();
        bgsCount.clear();
        maulCount.clear();
        voidwakerCount.clear();
        localCorpDamage = 0;

        if (panel != null) {
            panel.clearDisplayedSpecs();
        }
    }

    private void fullReset() {
        massLootValues.clear();
        massLootLines.clear();
        clearPendingSoloSpec();
        clearPendingMassBgs();
        firstKillTime = 0;
        if (totalKills > 0 || tripStartTime > 0) {
            long tripSeconds = tripStartTime > 0
                    ? (System.currentTimeMillis() - tripStartTime) / 1000
                    : 0;

            long minutes = tripSeconds / 60;
            long seconds = tripSeconds % 60;

            String kphValue = calculateKph();

            final String summaryTitle =
                    "<col=0066CC>WeCorpCC Session Summary</col>";

            final String summaryDetails =
                    "Kills: " + totalKills +
                            " | KPH: " + kphValue +
                            " | Time: " +
                            minutes + "m " + seconds + "s";

            clientThread.invoke(() ->
            {
                sendNonFfaChatMessage(
                        ChatMessageType.GAMEMESSAGE,
                        "",
                        summaryTitle,
                        null
                );

                sendNonFfaChatMessage(
                        ChatMessageType.GAMEMESSAGE,
                        "",
                        summaryDetails,
                        null
                );
            });
        }

        clearData();

        killCount.clear();
        lastKillAttendees.clear();
        lowHpWarned.clear();
        lowHpPlayers.clear();
        currentKillAttendees.clear();
        customers.clear();
        hiddenPlayers.clear();
        lastSeenAtCorp.clear();

        totalKills = 0;
        tripStartTime = 0;
        killStartTime = 0;
        corpDeathTime = 0;
        corpAlive = false;
        corpKillProcessed = false;
        atCorp = false;
        lastAnnouncedTarget = 0;
        lastAtCorpTime = 0;
        notAtCorpTicks = 0;
        tickCounter = 0;
        lastDropMessage = "";
        lastDropTime = 0;

        panel.resetPanel();
        updateWaitingStatus();
        updatePlayerList();

    }

    private void updateWaitingStatus() {
        panel.setStatus(
                "<html><center>" +
                        "<b>Waiting for Corp...</b><br>" +
                        "<font color='#0066CC'><b>Kills: 0</b></font><br>" +
                        "KPH: 0<br>" +
                        "Trip: 0m 0s<br>" +
                        "Kill: 0s<br>" +
                        "Players: 0" +
                        "</center></html>"
        );
    }

    private void checkLowHp(Player player, String name) {
        String normalizedName = normalizeName(name);

        if (!config.lowHpWarning()) {
            lowHpPlayers.remove(normalizedName);
            lowHpWarned.remove(normalizedName);
            return;
        }

        String configuredNames = config.lowHpNames();

        String watchList =
                configuredNames == null
                        ? ""
                        : configuredNames.trim();

        if (!watchList.isEmpty()) {
            boolean inList = false;

            for (String watchedName : watchList.split(",")) {
                if (watchedName.trim().equalsIgnoreCase(name)) {
                    inList = true;
                    break;
                }
            }

            if (!inList) {
                lowHpPlayers.remove(normalizedName);
                lowHpWarned.remove(normalizedName);
                return;
            }
        }

        int healthRatio = player.getHealthRatio();
        int healthScale = player.getHealthScale();

        if (healthScale <= 0 || healthRatio < 0) {
            return;
        }

        double percentage =
                (double) healthRatio / healthScale * 100.0;

        if (percentage <= 40.0) {
            lowHpPlayers.add(normalizedName);

            if (!lowHpWarned.contains(normalizedName)) {
                sendNonFfaChatMessage(
                        ChatMessageType.GAMEMESSAGE,
                        "",
                        name + " is low HP!",
                        null
                );

                lowHpWarned.add(normalizedName);
            }
        } else {
            lowHpPlayers.remove(normalizedName);
            lowHpWarned.remove(normalizedName);
        }
    }

    @Subscribe
    public void onVarbitChanged(VarbitChanged event) {
        if (event.getVarpId() != 300) {
            return;
        }

        int currentSpecialEnergy =
                client.getVarpValue(300);

        if (lastSpecialEnergy < 0) {
            lastSpecialEnergy = currentSpecialEnergy;
            return;
        }

        boolean specialEnergyDropped =
                currentSpecialEnergy < lastSpecialEnergy;

        lastSpecialEnergy = currentSpecialEnergy;

        if (!specialEnergyDropped) {
            return;
        }

        if (!atCorp) {
            return;
        }

        /*
         * Existing Solo Arclight handling.
         *
         * Elder Maul is no longer handled here.
         * Elder Maul is detected in onAnimationChanged()
         * so remote players can also be tracked.
         */
        if (config.pluginMode() != PluginMode.SOLO ||
                soloPanel == null ||
                !isArclightEquipped()) {
            return;
        }

        pendingSoloArclight = true;
        pendingSoloDwh = false;
        pendingSoloBgs = false;
        pendingSoloMaul = false;

        pendingSoloSpecGameCycle =
                client.getGameCycle();
    }

    int getOverlayDwhCount()
    {
        int total = 0;

        for (int count : dwhCount.values())
        {
            total += count;
        }

        return total;
    }
    boolean isOverlayCustomer(String playerName)
    {
        return panel != null &&
                panel.isCustomer(playerName);
    }

    int getOverlayMaulCount()
    {
        int total = 0;

        for (int count : maulCount.values())
        {
            total += count;
        }

        return total;
    }

    int getLocalCorpDamage()
    {
        return localCorpDamage;
    }

    @Provides
    WeCorpConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(WeCorpConfig.class);
    }

    private void sendNonFfaChatMessage(ChatMessageType type, String name, String message, String sender) {
        if (config.pluginMode() != PluginMode.FFA) {
            client.addChatMessage(type, name, message, sender);
        }
    }
}