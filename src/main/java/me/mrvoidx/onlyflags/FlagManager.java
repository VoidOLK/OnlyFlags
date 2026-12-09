package me.mrvoidx.onlyflags;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

final class FlagManager {
    static final String UNKNOWN = "XX";

    private static final Pattern CODE = Pattern.compile("[A-Z]{2}");
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{32,64}");
    private static final long MIN_GAP_MS = 3_000;
    private static final long RETRY_BACKOFF_MS = 30_000;
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_FAILED_AFTER_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long MAINTENANCE_MINUTES = 10;
    private static final long COUNTRY_TTL_MS = TimeUnit.DAYS.toMillis(7);
    private static final long COUNTRY_PRUNE_MS = TimeUnit.DAYS.toMillis(90);
    private static final long PERMANENT = Long.MAX_VALUE;

    private record Known(String code, long at) {
    }

    private final Logger log;
    private final HttpClient http;
    private final GeoIp geo;
    private volatile MineSkinClient mineSkin;
    private volatile boolean apiKeySet;
    private volatile List<String> pregenerate = List.of();
    private volatile boolean knownLoaded;
    private final ExecutorService io;
    private final ScheduledExecutorService worker;
    private final Path cacheFile;
    private final Path knownFile;
    private volatile String defaultCountry = "";
    private volatile String fallbackText = "";
    private volatile boolean protectColor = true;
    private volatile boolean remember = true;

    private final Map<String, String> hashes = new ConcurrentHashMap<>();
    private final Map<UUID, String> players = new ConcurrentHashMap<>();
    private final Set<UUID> online = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Known> known = new ConcurrentHashMap<>();
    private final AtomicBoolean knownDirty = new AtomicBoolean();
    private final Object saveLock = new Object();
    private final Stats stats;
    private final Map<String, String> tags = new ConcurrentHashMap<>();
    private volatile boolean statsEnabled = true;

    private final Deque<String> queue = new ConcurrentLinkedDeque<>();
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> givenUp = new ConcurrentHashMap<>();
    private final Map<String, Integer> attempts = new HashMap<>();

    private boolean running;
    private volatile long nextAllowedAt;
    private volatile boolean stopped;

    FlagManager(OnlyFlags plugin) {
        this.log = plugin.getLogger();
        Path dir = plugin.getDataFolder().toPath();
        this.cacheFile = dir.resolve("cache.properties");
        this.knownFile = dir.resolve("players.properties");
        this.stats = new Stats(dir.resolve("stats.properties"), log);

        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.geo = new GeoIp(http, log);
        this.io = Executors.newFixedThreadPool(2, daemon("OnlyFlags-geo"));
        this.worker = Executors.newSingleThreadScheduledExecutor(daemon("OnlyFlags-mineskin"));
        applyConfig(plugin.getConfig());
    }

    private void applyConfig(FileConfiguration config) {
        String dc = config.getString("default-country", "").trim().toUpperCase(Locale.ROOT);
        defaultCountry = CODE.matcher(dc).matches() ? dc : "";
        fallbackText = config.getString("fallback-text", "");
        protectColor = !"false".equalsIgnoreCase(config.getString("protect-flag-color", "true"));
        remember = !"false".equalsIgnoreCase(config.getString("remember-players", "true"));
        statsEnabled = !"false".equalsIgnoreCase(config.getString("statistics", "true"));
        rebuildTags();

        String key = config.getString("mineskin-api-key", "").trim();
        apiKeySet = !key.isBlank();
        mineSkin = new MineSkinClient(http, key, MineSkinClient.DEFAULT_BASE);

        List<String> codes = new ArrayList<>();
        for (String raw : config.getStringList("pregenerate")) {
            String code = raw.trim().toUpperCase(Locale.ROOT);
            if (CODE.matcher(code).matches() && !codes.contains(code)) {
                codes.add(code);
            }
        }
        pregenerate = List.copyOf(codes);
    }

