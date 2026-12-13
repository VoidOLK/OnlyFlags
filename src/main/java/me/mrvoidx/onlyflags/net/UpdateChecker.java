package me.mrvoidx.onlyflags.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class UpdateChecker {

    public static final String DEFAULT_BASE = "https://api.modrinth.com";
    public static final String PAGE = "https://modrinth.com/plugin/onlyflags";

    private static final String PROJECT = "onlyflags";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long FIRST_CHECK_SECONDS = 30;
    private static final long INTERVAL_HOURS = 12;
    private static final Pattern VERSION = Pattern.compile("v?\\d+(\\.\\d+)*");

    private final HttpClient http;
    private final ScheduledExecutorService scheduler;
    private final String current;
    private final String base;
    private final Logger log;
    private volatile String latest;
    private volatile boolean announced;
    private ScheduledFuture<?> task;

    public UpdateChecker(HttpClient http, ScheduledExecutorService scheduler, String current, String base, Logger log) {
        this.http = http;
        this.scheduler = scheduler;
        this.current = current;
        this.base = base;
        this.log = log;
    }

    public void start() {
        try {
            task = scheduler.scheduleWithFixedDelay(this::safeCheck, FIRST_CHECK_SECONDS,
                    INTERVAL_HOURS * 3600, TimeUnit.SECONDS);
        } catch (RejectedExecutionException ignored) {
        }
    }

    public void stop() {
        if (task != null) {
            task.cancel(false);
        }
    }

    public String latest() {
        return latest;
    }

    private void safeCheck() {
        try {
            check();
        } catch (Exception e) {
            log.log(Level.FINE, "Update check failed", e);
        }
    }

    public void check() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/v2/project/" + PROJECT + "/version"))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "VoidOLK/OnlyFlags/" + current + " (update checker)")
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        byte[] body;
        try (InputStream in = response.body()) {
            body = in.readNBytes(MAX_BYTES + 1);
        }
        if (response.statusCode() != 200 || body.length > MAX_BYTES) {
            return;
        }
        String best = best(new String(body, StandardCharsets.UTF_8));
        if (best != null && compare(best, current) > 0) {
            latest = best;
            if (!announced) {
                announced = true;
                log.info("A new OnlyFlags version is available: " + best + " (you have " + current + "). " + PAGE);
            }
        } else {
            latest = null;
        }
    }

    static String best(String json) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            return null;
        }
        if (!root.isJsonArray()) {
            return null;
        }
        String best = null;
        for (JsonElement element : root.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject object = element.getAsJsonObject();
            String type = text(object, "version_type");
            String number = text(object, "version_number");
            if (!"release".equals(type) || number == null || !VERSION.matcher(number).matches()) {
                continue;
            }
            if (best == null || compare(number, best) > 0) {
                best = number;
            }
        }
        return best;
    }

    static int compare(String a, String b) {
        int[] x = parts(a);
        int[] y = parts(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int diff = Integer.compare(i < x.length ? x[i] : 0, i < y.length ? y[i] : 0);
            if (diff != 0) {
                return diff;
            }
        }
        return 0;
    }

    private static int[] parts(String version) {
        String[] pieces = (version.startsWith("v") ? version.substring(1) : version).split("\\.");
        int[] out = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            try {
                out[i] = Integer.parseInt(pieces[i].replaceAll("\\D.*$", ""));
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
