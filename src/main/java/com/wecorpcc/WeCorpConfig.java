package com.wecorpcc;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("wecorpcc")
public interface WeCorpConfig extends Config
{
    @ConfigItem(
            keyName = "pluginMode",
            name = "Plugin Mode",
            description = "Choose Boosting, Solo, or Mass mode",
            position = 0
    )
    default PluginMode pluginMode()
    {
        return PluginMode.BOOSTING;
    }

    @ConfigItem(
            keyName = "showPlayerList",
            name = "Show Player List",
            description = "Show the list of players currently tracked at Corp",
            position = 1
    )
    default boolean showPlayerList()
    {
        return true;
    }

    @ConfigItem(
            keyName = "showSpecs",
            name = "Show Spec Counters",
            description = "Show DWH, BGS, Elder Maul, and Voidwaker activity in Boosting mode",
            position = 2
    )
    default boolean showSpecs()
    {
        return true;
    }

    @ConfigItem(
            keyName = "showKillTimer",
            name = "Show Kill Time",
            description = "Display the current Corp kill duration",
            position = 3
    )
    default boolean showKillTimer()
    {
        return true;
    }

    @ConfigItem(
            keyName = "lowHpWarning",
            name = "Low HP Warning",
            description = "Mark watched players under 40% HP in red and send a chat warning",
            position = 4
    )
    default boolean lowHpWarning()
    {
        return true;
    }

    @ConfigItem(
            keyName = "lowHpNames",
            name = "Low HP Watch List",
            description = "Enter player names separated by commas. Leave empty to warn for everyone.",
            position = 5
    )
    default String lowHpNames()
    {
        return "";
    }

    @ConfigItem(
            keyName = "killTarget",
            name = "Kill Target",
            description = "Send a chat message when the trip reaches this number of kills. Set to 0 to disable.",
            position = 6
    )
    default int killTarget()
    {
        return 0;
    }

    @ConfigItem(
            keyName = "autoReset",
            name = "Auto Reset After 15 Min",
            description = "Automatically reset Boosting mode after 15 minutes away from Corp",
            position = 7
    )
    default boolean autoReset()
    {
        return true;
    }

    @ConfigItem(
            keyName = "gameOverlay",
            name = "Game Overlay",
            description = "Show or hide the WeCorpCC in-game overlay",
            position = 8
    )
    default boolean gameOverlay()
    {
        return true;
    }

    @ConfigItem(
            keyName = "showPanelLayout",
            name = "Show Panel Layout",
            description = "Show or hide the WeCorpCC sidebar without disabling tracking or the game overlay",
            position = 9
    )
    default boolean showPanelLayout()
    {
        return true;
    }

    @ConfigItem(keyName = "ffaBodyTier", name = "FFA maximum body tier", description = "Maximum permitted body armour tier", position = 10)
    default FfaGearTier ffaBodyTier() { return FfaGearTier.ANYTHING; }

    @ConfigItem(keyName = "ffaLegTier", name = "FFA maximum leg tier", description = "Maximum permitted leg armour tier", position = 11)
    default FfaGearTier ffaLegTier() { return FfaGearTier.ANYTHING; }

    @ConfigItem(keyName = "ffaAllowTorvaHelmet", name = "FFA allow Torva helmet", description = "Allow Torva helmets", position = 12)
    default boolean ffaAllowTorvaHelmet() { return true; }

    @ConfigItem(keyName = "ffaAllowOathplateHelmet", name = "FFA allow Oathplate helmet", description = "Allow Oathplate helmets", position = 13)
    default boolean ffaAllowOathplateHelmet() { return true; }

    @ConfigItem(keyName = "ffaAllowInfernalCape", name = "FFA allow Infernal cape", description = "Allow Infernal cape", position = 14)
    default boolean ffaAllowInfernalCape() { return true; }
    @ConfigItem(keyName = "ffaRequireDwhMaul", name = "FFA DWH / Elder Maul necessary?", description = "Require two combined special attack attempts per Corp kill", position = 15)
    default boolean ffaRequireDwhMaul() { return false; }

    @ConfigItem(keyName = "ffaAllowVoidwakerSpec", name = "FFA allow Voidwaker special attacks", description = "Applies when DWH / Elder Maul is not required", position = 16)
    default boolean ffaAllowVoidwakerSpec() { return true; }

    @ConfigItem(keyName = "ffaAllowHalberdSpec", name = "FFA allow halberd special attacks", description = "Applies when DWH / Elder Maul is not required", position = 17)
    default boolean ffaAllowHalberdSpec() { return true; }
    @ConfigItem(keyName = "ffaCompactOverlay", name = "FFA compact overlay", description = "Show only player counts and compliance totals instead of individual player rows in the FFA overlay", position = 18)
    default boolean ffaCompactOverlay() { return false; }
    @ConfigItem(keyName="ffaAnonymousCountsEnabled", name="Anonymous FFA counts (opt in)", description="Send only world and visible Corp player count once per minute; server can see connection IP", position=19)
    default boolean ffaSharedEnabled(){return false;}
    @ConfigItem(keyName="ffaServerUrl", name="FFA server URL", description="HTTPS server URL; local testing may use http://127.0.0.1:3000", position=20)
    default String ffaServerUrl(){return "https://wecorpcc-ffa.duckdns.org";}
    @ConfigItem(keyName="ffaPartyEnabled", name="Enable FFA parties (opt in)", description="Share anonymous membership tokens, world and party rules. Server can see connection IP.", position=21)
    default boolean ffaPartyEnabled(){return false;}

    @ConfigItem(keyName="ffaShareUsername", name="Share RuneScape username (opt in)", description="Send your own username to the configured FFA server. If you become General, your username is visible to party participants.", position=22)
    default boolean ffaShareUsername(){return false;}
}