    void start() {
        loadCache();
        stats.load();
        if (remember) {
            loadKnown();
            knownLoaded = true;
        }
        seedFlags();
        worker.scheduleWithFixedDelay(this::maintenance, MAINTENANCE_MINUTES, MAINTENANCE_MINUTES, TimeUnit.MINUTES);
    }

    private void seedFlags() {
        ensure(UNKNOWN);
        if (!defaultCountry.isEmpty()) {
            ensure(defaultCountry);
        }
        int queued = 0;
        for (String code : pregenerate) {
            if (!hashes.containsKey(code)) {
                queued++;
            }
            ensure(code);
        }
        if (queued > 0) {
            log.info("Pre-generating " + queued + " flag texture(s) in the background...");
        }
    }

    void reload(FileConfiguration config) {
        applyConfig(config);
        if (remember && !knownLoaded) {
            loadKnown();
            knownLoaded = true;
        }
        givenUp.clear();
        seedFlags();
        for (String code : new HashSet<>(players.values())) {
            ensure(code);
        }
    }

    List<String> status() {
        List<String> out = new ArrayList<>();
        out.add("Flags ready: " + hashes.size()
                + (hashes.isEmpty() ? "" : " (" + String.join(", ", new TreeSet<>(hashes.keySet())) + ")"));
        out.add("Generating / queued: " + (pending.isEmpty() ? "none" : String.join(", ", new TreeSet<>(pending))));
        if (!givenUp.isEmpty()) {
            List<String> failed = new ArrayList<>();
            for (String code : new TreeSet<>(givenUp.keySet())) {
                Long since = givenUp.get(code);
                failed.add(since != null && since == PERMANENT ? code + " (no such flag)" : code + " (retrying later)");
            }
            out.add("Failed: " + String.join(", ", failed));
        }
        long wait = nextAllowedAt - System.currentTimeMillis();
        if (wait > 1_000 && !pending.isEmpty()) {
            out.add("Next MineSkin request in: " + (wait / 1_000) + "s");
        }
        out.add("Statistics: " + (statsEnabled ? "on" : "off") + ", " + stats.playersToday() + " player(s) counted today");
        out.add("Players tracked: " + players.size() + (remember ? " (remembered: " + known.size() + ")" : ""));
        out.add("MineSkin API key: " + (apiKeySet ? "set" : "not set (strict limits)"));
        return out;
    }

    void shutdown() {
        stopped = true;
        worker.shutdownNow();
        io.shutdownNow();
        saveKnown();
        stats.save();
    }

