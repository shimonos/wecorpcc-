package com.wecorpcc;

import com.google.gson.JsonObject;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class FfaPartyManager implements AutoCloseable {

    private final FfaPartyClient api;

    private final ScheduledExecutorService worker =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "wecorp-ffa-party");
            t.setDaemon(true);
            return t;
           });

    private final java.util.concurrent.atomic.AtomicBoolean creatingParty = new java.util.concurrent.atomic.AtomicBoolean(false);

    private final java.util.concurrent.atomic.AtomicBoolean refreshQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile Target target;
    private volatile boolean closed;

    private volatile FfaPartyClient.Party party;
    private volatile boolean general;

    private String token;
    private String joinedPartyId;
    private Target previousTarget;

    private final java.util.Map<String, String> savedTokens =
        new java.util.LinkedHashMap<String, String>(64, 0.75f, true) { protected boolean removeEldestEntry(java.util.Map.Entry<String, String> eldest) { return size() > 64; } };

    private volatile Consumer<String> listener = s -> {};
    private volatile Runnable creationListener = () -> {};
    private volatile Runnable generalTransferListener = () -> {};
    private volatile Runnable partyEndedListener = () -> {};
    void setPartyEndedListener(Runnable callback) { partyEndedListener = callback; }
    void setGeneralTransferListener(Runnable callback) { generalTransferListener = callback; }
    void setCreationListener(Runnable callback) { creationListener = callback; }

    private static final class Target {
        final String url;
        final int world;
volatile String sharedName;
        volatile long observed = System.nanoTime();

        Target(String url, int world) {
            this.url = url;
            this.world = world;
        }
    }

    FfaPartyManager(FfaPartyClient api) {
        this.api = api;

        worker.scheduleWithFixedDelay(
            this::refresh, 0, 60, TimeUnit.SECONDS
        );
    }

    void setListener(Consumer<String> listener) {
        this.listener = listener == null ? s -> {} : listener;
    }

    synchronized void update(
        String url,
        int world,
        boolean eligible, String sharedName
    ) {
        if (closed) return;
if (sharedName != null) {
    sharedName = sharedName.replace('\u00A0', ' ').trim();

    if (!sharedName.matches("[A-Za-z0-9 _-]{1,12}")) {
        sharedName = null;
    }
}
        String valid = eligible
            ? FfaPartyClient.validUrl(url)
            : null;

        if (valid == null || world < 301 || world > 999) { resetMembership(false); return; }

        Target old = target;

        if (old != null
            && old.world == world
            && Objects.equals(old.url, valid)) {
boolean nameChanged = !Objects.equals(old.sharedName, sharedName); if (nameChanged) { resetMembership(false); Target replacement = new Target(valid, world); replacement.sharedName = sharedName; target = replacement; party = null; general = false; } else { old.observed = System.nanoTime(); } if (nameChanged && refreshQueued.compareAndSet(false, true)) { worker.execute(() -> { refreshQueued.set(false); refresh(); }); }
            return;
        }

        resetMembership(false); target = new Target(valid, world);
target.sharedName = sharedName;
        party = null;
        general = false;

        if (refreshQueued.compareAndSet(false, true)) {
            worker.execute(() -> {
                refreshQueued.set(false);
                refresh();
            });
        }
    }

    private void notifyStatus(Target t, String message) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (!closed && target == t && (t == null || active(t))) {
                listener.accept(message);
            }
        });
    }

    private boolean active(Target t) {
        return !closed
            && t != null
            && target == t
            && System.nanoTime() - t.observed
                < TimeUnit.SECONDS.toNanos(5);
    }
    synchronized void createParty(JsonObject rules) {
        Target t = target;

        if (!active(t) || rules == null) {
            notifyStatus(t, "Enter the public Corp room first.");
            return;
        }

        JsonObject selectedRules = rules.deepCopy();

        if (hasParty() || !creatingParty.compareAndSet(false, true)) return; try { worker.execute(() -> { try {
            if (!active(t)) return;

            try {
                FfaPartyClient.Reply reply =
                    api.createParty(
                        t.url,
                        t.world,
                        selectedRules, t.sharedName);

                if (!active(t)) { if (reply.status == 201 && t.sharedName != null) { try { FfaPartyClient.Result stale = api.readResult(reply); if (stale != null && stale.party != null && stale.generalToken != null && stale.party.world == t.world) { api.heartbeat(t.url, t.world, stale.party.id, stale.generalToken, null); } } catch (Exception ignored) {} } return; } if (reply.status == 409) {
                    notifyStatus(t, 
                        "An FFA party already exists in this world."
                    );
                    refresh();
                    return;
                }

                if (reply.status != 201) {
                    notifyStatus(t, "Unable to create FFA party.");
                    return;
                }

                FfaPartyClient.Result result =
                    api.readResult(reply);

                if (rememberCreator(t, result)) {
                    notifyStatus(t, "FFA Party - General");
                } else {
                    notifyStatus(t, 
                        "Unable to confirm party membership."
                    );
                }

            } catch (Exception e) {
                if (active(t)) {
                    notifyStatus(t, 
                        "FFA party connection unavailable."
                    );
                }
            }
        } finally { creatingParty.set(false); } }); } catch (java.util.concurrent.RejectedExecutionException ex) { creatingParty.set(false); }
    }
    private boolean rememberCreator(
        Target t,
        FfaPartyClient.Result result
    ) {
        if (result == null
            || result.party == null
            || result.party.id == null
            || result.party.world != t.world
            || result.party.rules == null
            || result.generalToken == null
            || !result.generalToken.matches("[a-f0-9]{64}")) {
            return false;
        }

        synchronized (this) {
            if (!active(t)) return false;

            token = result.generalToken;

            savedTokens.put(
                t.url + "|" + t.world + "|" + result.party.id,
                token
            );

            previousTarget = t;
            joinedPartyId = result.party.id;
            party = result.party;
            general = true;
            creationListener.run();
            return true;
        }
    }
    synchronized void disable() { resetMembership(true); }
    synchronized void consentChanged() { resetMembership(false); } private synchronized void resetMembership(boolean clearTokens) { final Target withdrawalTarget = previousTarget; final String withdrawalToken = token; final String withdrawalParty = joinedPartyId; if (!closed && withdrawalTarget != null && withdrawalToken != null && withdrawalParty != null) { try { worker.execute(() -> { try { api.heartbeat(withdrawalTarget.url, withdrawalTarget.world, withdrawalParty, withdrawalToken, null); } catch (Exception ignored) {} }); } catch (RejectedExecutionException ignored) {} }
        target = null;
        party = null;
        general = false;
        token = null;
        joinedPartyId = null;
        previousTarget = null;
        if (clearTokens) savedTokens.clear();
    }

    private void refresh() {
        Target t = target;

        if (!active(t)) return;

        try {
            synchronized (this) {
                if (!active(t)) return;
                if (previousTarget != t) {
                    previousTarget = t;
                    token = null;
                    joinedPartyId = null;
                }
            }

            FfaPartyClient.Reply reply =
                api.findParty(t.url, t.world);

            if (!active(t)) return;

            if (reply.status == 404) {
                synchronized (this) {
                    if (!active(t)) return;
                    boolean hadParty = joinedPartyId != null && party != null;
                    clear(t);
                    joinedPartyId = null;
                    token = null;
                    if (hadParty) { partyEndedListener.run(); }
                }
                notifyStatus(t, "No active FFA party");
                return;
            }

            if (reply.status != 200) {
                clear(t);
                notifyStatus(t, "FFA party server unavailable");
                return;
            }

            FfaPartyClient.Party found =
                api.readParty(reply);

            if (found == null
                || found.id == null
                || found.world != t.world
                || found.rules == null) {
                clear(t);
                return;
            }

            if (!active(t)) return;

            final String requestToken;
            final boolean alreadyJoined;
            synchronized (this) {
                if (!active(t)) return;
                String partyTokenKey = t.url + "|" + t.world + "|" + found.id;
                alreadyJoined = found.id.equals(joinedPartyId);
                token = savedTokens.computeIfAbsent(partyTokenKey, key -> api.newToken());
                requestToken = token;
            }
            if (!active(t)) return;

            FfaPartyClient.Reply membership;

            if (alreadyJoined) {
                membership = api.heartbeat(
                    t.url, t.world, found.id, requestToken, t.sharedName
                );

                if (membership.status == 404 && active(t)) {
                    membership = api.join(
                        t.url, t.world, found.id, requestToken, t.sharedName
                    );
                }

            } else {
                membership = api.join(
                   t.url, t.world, found.id, requestToken, t.sharedName
                );
            }

            if (!active(t)) { if (t.sharedName != null) { try { api.heartbeat(t.url, t.world, found.id, requestToken, null); } catch (Exception ignored) {} } return; } if (membership.status != 200) {
                clear(t);
                return;
            }

            FfaPartyClient.Result result =
                api.readResult(membership);

            if (result == null
                || result.party == null
                || !found.id.equals(result.party.id)
                || result.party.world != t.world
                || result.party.rules == null) {
                clear(t);
                return;
            }

            synchronized (this) {
                if (!active(t)) return;

                boolean becameGeneral = party != null && found.id.equals(joinedPartyId) && !general && result.isGeneral;
                joinedPartyId = found.id;
                party = result.party;
                general = result.isGeneral;
                if (becameGeneral) { generalTransferListener.run(); }
            }

            notifyStatus(t, 
                general
                    ? "FFA Party - General"
                    : "FFA Party - Member"
            );

        } catch (Exception e) {
            clear(t);

            if (active(t)) {
                notifyStatus(t, "FFA party connection unavailable");
            }
        }
    }

    private synchronized void clear(Target t) {
        if (target == t) {
            party = null;
            general = false;
        }
    }

    boolean isEligible() { return active(target); }

    boolean isCreatingParty() { return creatingParty.get(); }

    boolean hasParty() {
        return active(target) && party != null;
    }

    boolean isGeneral() {
        return hasParty() && general;
    }

    int memberCount() {
        FfaPartyClient.Party p = party;
        return hasParty() && p != null ? p.memberCount : 0;
    }

    JsonObject getRules() {
        FfaPartyClient.Party p = party;

        return hasParty() && p != null && p.rules != null
            ? p.rules.deepCopy()
            : null;
    }

    @Override
    public void close() { synchronized (this) { if (closed) return; disable(); closed = true; worker.execute(api::close); worker.shutdown(); } }
synchronized String getGeneralName() { FfaPartyClient.Party p = party; if (!hasParty() || p == null || p.generalName == null) return null; String name = p.generalName.trim(); return name.matches("[A-Za-z0-9 _-]{1,12}") ? name : null; }
}