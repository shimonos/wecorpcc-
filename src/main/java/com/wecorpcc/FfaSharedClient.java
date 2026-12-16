package com.wecorpcc;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.MediaType;
import okhttp3.Response;
import java.net.URI;
import java.util.*;
import java.util.function.Consumer;
import com.google.gson.*;
import java.util.concurrent.*;

/** Optional aggregate-only reporting; never receives player identities. */
final class FfaSharedClient implements AutoCloseable {
    private final OkHttpClient http;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "wecorp-ffa-count"); t.setDaemon(true); return t; });
    private volatile Target target;
    private volatile String directoryUrl;
    private volatile Consumer<String> directoryListener = value -> {};
    void setDirectoryListener(Consumer<String> listener) { directoryListener=listener; }
    void directory(String url, boolean enabled) {
        String next=enabled?validUrl(url):null;
        if (Objects.equals(next,directoryUrl)) return;
        directoryUrl=next;
        directoryListener.accept(next==null?"FFA world monitoring disabled or not configured":"Loading FFA worlds...");
        if(next!=null) worker.execute(this::fetchDirectory);
    }
    private static String validUrl(String url) {
        try {
            URI u=URI.create(url.trim());
            if(u.getHost()==null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null || !("https".equals(u.getScheme()) || ("http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost())))) return null;
            return url.trim().replaceAll("/+$", "");
        } catch(RuntimeException e) { return null; }
    }
    private void fetchDirectory() {
        String url=directoryUrl; if(url==null)return;
        String result="FFA server unavailable";
        try(Response response=http.newCall(new Request.Builder().url(url+"/ffa/counts").get().build()).execute()) {
            if(response.isSuccessful() && response.body()!=null) {
                String raw=response.peekBody(65537).string();
                if(raw.length()>65536) throw new IllegalArgumentException("Response too large");
                JsonArray entries=gson.fromJson(raw,JsonArray.class);
                Map<Integer,Integer> counts=new TreeMap<>();
                for(JsonElement entry:entries) {
                    JsonObject obj=entry.getAsJsonObject();
                    if(obj.entrySet().size()!=2) throw new IllegalArgumentException("Unexpected fields");
                    int world=obj.get("world").getAsInt(), players=obj.get("players").getAsInt();
                    if(world<301 || world>999 || players<1 || players>2000) throw new IllegalArgumentException("Invalid count");
                    counts.put(world,players);
                }
                StringBuilder text=new StringBuilder();
                if(counts.containsKey(310)) text.append("World 310 (Home) - ").append(counts.remove(310)).append(" players\n");
                counts.forEach((world,players)->text.append("World ").append(world).append(" - ").append(players).append(" players\n"));
                result=text.length()==0?"No active FFA groups":text.toString().trim();
            }
        } catch(Exception ignored) { }
        if(Objects.equals(url,directoryUrl)) directoryListener.accept(result);
    }
    private final Gson gson;
    private static final class Target {
        final String url; final int world, players; final long observed = System.nanoTime();
        Target(String url, int world, int players) { this.url=url; this.world=world; this.players=players; }
    }
    FfaSharedClient(OkHttpClient client, Gson gson) {
        this.gson = gson;
        http=client.newBuilder().followRedirects(false).followSslRedirects(false).connectTimeout(3,TimeUnit.SECONDS).readTimeout(3,TimeUnit.SECONDS).callTimeout(5,TimeUnit.SECONDS).build();
        worker.scheduleWithFixedDelay(() -> { report(); fetchDirectory(); }, 0, 60, TimeUnit.SECONDS);
    }
    void update(String url, int world, int players) {
        target=null;
        if (world<301 || world>999 || players<1 || players>2000) return;
        try {
            URI u=URI.create(url.trim());
            if (u.getHost()==null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null || !("https".equals(u.getScheme()) || ("http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost())))) return;
            target=new Target(url.trim().replaceAll("/+$", ""),world,players);
        } catch (RuntimeException ignored) { }
    }
    private void report() {
        Target t=target; if(t==null || System.nanoTime()-t.observed > TimeUnit.SECONDS.toNanos(5))return;
        String json="{\"world\":"+t.world+",\"players\":"+t.players+"}";
        try {
            Request request=new Request.Builder().url(t.url+"/ffa/counts").post(RequestBody.create(MediaType.parse("application/json"),json)).build();
            Target current=target;
            if(current==null || current.world!=t.world || !current.url.equals(t.url))return;
            try(Response response=http.newCall(request).execute()) { /* no remote rules or identities */ }
        } catch(Exception ignored) { }
    }
    public void close(){target=null;directoryUrl=null;worker.shutdownNow();}
}
