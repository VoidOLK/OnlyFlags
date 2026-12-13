package me.mrvoidx.onlyflags.stats;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.storage.PropertiesIo;

public final class Stats {

    public static final int KEEP_DAYS = 366;

    public record Entry(String code, int count) {
    }

    private final Path file;
    private final Logger log;
    private final Map<Long, Map<String, Integer>> days = new ConcurrentHashMap<>();
    private final Set<UUID> seen = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final Object dayLock = new Object();
    private final Object saveLock = new Object();
    private volatile long seenDay = -1;

    public Stats(Path file, Logger log) {
        this.file = file;
        this.log = log;
    }

    private static long today() {
        return LocalDate.now(ZoneOffset.UTC).toEpochDay();
    }

    public void record(UUID id, String country) {
        long today = today();
        if (today != seenDay) {
            synchronized (dayLock) {
                if (today != seenDay) {
                    seen.clear();
                    seenDay = today;
                }
            }
        }
        if (seen.add(id)) {
            days.computeIfAbsent(today, day -> new ConcurrentHashMap<>()).merge(country, 1, Integer::sum);
            dirty.set(true);
        }
    }

    public int playersToday() {
        return seenDay == today() ? seen.size() : 0;
    }

    public List<Entry> top(int periodDays) {
        long today = today();
        Map<String, Integer> sum = new HashMap<>();
        for (long day = today - periodDays + 1; day <= today; day++) {
            Map<String, Integer> counts = days.get(day);
            if (counts != null) {
                counts.forEach((code, count) -> sum.merge(code, count, Integer::sum));
            }
        }
        List<Entry> entries = new ArrayList<>();
        sum.forEach((code, count) -> entries.add(new Entry(code, count)));
        entries.sort(Comparator.comparingInt(Entry::count).reversed().thenComparing(Entry::code));
        return entries;
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(file);
        } catch (IOException e) {
            log.warning("Could not read stats.properties: " + e.getMessage());
            return;
        }
        long cutoff = today() - KEEP_DAYS;
        for (String key : props.stringPropertyNames()) {
            try {
                int dot = key.indexOf('.');
                long day = LocalDate.parse(key.substring(0, dot)).toEpochDay();
                String code = key.substring(dot + 1).trim().toUpperCase(Locale.ROOT);
                int count = Integer.parseInt(props.getProperty(key).trim());
                if (day < cutoff) {
                    dirty.set(true);
                    continue;
                }
                if (code.length() == 2 && count > 0) {
                    days.computeIfAbsent(day, d -> new ConcurrentHashMap<>()).merge(code, count, Integer::sum);
                }
            } catch (RuntimeException ignored) {
            }
        }
    }

    public void save() {
        if (!dirty.getAndSet(false)) {
            return;
        }
        synchronized (saveLock) {
            long cutoff = today() - KEEP_DAYS;
            days.keySet().removeIf(day -> day < cutoff);
            Properties props = new Properties();
            days.forEach((day, counts) -> {
                String date = LocalDate.ofEpochDay(day).toString();
                counts.forEach((code, count) -> props.setProperty(date + "." + code, Integer.toString(count)));
            });
            try {
                PropertiesIo.save(file, props, "OnlyFlags statistics (date.country = unique players that day, UTC)");
            } catch (IOException e) {
                dirty.set(true);
                log.warning("Could not write stats.properties: " + e.getMessage());
            }
        }
    }
}
