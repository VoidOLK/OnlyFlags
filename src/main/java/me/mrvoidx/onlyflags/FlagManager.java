package me.mrvoidx.onlyflags;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
    private static final String RENDER_KEY = "_render";

    private record Known(String code, long at) {
    }

    enum Source {
        OVERRIDE, DETECTED, REMEMBERED, DEFAULT_COUNTRY, UNDETECTED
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
    private final UuidStore overrides;
    private final UuidStore hidden;
    private final Map<UUID, Source> sources = new ConcurrentHashMap<>();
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
        this.overrides = new UuidStore(dir.resolve("overrides.properties"), log, "country overrides");
        this.hidden = new UuidStore(dir.resolve("hidden.properties"), log, "players who hid their flag");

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
        overrides.load();
        hidden.load();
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
        out.add("Overrides: " + overrides.size() + ", hidden flags: " + hidden.size());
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
        overrides.save();
        hidden.save();
    }

    void track(Player player) {
        if (stopped) {
            return;
        }
        UUID id = player.getUniqueId();
        String ip = ipOf(player);
        online.add(id);

        String forced = overrides.get(id);
        if (forced != null) {
            assign(id, forced, Source.OVERRIDE);
            count(id, forced);
            ensure(forced);
            return;
        }

        Known remembered = remember ? known.get(id) : null;
        if (remembered != null && System.currentTimeMillis() - remembered.at() < COUNTRY_TTL_MS) {
            assign(id, remembered.code(), Source.REMEMBERED);
            count(id, remembered.code());
            ensure(remembered.code());
            return;
        }

        try {
            io.execute(() -> {
                try {
                    String detected = geo.lookup(ip);
                    String country;
                    Source source;
                    if (detected != null) {
                        country = detected;
                        source = Source.DETECTED;
                        if (remember) {
                            known.put(id, new Known(detected, System.currentTimeMillis()));
                            knownDirty.set(true);
                        }
                    } else if (remembered != null) {
                        country = remembered.code();
                        source = Source.REMEMBERED;
                    } else if (!defaultCountry.isEmpty()) {
                        country = defaultCountry;
                        source = Source.DEFAULT_COUNTRY;
                    } else {
                        country = UNKNOWN;
                        source = Source.UNDETECTED;
                    }
                    if (online.contains(id) && !overrides.contains(id)) {
                        assign(id, country, source);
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
        sources.remove(id);
    }

    private void assign(UUID id, String code, Source source) {
        players.put(id, code);
        sources.put(id, source);
    }

    String tag(UUID id) {
        String code = id == null || hidden.contains(id) ? null : players.get(id);
        String tag = code == null ? null : tags.get(code);
        if (tag == null) {
            tag = tags.get(UNKNOWN);
        }
        return tag == null ? fallbackText : tag;
    }

    String countryCode(UUID id) {
        if (id == null || hidden.contains(id)) {
            return UNKNOWN;
        }
        String code = players.get(id);
        return code == null ? UNKNOWN : code;
    }

    String countryName(UUID id) {
        return Countries.name(countryCode(id));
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

    List<Stats.Entry> statsFor(Period period) {
        return stats.top(period.days);
    }

    String textureHash(String code) {
        return hashes.get(code);
    }

    List<String> topLines(String periodName) {
        Period period = Period.parse(periodName);
        if (period == null) {
            return List.of("Usage: /onlyflags top [day|week|month|all]");
        }
        List<Stats.Entry> entries = statsFor(period);
        int total = MenuModel.total(entries);
        if (total == 0) {
            return List.of("No statistics for " + period.label + " yet.");
        }
        List<MenuModel.Row> rows = MenuModel.rows(entries, 10);
        List<String> out = new ArrayList<>();
        out.add("Top countries, " + period.label + " (each player counted once per day, UTC):");
        for (MenuModel.Row row : rows) {
            out.add(String.format(Locale.ROOT, "%d. %s - %d (%.0f%%)",
                    row.rank(), Countries.display(row.code()), row.count(), row.percent()));
        }
        if (entries.size() > rows.size()) {
            out.add("... and " + (entries.size() - rows.size()) + " more");
        }
        out.add("Total: " + total);
        return out;
    }

    String setOverride(UUID id, String raw) {
        String code = Countries.normalize(raw);
        if (code == null) {
            return null;
        }
        overrides.put(id, code);
        if (online.contains(id)) {
            assign(id, code, Source.OVERRIDE);
        }
        ensure(code);
        saveAsync(overrides);
        return code;
    }

    boolean clearOverride(UUID id) {
        boolean removed = overrides.remove(id);
        if (removed) {
            saveAsync(overrides);
        }
        return removed;
    }

    String overrideOf(UUID id) {
        return overrides.get(id);
    }

    boolean setHidden(UUID id, boolean hide) {
        boolean changed = hide ? hidden.put(id, "1") : hidden.remove(id);
        if (changed) {
            saveAsync(hidden);
        }
        return changed;
    }

    boolean isHidden(UUID id) {
        return hidden.contains(id);
    }

    List<String> describe(UUID id) {
        List<String> out = new ArrayList<>();
        String code = players.get(id);
        String forced = overrides.get(id);
        if (code == null) {
            out.add("Not tracked: the player is offline or still being detected.");
            if (forced != null) {
                out.add("Override saved: " + Countries.display(forced));
            }
        } else {
            out.add("Country: " + Countries.display(code));
            out.add("Source: " + sourceLabel(sources.get(id)));
            out.add("Flag texture: " + textureState(code));
        }
        out.add("Shown in TAB: " + (hidden.contains(id) ? "no (hidden by the player)" : "yes"));
        return out;
    }

    private String textureState(String code) {
        if (hashes.containsKey(code)) {
            return "ready";
        }
        if (pending.contains(code)) {
            return "being generated";
        }
        if (givenUp.containsKey(code)) {
            return "failed (fallback head shown)";
        }
        return "not requested yet";
    }

    private static String sourceLabel(Source source) {
        if (source == null) {
            return "unknown";
        }
        return switch (source) {
            case OVERRIDE -> "manual override";
            case DETECTED -> "detected from the player's IP";
            case REMEMBERED -> "remembered from an earlier visit";
            case DEFAULT_COUNTRY -> "default-country (could not be detected)";
            case UNDETECTED -> "could not be detected";
        };
    }

    private void saveAsync(UuidStore store) {
        try {
            io.execute(store::save);
        } catch (RejectedExecutionException ignored) {
        }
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
            overrides.save();
            hidden.save();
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
        String version = props.getProperty(RENDER_KEY, "1").trim();
        boolean migrated = false;
        if (!version.equals(String.valueOf(FlagSkin.RENDER_VERSION))) {
            try {
                Files.copy(cacheFile, cacheFile.resolveSibling("cache.v" + version + ".properties"),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                log.warning("Could not back up the flag cache: " + e.getMessage());
            }
            props = classicBackup();
            migrated = true;
        }
        for (String key : props.stringPropertyNames()) {
            String value = props.getProperty(key).trim();
            if (HASH.matcher(value).matches()) {
                hashes.put(key.trim().toUpperCase(Locale.ROOT), value);
            }
        }
        rebuildTags();
        if (migrated) {
            log.info("The flag cache came from a different rendering. " + hashes.size()
                    + " classic flag texture(s) were restored; missing ones are generated as needed.");
            if (!hashes.isEmpty()) {
                saveCache();
            }
            return;
        }
        log.info("Loaded " + hashes.size() + " cached flag texture(s).");
    }

    private Properties classicBackup() {
        Path backup = cacheFile.resolveSibling("cache.old.properties");
        if (Files.exists(backup)) {
            try {
                Properties old = PropertiesIo.load(backup);
                if (old.getProperty(RENDER_KEY, "1").trim().equals(String.valueOf(FlagSkin.RENDER_VERSION))) {
                    return old;
                }
            } catch (IOException e) {
                log.warning("Could not read cache.old.properties: " + e.getMessage());
            }
        }
        return new Properties();
    }

    private void saveCache() {
        Properties props = new Properties();
        props.putAll(hashes);
        props.setProperty(RENDER_KEY, String.valueOf(FlagSkin.RENDER_VERSION));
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
