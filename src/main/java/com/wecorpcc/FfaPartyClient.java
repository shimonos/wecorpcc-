package com.wecorpcc;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.MediaType;
import okhttp3.Response;

import java.net.URI;
import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

final class FfaPartyClient implements AutoCloseable {

    private final OkHttpClient http;
    private final Gson gson;
    private final SecureRandom random = new SecureRandom();

    private volatile boolean closed;

    FfaPartyClient(OkHttpClient client, Gson gson) {
        this.gson = gson.newBuilder().serializeNulls().create();
        http = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build();
    }

    static final class Party {
        String id;
        int world;
        JsonObject rules;
        long createdAt;
      int memberCount;
String generalName;
    }

    static final class Result {
        Party party;
        String generalToken;
        boolean isGeneral;
    }

    static final class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    static String validUrl(String value) {
        try {
            URI uri = URI.create(value.trim());

            boolean secure = "https".equals(uri.getScheme());

            boolean local =
                "http".equals(uri.getScheme())
                && "127.0.0.1".equals(uri.getHost());

            if ((!secure && !local)
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null) {
                return null;
            }

            return value.trim().replaceAll("/+$", "");

        } catch (RuntimeException e) {
            return null;
        }
    }

    String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);

        StringBuilder token = new StringBuilder(64);

        for (byte b : bytes) {
            token.append(String.format("%02x", b & 255));
        }

        return token.toString();
    }

    private Reply request(
        String url,
        String path,
        JsonObject body
    ) throws Exception {

        if (closed) {
            throw new IllegalStateException("Client closed");
        }

        String base = validUrl(url);

        if (base == null) {
            throw new IllegalArgumentException("Invalid server URL");
        }

        Request.Builder builder = new Request.Builder()
            .url(base + path)
            .header("Cache-Control", "no-store");

        if (body == null) {
            builder.get();
        } else {
            builder.post(RequestBody.create(
                MediaType.parse("application/json"),
                gson.toJson(body)
            ));
        }

        try (Response response =
                 http.newCall(builder.build()).execute()) {

            String raw = response.peekBody(65537).string();

            if (raw.length() > 65536) {
                throw new IllegalArgumentException(
                    "Response too large"
                );
            }

            return new Reply(response.code(), raw);
        }
    }

    private static void validateWorld(int world) {
        if (world < 301 || world > 999) {
            throw new IllegalArgumentException("Invalid world");
        }
    }

    Reply findParty(String url, int world) throws Exception {
        validateWorld(world);

        return request(
            url,
            "/ffa/parties/" + world,
            null
        );
    }

    Reply createParty(
        String url,
        int world,
        JsonObject rules
    ) throws Exception {

        validateWorld(world);

        JsonObject body = new JsonObject();
        body.addProperty("world", world);
        body.add("rules", rules.deepCopy());

        return request(url, "/ffa/parties", body);
    }

    private JsonObject membership(
        String partyId,
        String token
    ) {
        if (partyId == null || partyId.isEmpty()
            || token == null
            || !token.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException(
                "Invalid membership"
            );
        }

        JsonObject body = new JsonObject();
        body.addProperty("partyId", partyId);
        body.addProperty("token", token);

        return body;
    }

    Reply join(
        String url,
        int world,
        String partyId,
        String token
    ) throws Exception {

        validateWorld(world);

        return request(
            url,
            "/ffa/parties/" + world + "/join",
            membership(partyId, token)
        );
    }

    Reply heartbeat(
        String url,
        int world,
        String partyId,
        String token
    ) throws Exception {

        validateWorld(world);

        return request(
            url,
            "/ffa/parties/" + world + "/heartbeat",
            membership(partyId, token)
        );
    }

    private void addSharedName(JsonObject body, String rsn) {
        if (rsn == null || rsn.trim().isEmpty()) {
            body.add("rsn", com.google.gson.JsonNull.INSTANCE);
            return;
        }

        String name = rsn.trim();

        if (!name.matches("[A-Za-z0-9 _-]{1,12}")) {
            throw new IllegalArgumentException(
                "Invalid RuneScape username"
            );
        }

        body.addProperty("rsn", name);
    }

    Reply createParty(
        String url,
        int world,
        JsonObject rules,
        String rsn
    ) throws Exception {

        validateWorld(world);

        JsonObject body = new JsonObject();
        body.addProperty("world", world);
        body.add("rules", rules.deepCopy());

        addSharedName(body, rsn);

        return request(url, "/ffa/parties", body);
    }

    Reply join(
        String url,
        int world,
        String partyId,
        String token,
        String rsn
    ) throws Exception {

        validateWorld(world);

        JsonObject body = membership(partyId, token);
        addSharedName(body, rsn);

        return request(
            url,
            "/ffa/parties/" + world + "/join",
            body
        );
    }

    Reply heartbeat(
        String url,
        int world,
        String partyId,
        String token,
        String rsn
    ) throws Exception {

        validateWorld(world);

        JsonObject body = membership(partyId, token);
        addSharedName(body, rsn);

        return request(
            url,
            "/ffa/parties/" + world + "/heartbeat",
            body
        );
    }


    Party readParty(Reply reply) {
        return gson.fromJson(reply.body, Party.class);
    }

    Result readResult(Reply reply) {
        return gson.fromJson(reply.body, Result.class);
    }

    @Override
    public void close() {
        closed = true;
    }
}