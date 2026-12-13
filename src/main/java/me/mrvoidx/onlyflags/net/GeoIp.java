package me.mrvoidx.onlyflags.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public final class GeoIp {
    static final List<String> DEFAULT_PROVIDERS = List.of(
            "https://api.country.is/%s",
            "https://get.geojs.io/v1/ip/country/%s");

    private static final long COOLDOWN_MS = TimeUnit.MINUTES.toMillis(5);
    private static final Pattern CODE = Pattern.compile("[A-Za-z]{2}");

    private final HttpClient http;
    private final Logger log;
    private final List<String> providers;
    private final AtomicLongArray downUntil;
    private final Map<String, String> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 512;
                }
            });

    public GeoIp(HttpClient http, Logger log) {
        this(http, log, DEFAULT_PROVIDERS);
    }

    public GeoIp(HttpClient http, Logger log, List<String> providers) {
        this.http = http;
        this.log = log;
        this.providers = List.copyOf(providers);
        this.downUntil = new AtomicLongArray(providers.size());
    }

    public String lookup(String ip) {
        if (ip == null) {
            return null;
        }
        int scope = ip.indexOf('%');
        if (scope > 0) {
            ip = ip.substring(0, scope);
        }
        if (isPrivate(ip)) {
            return null;
        }
        String cached = cache.get(ip);
        if (cached != null) {
            return cached;
        }

        long now = System.currentTimeMillis();
        boolean allDown = true;
        for (int i = 0; i < providers.size(); i++) {
            if (downUntil.get(i) <= now) {
                allDown = false;
            }
        }
        for (int i = 0; i < providers.size(); i++) {
            if (!allDown && downUntil.get(i) > now) {
                continue;
            }
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(providers.get(i).replace("%s", ip)))
                        .timeout(Duration.ofSeconds(6))
                        .header("User-Agent", Http.USER_AGENT)
                        .GET().build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                String code = response.statusCode() == 200 ? parse(response.body()) : null;
                if (code != null) {
                    cache.put(ip, code);
                    return code;
                }
                log.fine("Country provider " + (i + 1) + " gave no usable answer (HTTP " + response.statusCode() + ")");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception e) {
                log.log(Level.FINE, "Country provider " + (i + 1) + " failed", e);
            }
            downUntil.set(i, System.currentTimeMillis() + COOLDOWN_MS);
        }
        return null;
    }

    static String parse(String body) {
        if (body == null) {
            return null;
        }
        String text = body.strip();
        if (CODE.matcher(text).matches()) {
            return text.toUpperCase(Locale.ROOT);
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            if (element.isJsonArray() && !element.getAsJsonArray().isEmpty()) {
                element = element.getAsJsonArray().get(0);
            }
            if (element.isJsonObject()) {
                JsonObject object = element.getAsJsonObject();
                for (String key : new String[]{"country", "country_code", "countryCode"}) {
                    JsonElement value = object.get(key);
                    if (value != null && value.isJsonPrimitive()) {
                        String code = value.getAsString().strip();
                        if (CODE.matcher(code).matches()) {
                            return code.toUpperCase(Locale.ROOT);
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    static boolean isPrivate(String ip) {
        try {
            InetAddress address = InetAddress.getByName(ip);
            if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
                return true;
            }
            byte[] b = address.getAddress();
            if (b.length == 16) {
                return (b[0] & 0xFE) == 0xFC;
            }
            return (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64;
        } catch (Exception e) {
            return true;
        }
    }
}
