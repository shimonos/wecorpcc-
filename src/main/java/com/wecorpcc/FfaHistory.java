package com.wecorpcc;

import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Bounded local history. Called only by the FFA panel on the EDT. */
final class FfaHistory {
    private static final int LIMIT = 100, MAX_LINES = 128;
    private final Path file = Paths.get(System.getProperty("user.home"), ".runelite", "wecorpcc", "ffa-history-v1.dat");
    private final Deque<Kill> kills = new ArrayDeque<>();
    private Kill active;
    private String error = "";
    private boolean writable = true;
    private static final class Kill {
        long time, value; String winner;
        final List<String> drops = new ArrayList<>();
    }
    FfaHistory() {
        if (!Files.exists(file)) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != 1) throw new IOException("Unknown version");
            int count = in.readInt();
            if (count < 0 || count > LIMIT) throw new IOException("Invalid count");
            for (int i=0;i<count;i++) {
                Kill k = new Kill(); k.time=in.readLong(); k.winner=in.readUTF(); k.value=in.readLong();
                int lines=in.readInt(); if(lines<0 || lines>MAX_LINES) throw new IOException("Invalid drops");
                for(int j=0;j<lines;j++) k.drops.add(in.readUTF());
                kills.addLast(k);
            }
        } catch (IOException | SecurityException ex) { kills.clear(); writable=false; error="History could not be loaded; original file preserved."; }
    }
    void endKill() { active=null; }
    void record(String player, boolean won, long value, String item, long quantity) {
        if (won) {
            active=new Kill(); active.time=System.currentTimeMillis(); active.winner=player;
            kills.addLast(active); while(kills.size()>LIMIT) kills.removeFirst();
        }
        if(active==null) return;
        if(active.drops.size()>=MAX_LINES) return;
        active.drops.add(player+": "+quantity+" x "+item+" ("+String.format(Locale.ROOT,"%,d",value)+" GP)");
        active.value+=value; save();
    }
    private void save() {
        if(!writable) return;
        Path temp=null;
        try {
            Files.createDirectories(file.getParent()); temp=Files.createTempFile(file.getParent(),"ffa-history-", ".tmp");
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temp)))) {
                out.writeInt(1); out.writeInt(kills.size());
                for(Kill k:kills) { out.writeLong(k.time); out.writeUTF(k.winner); out.writeLong(k.value); out.writeInt(k.drops.size()); for(String d:k.drops)out.writeUTF(d); }
            }
            try { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch(AtomicMoveNotSupportedException ex) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
            error="";
        } catch(IOException | SecurityException ex) { error="History save failed; current records remain in memory."; }
        finally { if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException | SecurityException ignored) {} }
    }
    Set<String> names() { Set<String> result=new TreeSet<>(String.CASE_INSENSITIVE_ORDER); for(Kill k:kills)result.add(k.winner); return result; }
    String describe() {
        StringBuilder b=new StringBuilder("Last "+kills.size()+" recorded kills (maximum 100)\nObserved loot only.\n"+error+"\n");
        Iterator<Kill> it=kills.descendingIterator();
        while(it.hasNext()) { Kill k=it.next(); b.append('\n').append(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(Instant.ofEpochMilli(k.time).atZone(ZoneId.systemDefault()))).append(" | ").append(k.winner).append(String.format(Locale.ROOT," | %,d GP%n",k.value)); for(String d:k.drops)b.append(d).append('\n'); }
        return b.toString();
    }
    String describePlayer(String name) { int wins=0; for(Kill k:kills)if(k.winner.equalsIgnoreCase(name))wins++; return String.format(Locale.ROOT,"Saved history (last %d observed kills)%nWins: %d%nShare of recorded wins: %.1f%%%n%s",kills.size(),wins,kills.isEmpty()?0:100.0*wins/kills.size(),error); }
}
