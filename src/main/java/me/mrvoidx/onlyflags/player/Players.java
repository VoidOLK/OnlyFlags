package me.mrvoidx.onlyflags.player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import me.mrvoidx.onlyflags.storage.PropertiesIo;
import me.mrvoidx.onlyflags.storage.UuidStore;

public final class Players {

    public enum Source {
        OVERRIDE, DETECTED, REMEMBERED, DEFAULT_COUNTRY, UNDETECTED
    }

    public record Known(String code, long at) {

        public boolean fresh() {
            return System.currentTimeMillis() - at < TTL_MS;
        }
    }

    private static final long TTL_MS = TimeUnit.DAYS.toMillis(7);
    private static final long PRUNE_MS = TimeUnit.DAYS.toMillis(90);
    private static final Pattern CODE = Pattern.compile("[A-Z]{2}");

    private final Path rememberedFile;
    private final Logger log;
    private final UuidStore overrides;
    private final UuidStore hidden;
    private final Map<UUID, String> codes = new ConcurrentHashMap<>();
    private final Map<UUID, Source> sources = new ConcurrentHashMap<>();
    private final Set<UUID> online = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Known> remembered = new ConcurrentHashMap<>();
    private final AtomicBoolean rememberedDirty = new AtomicBoolean();
    private final Object rememberedLock = new Object();
    private volatile boolean rememberedLoaded;

    public Players(Path dir, Logger log) {
        this.log = log;
        this.rememberedFile = dir.resolve("players.properties");
        this.overrides = new UuidStore(dir.resolve("overrides.properties"), log, "country overrides");
        this.hidden = new UuidStore(dir.resolve("hidden.properties"), log, "players who hid their flag");
    }

    public void load() {
        overrides.load();
        hidden.load();
    }

    public void saveAll(boolean includeRemembered) {
        overrides.save();
        hidden.save();
        if (includeRemembered) {
            saveRemembered();
        }
    }

    public void markOnline(UUID id) {
        online.add(id);
    }

    public boolean isOnline(UUID id) {
        return online.contains(id);
    }

    public void leave(UUID id) {
        online.remove(id);
        codes.remove(id);
        sources.remove(id);
    }

    public void assign(UUID id, String code, Source source) {
        codes.put(id, code);
        sources.put(id, source);
    }

    public String code(UUID id) {
        return codes.get(id);
    }

    public Source source(UUID id) {
        return sources.get(id);
    }

    public int tracked() {
        return codes.size();
    }

    public Set<String> activeCountries() {
        return new HashSet<>(codes.values());
    }

    public String override(UUID id) {
        return overrides.get(id);
    }

    public boolean hasOverride(UUID id) {
        return overrides.contains(id);
    }

    public boolean putOverride(UUID id, String code) {
        return overrides.put(id, code);
    }

    public boolean removeOverride(UUID id) {
        return overrides.remove(id);
    }

    public int overrideCount() {
        return overrides.size();
    }

    public void saveOverrides() {
        overrides.save();
    }

    public boolean hidden(UUID id) {
        return hidden.contains(id);
    }

    public boolean setHidden(UUID id, boolean hide) {
        return hide ? hidden.put(id, "1") : hidden.remove(id);
    }

    public int hiddenCount() {
        return hidden.size();
    }

    public void saveHidden() {
        hidden.save();
    }

    public Known remembered(UUID id) {
        return remembered.get(id);
    }

    public void remember(UUID id, String code) {
        remembered.put(id, new Known(code, System.currentTimeMillis()));
        rememberedDirty.set(true);
    }

    public int rememberedCount() {
        return remembered.size();
    }

    public void loadRemembered() {
        if (rememberedLoaded) {
            return;
        }
        rememberedLoaded = true;
        if (!Files.exists(rememberedFile)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(rememberedFile);
        } catch (IOException e) {
            log.warning("Could not read players.properties: " + e.getMessage());
            return;
        }
        long cutoff = System.currentTimeMillis() - PRUNE_MS;
        for (String key : props.stringPropertyNames()) {
            try {
                String[] parts = props.getProperty(key).trim().split(":");
                String code = parts[0].toUpperCase(Locale.ROOT);
                long at = Long.parseLong(parts[1]);
                if (!CODE.matcher(code).matches()) {
                    continue;
                }
                if (at < cutoff) {
                    rememberedDirty.set(true);
                    continue;
                }
                remembered.put(UUID.fromString(key.trim()), new Known(code, at));
            } catch (RuntimeException ignored) {
            }
        }
    }

    public void saveRemembered() {
        if (!rememberedDirty.getAndSet(false)) {
            return;
        }
        synchronized (rememberedLock) {
            long cutoff = System.currentTimeMillis() - PRUNE_MS;
            remembered.values().removeIf(entry -> entry.at() < cutoff);
            Properties props = new Properties();
            remembered.forEach((id, entry) -> props.setProperty(id.toString(), entry.code() + ":" + entry.at()));
            try {
                PropertiesIo.save(rememberedFile, props,
                        "OnlyFlags remembered countries (uuid = country:timestamp). No IPs stored. Delete to forget everyone.");
            } catch (IOException e) {
                rememberedDirty.set(true);
                log.warning("Could not write players.properties: " + e.getMessage());
            }
        }
    }
}
