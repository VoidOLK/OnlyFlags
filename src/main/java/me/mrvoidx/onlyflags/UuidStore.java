package me.mrvoidx.onlyflags;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

final class UuidStore {

    private final Path file;
    private final Logger log;
    private final String label;
    private final Map<UUID, String> values = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final Object lock = new Object();

    UuidStore(Path file, Logger log, String label) {
        this.file = file;
        this.log = log;
        this.label = label;
    }

    void load() {
        if (!Files.exists(file)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(file);
        } catch (IOException e) {
            log.warning("Could not read " + file.getFileName() + ": " + e.getMessage());
            return;
        }
        for (String key : props.stringPropertyNames()) {
            try {
                String value = props.getProperty(key).trim();
                if (!value.isEmpty()) {
                    values.put(UUID.fromString(key.trim()), value);
                }
            } catch (RuntimeException ignored) {
            }
        }
    }

    String get(UUID id) {
        return id == null ? null : values.get(id);
    }

    boolean contains(UUID id) {
        return id != null && !values.isEmpty() && values.containsKey(id);
    }

    boolean put(UUID id, String value) {
        boolean changed = !value.equals(values.put(id, value));
        if (changed) {
            dirty.set(true);
        }
        return changed;
    }

    boolean remove(UUID id) {
        boolean removed = values.remove(id) != null;
        if (removed) {
            dirty.set(true);
        }
        return removed;
    }

    int size() {
        return values.size();
    }

    void save() {
        if (!dirty.getAndSet(false)) {
            return;
        }
        synchronized (lock) {
            Properties props = new Properties();
            values.forEach((id, value) -> props.setProperty(id.toString(), value));
            try {
                PropertiesIo.save(file, props, "OnlyFlags " + label + " (uuid = value)");
            } catch (IOException e) {
                dirty.set(true);
                log.warning("Could not write " + file.getFileName() + ": " + e.getMessage());
            }
        }
    }
}
