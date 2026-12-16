package com.wecorpcc;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Local bounded rare-drop log; only accepted FFA loot events reach this class. */
final class FfaRareHistory {
    private static final int LIMIT = 500;
    private static final String[] ITEMS = {"elysian sigil", "spectral sigil", "arcane sigil", "pet dark core"};
    private final Path file = Paths.get(System.getProperty("user.home"), ".runelite", "wecorpcc", "ffa-rares-v1.dat");
    private final Deque<Entry> entries = new ArrayDeque<>();
    private boolean writable = true;
    private String error = "";
    private static final class Entry {
        String player, item; long time, quantity, value; int world, kc;
    }
    FfaRareHistory() {
        try {
            if (!Files.exists(file)) return;
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                if (in.readInt() != 1) throw new IOException("Version");
                int n = in.readInt();
                if (n < 0 || n > LIMIT) throw new IOException("Count");
                for (int i=0;i<n;i++) {
                    Entry e = new Entry(); e.player=in.readUTF(); e.item=in.readUTF(); e.time=in.readLong(); e.quantity=in.readLong(); e.value=in.readLong(); e.world=in.readInt(); e.kc=in.readInt(); entries.addLast(e);
                }
            }
        } catch (IOException | SecurityException ex) { entries.clear(); writable=false; error="Rare history could not be loaded; original preserved."; }
    }
    void record(String player, String item, long quantity, long value, int world, int kc) {
        String key=item.toLowerCase(Locale.ROOT);
        if (!Arrays.asList(ITEMS).contains(key)) return;
        Entry e=new Entry(); e.player=player; e.item=key; e.quantity=quantity; e.value=value; e.world=world; e.kc=kc; e.time=System.currentTimeMillis();
        entries.addLast(e); while(entries.size()>LIMIT) entries.removeFirst(); save();
    }
    private void save() {
        if (!writable) return;
        Path temp=null;
        try {
            Files.createDirectories(file.getParent()); temp=Files.createTempFile(file.getParent(),"ffa-rares-",".tmp");
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                out.writeInt(1); out.writeInt(entries.size());
                for(Entry e:entries) { out.writeUTF(e.player); out.writeUTF(e.item); out.writeLong(e.time); out.writeLong(e.quantity); out.writeLong(e.value); out.writeInt(e.world); out.writeInt(e.kc); }
            }
            try { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch(AtomicMoveNotSupportedException ex) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
            error="";
        } catch(IOException | SecurityException ex) { error="Rare history save failed; records remain in memory."; }
        finally { if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException | SecurityException ignored) {} }
    }
    String describe() {
        StringBuilder b=new StringBuilder("Observed FFA rare drops (latest 500 entries)\n");
        for(String item:ITEMS) { long count=0; for(Entry e:entries) if(item.equals(e.item)) count+=e.quantity; b.append(item).append(": ").append(count).append('\n'); }
        b.append(error).append("\nKC refers to observed trip KC, not account KC.\n");
        Iterator<Entry> it=entries.descendingIterator();
        while(it.hasNext()) { Entry e=it.next(); b.append('\n').append(e.quantity).append(" x ").append(e.item).append(" | ").append(e.player).append("\nWorld ").append(e.world).append(" | Trip KC ").append(e.kc<0?"unknown":Integer.toString(e.kc)).append(" | ").append(Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append(" | ").append(e.value>0?String.format(Locale.ROOT,"%,d GP",e.value):"GP unavailable").append('\n'); }
        return b.toString();
    }
}
