package com.wecorpcc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure equipment classification; null denotes unavailable observation. */
final class FfaEquipmentRules {
    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT).replace('’', '\'');
    }
    static boolean allowed(String name, FfaGearTier maximum) {
        if (maximum == FfaGearTier.ANYTHING || name == null || name.isEmpty()) return true;
        String n = normalize(name);
        int tier = n.startsWith("karil") || n.startsWith("masori") || n.contains("d'hide") ? 0
            : n.startsWith("bandos") || n.startsWith("blood moon") ? 1
            : n.startsWith("oathplate") ? 2 : n.startsWith("torva") ? 3 : 4;
        return tier <= maximum.ordinal();
    }
    static List<String> violations(WeCorpConfig config, String body, String legs, String head, String cape) {
        List<String> result = new ArrayList<>();
        if (!allowed(body, config.ffaBodyTier())) result.add("Body: " + body);
        if (!allowed(legs, config.ffaLegTier())) result.add("Legs: " + legs);
        if (head != null && !config.ffaAllowTorvaHelmet() && normalize(head).startsWith("torva")) result.add("Helmet: " + head);
        if (head != null && !config.ffaAllowOathplateHelmet() && normalize(head).startsWith("oathplate")) result.add("Helmet: " + head);
        if (cape != null && !config.ffaAllowInfernalCape() && normalize(cape).startsWith("infernal cape")) result.add("Cape: " + cape);
        return result;
    }
}
