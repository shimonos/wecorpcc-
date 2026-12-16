package com.wecorpcc;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the observed Corp loot announcement format. */
final class MassLootDrop {
    private static final Pattern DROP = Pattern.compile(
            "^(.+?) received a drop:\\s*(?:(\\d[\\d,]*)\\s*[xX]\\s+)?(.+?)$",
            Pattern.CASE_INSENSITIVE);
    final String player;
    final String item;
    final long quantity;

    private MassLootDrop(String player, String item, long quantity) {
        this.player = player;
        this.item = item;
        this.quantity = quantity;
    }

    static MassLootDrop parse(String text) {
        Matcher match = DROP.matcher(text.replace('\u00a0', ' ').trim());
        if (!match.matches()) return null;
        try {
            long quantity = match.group(2) == null ? 1 :
                    Long.parseLong(match.group(2).replace(",", ""));
            if (quantity <= 0 || quantity > Integer.MAX_VALUE) return null;
            String item = match.group(3).trim().replaceFirst(
                    "(?i)\\s*\\(Corporeal Beast\\)$", "");
            return new MassLootDrop(match.group(1).trim(), item, quantity);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    boolean isPet() { return item.equalsIgnoreCase("Pet dark core"); }
}
