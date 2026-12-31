package io.github.codemastervy.arcvolume;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Posts the settled level to a Home Assistant webhook. No Android classes.
 *
 * Off unless the app was built with a webhook address (see build.sh); a build without one has no
 * internet permission either. The body is a fixed shape made of numbers and booleans. A level that
 * could not be delivered is tried again for a few minutes, unless a newer one has replaced it.
 */
final class HaWebhook {
    /** Name of the manifest entry build.sh adds. */
    static final String META_URL = "ha_webhook_url";

    private static final int TIMEOUT_MS = 3000;
    /** After a TV start the network needs a moment, and Home Assistant restarts take a minute or two. */
    private static final long[] RETRY_SECONDS = {5, 20, 60, 180};

    private final String url;
    private final Consumer<String> log;
    private final ScheduledExecutorService worker;
    private String latest;

    HaWebhook(String rawUrl, Consumer<String> log) {
        this.url = validUrl(rawUrl);
        this.log = log;
        this.worker = url == null ? null : Executors.newSingleThreadScheduledExecutor();
    }

    /** The address if it is plain http(s), else null, which turns the webhook off. */
    static String validUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        return value.matches("https?://[A-Za-z0-9._:/-]+") ? value : null;
    }

    static String body(int level, int max, boolean muted, boolean soundbar) {
        return "{\"level\":" + level + ",\"max\":" + max + ",\"muted\":" + muted
                + ",\"soundbar\":" + soundbar + "}";
    }

    /** Sends the state if it differs from the last one. Returns at once. */
    synchronized void publish(int level, int max, boolean muted, boolean soundbar) {
        String body = body(level, max, muted, soundbar);
        if (url == null || body.equals(latest)) {
            return;
        }
        latest = body;
        worker.execute(() -> deliver(body, 0));
    }

    void close() {
        if (worker != null) {
            worker.shutdownNow();
        }
    }

    private synchronized boolean isLatest(String body) {
        return body.equals(latest);
    }

    private void deliver(String body, int attempt) {
        if (!isLatest(body)) {
            return;
        }
        String result = post(body);
        log.accept("home assistant " + body + " -> " + result);
        if (!"200".equals(result) && attempt < RETRY_SECONDS.length && !worker.isShutdown()) {
            worker.schedule(() -> deliver(body, attempt + 1), RETRY_SECONDS[attempt], TimeUnit.SECONDS);
        }
    }

    private String post(String body) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            return String.valueOf(connection.getResponseCode());
        } catch (IOException | RuntimeException e) {
            return e.getClass().getSimpleName();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
