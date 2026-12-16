package com.wecorpcc;
import java.util.Deque;
import java.util.*;
import net.runelite.api.*;
import net.runelite.api.kit.KitType;
import net.runelite.client.game.ItemManager;

/** Client-thread observations only; published rows are immutable snapshots. */
final class FfaLiveTracker {
    private static final long ABSENCE = 900000L;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private boolean active;
    private long observedKill;
    private final Deque<String> violationHistory = new ArrayDeque<>();
    private volatile String publishedHistory = "No completed-kill violations recorded yet.";
    String violationHistory() { return publishedHistory; }
    private static final class Entry {
        long seen; int kc, specs, cycle = -1; boolean incomplete, present;
        final Set<String> violations = new LinkedHashSet<>();
    }
    static final class Row {
        final String name, reason; final int kc, status;
        Row(String name, String reason, int kc, int status) { this.name=name; this.reason=reason; this.kc=kc; this.status=status; }
    }
    static java.awt.Color displayColor(int status) {
        if (status == 0) return java.awt.Color.GRAY;
        boolean bright = (System.currentTimeMillis() / 500) % 2 == 0;
        return status < 0 ? (bright ? java.awt.Color.RED : new java.awt.Color(150, 40, 40))
                : (bright ? java.awt.Color.GREEN : new java.awt.Color(35, 145, 35));
    }
    private Entry observe(Player p) {
        long now=System.currentTimeMillis();
        Entry e=entries.computeIfAbsent(p.getName(), k -> new Entry());
        if (now-e.seen>=ABSENCE) { e.kc=0; e.incomplete=true; }
        e.seen=now; e.present=true; return e;
    }
    void begin() { active=true; observedKill++; for (Entry e:entries.values()) { e.specs=0; e.cycle=-1; e.violations.clear(); e.incomplete=!e.present; } }
    void leave() { active=false; for (Entry e:entries.values()) { e.present=false; e.incomplete=true; } }
    boolean finish(WeCorpConfig cfg) {
        if (!active) return false;
        boolean changed = false;
        for (Map.Entry<String, Entry> pair : entries.entrySet()) {
            Entry e = pair.getValue();
            if (e.present) e.kc++;
            List<String> reasons = new ArrayList<>(e.violations);
            if (e.present && !e.incomplete && cfg.ffaRequireDwhMaul() && e.specs < 2)
                reasons.add("Missing specs (" + e.specs + "/2)");
            if (reasons.isEmpty()) continue;
            violationHistory.addFirst("Kill #" + observedKill + " | " + pair.getKey() + " | " + String.join(" | ", reasons));
            while (violationHistory.size() > 100) violationHistory.removeLast();
            changed = true;
        }
        if (changed) publishedHistory = String.join("\n", violationHistory);
        active = false;
        return changed;
    }
    private String item(PlayerComposition c, KitType slot, ItemManager items) {
        int id=c.getEquipmentId(slot); return id<0 ? "Empty" : items.getItemComposition(id).getName();
    }
    void gear(Player p, WeCorpConfig cfg, ItemManager items) {
        Entry e=observe(p); if(!active) return;
        PlayerComposition c=p.getPlayerComposition();
        if(c==null) { e.incomplete=true; return; }
        e.violations.addAll(FfaEquipmentRules.violations(cfg,item(c,KitType.TORSO,items),item(c,KitType.LEGS,items),item(c,KitType.HEAD,items),item(c,KitType.CAPE,items)));
    }
    void scan(Client client, WeCorpConfig cfg, ItemManager items) {
        for(Entry e:entries.values()) e.present=false;
        for(Player p:client.getPlayers()) if(p!=null && p.getName()!=null && p.getWorldLocation()!=null && p.getWorldLocation().getRegionID()==11844) gear(p,cfg,items);
        for (Entry e : entries.values()) if (!e.present && active) e.incomplete = true;
        long now=System.currentTimeMillis(); entries.entrySet().removeIf(x -> !x.getValue().present && now-x.getValue().seen>=ABSENCE);
    }
    void attack(Player p, int animation, int cycle, WeCorpConfig cfg, ItemManager items) {
        if(!active || p.getName()==null || !(p.getInteracting() instanceof NPC) || ((NPC)p.getInteracting()).getId()!=319) return;
        gear(p,cfg,items); Entry e=entries.get(p.getName()); if(e.cycle==cycle) return;
        FfaSpecialRules.Attack a;
        switch(animation) { case 1378: a=FfaSpecialRules.Attack.DWH; break; case 11124: a=FfaSpecialRules.Attack.ELDER_MAUL; break; case 11275: a=FfaSpecialRules.Attack.VOIDWAKER; break; default:return; }
        e.cycle=cycle;
        if(a==FfaSpecialRules.Attack.DWH || a==FfaSpecialRules.Attack.ELDER_MAUL) e.specs++;
        String v=FfaSpecialRules.violation(cfg.ffaRequireDwhMaul(),cfg.ffaAllowVoidwakerSpec(),cfg.ffaAllowHalberdSpec(),a); if(v!=null)e.violations.add(v);
    }
    List<Row> rows(WeCorpConfig cfg) {
        List<Row> rows=new ArrayList<>(); for(Map.Entry<String,Entry> x:entries.entrySet()) { Entry e=x.getValue(); if(!e.present)continue;
            List<String> reasons=new ArrayList<>(e.violations); boolean missing=cfg.ffaRequireDwhMaul() && e.specs<2;
            if(cfg.ffaRequireDwhMaul()) reasons.add("Specs "+Math.min(2,e.specs)+"/2");
            int status=!e.violations.isEmpty()? -1 : e.incomplete?0:missing?-1:1;
            if(status==0)reasons.add("Incomplete observation"); if(reasons.isEmpty())reasons.add("Compliant");
            rows.add(new Row(x.getKey(),String.join(" | ",reasons),e.kc,status));
        } return Collections.unmodifiableList(rows);
    }
}