    void track(Player player) {
        if (stopped) {
            return;
        }
        UUID id = player.getUniqueId();
        String ip = ipOf(player);
        online.add(id);

        Known remembered = remember ? known.get(id) : null;
        if (remembered != null && System.currentTimeMillis() - remembered.at() < COUNTRY_TTL_MS) {
            players.put(id, remembered.code());
            count(id, remembered.code());
            ensure(remembered.code());
            return;
        }

        try {
            io.execute(() -> {
                try {
                    String detected = geo.lookup(ip);
                    String country = detected;
                    if (country == null) {
                        country = remembered != null ? remembered.code()
                                : defaultCountry.isEmpty() ? UNKNOWN : defaultCountry;
                    } else if (remember) {
                        known.put(id, new Known(detected, System.currentTimeMillis()));
                        knownDirty.set(true);
                    }
                    if (online.contains(id)) {
                        players.put(id, country);
                        count(id, country);
                    }
                    ensure(country);
                } catch (Exception e) {
                    log.log(Level.WARNING, "Country detection failed", e);
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    private static String ipOf(Player player) {
        try {
            InetSocketAddress address = player.getAddress();
            return (address == null || address.getAddress() == null) ? null : address.getAddress().getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }

    void forget(UUID id) {
        online.remove(id);
        players.remove(id);
    }

    String tag(UUID id) {
        String code = id == null ? null : players.get(id);
        String tag = code == null ? null : tags.get(code);
        if (tag == null) {
            tag = tags.get(UNKNOWN);
        }
        return tag == null ? fallbackText : tag;
    }

    private String buildTag(String hash) {
        String head = "<head_texture:" + hash + ">";
        return protectColor ? "<white>" + head + "</white>" : head;
    }

    private void rebuildTag(String code) {
        String hash = hashes.get(code);
        if (hash != null) {
            tags.put(code, buildTag(hash));
        }
    }

    private void rebuildTags() {
        for (String code : hashes.keySet()) {
            rebuildTag(code);
        }
    }

    private void count(UUID id, String country) {
        if (statsEnabled) {
            stats.record(id, country);
        }
    }

    List<String> topLines(String period) {
        int days;
        String label;
        switch (period) {
            case "day", "today" -> {
                days = 1;
                label = "today";
            }
            case "week" -> {
                days = 7;
                label = "last 7 days";
            }
            case "month" -> {
                days = 30;
                label = "last 30 days";
            }
            case "all" -> {
                days = Stats.KEEP_DAYS;
                label = "all time";
            }
            default -> {
                return List.of("Usage: /onlyflags top [day|week|month|all]");
            }
        }
        List<Stats.Entry> entries = stats.top(days);
        int total = 0;
        for (Stats.Entry entry : entries) {
            total += entry.count();
        }
        if (total == 0) {
            return List.of("No statistics for " + label + " yet.");
        }
        List<String> out = new ArrayList<>();
        out.add("Top countries, " + label + " (each player counted once per day, UTC):");
        int shown = Math.min(10, entries.size());
        for (int i = 0; i < shown; i++) {
            Stats.Entry entry = entries.get(i);
            out.add(String.format(Locale.ROOT, "%d. %s - %d (%.0f%%)",
                    i + 1, countryName(entry.code()), entry.count(), 100.0 * entry.count() / total));
        }
        if (entries.size() > shown) {
            out.add("... and " + (entries.size() - shown) + " more");
        }
        out.add("Total: " + total);
        return out;
    }

    private static String countryName(String code) {
        if (UNKNOWN.equals(code)) {
            return "Unknown";
        }
        String name = Locale.of("", code).getDisplayCountry(Locale.ENGLISH);
        return name.isBlank() || name.equals(code) ? code : name + " (" + code + ")";
    }

    private void ensure(String code) {
        if (hashes.containsKey(code)) {
            return;
        }
        Long failedAt = givenUp.get(code);
        if (failedAt != null) {
            if (failedAt == PERMANENT || System.currentTimeMillis() - failedAt < RETRY_FAILED_AFTER_MS) {
                return;
            }
            givenUp.remove(code);
        }
        if (!pending.add(code)) {
            return;
        }
        queue.addLast(code);
        kick();
    }

    private void maintenance() {
        try {
            ensure(UNKNOWN);
            for (String code : new HashSet<>(players.values())) {
                ensure(code);
            }
            saveKnown();
            stats.save();
        } catch (Exception e) {
            log.log(Level.WARNING, "Maintenance task failed", e);
        }
    }

    private synchronized void kick() {
        if (running || stopped) {
            return;
        }
        running = true;
        long delay = Math.max(0, nextAllowedAt - System.currentTimeMillis());
        try {
            worker.schedule(this::processNext, delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            running = false;
        }
    }

    private void processNext() {
        try {
            String code = queue.pollFirst();
            if (code != null) {
                generate(code);
            }
        } catch (Throwable t) {
            log.log(Level.WARNING, "Unexpected error while generating a flag texture", t);
        } finally {
            synchronized (this) {
                running = false;
            }
            if (!queue.isEmpty()) {
                kick();
            }
        }
    }

    private void generate(String code) {
        byte[] png;
        try {
            png = UNKNOWN.equals(code) ? FlagSkin.unknown() : FlagSkin.forCountry(http, code);
        } catch (FileNotFoundException e) {
            giveUp(code, "no flag image exists for " + code, true);
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            retry(code, "could not build the flag image: " + e.getMessage());
            return;
        }

        MineSkinClient.Result result = mineSkin.generate(png, "OnlyFlags-" + code);
        if (result.hash() != null) {
            hashes.put(code, result.hash());
            rebuildTag(code);
            pending.remove(code);
            attempts.remove(code);
            saveCache();
            nextAllowedAt = System.currentTimeMillis() + MIN_GAP_MS;
            log.info("Flag texture ready: " + code);
        } else if (result.retryAfterMs() > 0) {
            queue.addFirst(code);
            nextAllowedAt = System.currentTimeMillis() + result.retryAfterMs();
            log.warning("MineSkin rate limit reached - pausing generation for "
                    + (result.retryAfterMs() / 1000) + "s");
        } else {
            retry(code, result.error());
        }
    }

    private void retry(String code, String reason) {
        int tries = attempts.merge(code, 1, Integer::sum);
        if (tries >= MAX_ATTEMPTS) {
            giveUp(code, reason, false);
            return;
        }
        log.warning("Flag " + code + " failed (" + reason + "), will retry (" + tries + "/" + (MAX_ATTEMPTS - 1) + ")");
        queue.addLast(code);
        nextAllowedAt = System.currentTimeMillis() + RETRY_BACKOFF_MS * tries;
    }

    private void giveUp(String code, String reason, boolean permanent) {
        attempts.remove(code);
        pending.remove(code);
        givenUp.put(code, permanent ? PERMANENT : System.currentTimeMillis());
        log.warning("Could not create the " + code + " flag texture: " + reason
                + (permanent ? " (fallback head is used)" : " (fallback head is used, trying again in 30 minutes)"));
    }

    private void loadCache() {
        if (!Files.exists(cacheFile)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(cacheFile);
        } catch (IOException e) {
            log.warning("Could not read cache.properties: " + e.getMessage());
            return;
        }
        for (String key : props.stringPropertyNames()) {
            String value = props.getProperty(key).trim();
            if (HASH.matcher(value).matches()) {
                hashes.put(key.trim().toUpperCase(Locale.ROOT), value);
            }
        }
        rebuildTags();
        log.info("Loaded " + hashes.size() + " cached flag texture(s).");
    }

    private void saveCache() {
        Properties props = new Properties();
        props.putAll(hashes);
        try {
            PropertiesIo.save(cacheFile, props, "OnlyFlags texture cache (country = texture hash). Delete a line to regenerate it.");
        } catch (IOException e) {
            log.warning("Could not write cache.properties: " + e.getMessage());
        }
    }

    void loadKnown() {
        if (!Files.exists(knownFile)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(knownFile);
        } catch (IOException e) {
            log.warning("Could not read players.properties: " + e.getMessage());
            return;
        }
        long cutoff = System.currentTimeMillis() - COUNTRY_PRUNE_MS;
        for (String key : props.stringPropertyNames()) {
            try {
                String[] parts = props.getProperty(key).trim().split(":");
                String code = parts[0].toUpperCase(Locale.ROOT);
                long at = Long.parseLong(parts[1]);
                if (!CODE.matcher(code).matches()) {
                    continue;
                }
                if (at < cutoff) {
                    knownDirty.set(true);
                    continue;
                }
                known.put(UUID.fromString(key.trim()), new Known(code, at));
            } catch (RuntimeException ignored) {
            }
        }
    }

    void saveKnown() {
        if (!remember || !knownDirty.getAndSet(false)) {
            return;
        }
        synchronized (saveLock) {
            long cutoff = System.currentTimeMillis() - COUNTRY_PRUNE_MS;
            known.values().removeIf(entry -> entry.at() < cutoff);
            Properties props = new Properties();
            known.forEach((id, entry) -> props.setProperty(id.toString(), entry.code() + ":" + entry.at()));
            try {
                PropertiesIo.save(knownFile, props, "OnlyFlags remembered countries (uuid = country:timestamp). No IPs stored. Delete to forget everyone.");
            } catch (IOException e) {
                knownDirty.set(true);
                log.warning("Could not write players.properties: " + e.getMessage());
            }
        }
    }

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
