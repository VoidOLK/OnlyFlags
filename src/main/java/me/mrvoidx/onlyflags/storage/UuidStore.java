package me.mrvoidx.onlyflags.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

public final class UuidStore {

    private final Path file;
    private final Logger log;
    private final String label;
    private final Map<UUID, String> values = new ConcurrentHashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final Object lock = new Object();

    public UuidStore(Path file, Logger log, String label) {
        this.file = file;
        this.log = log;
        this.label = label;
    }

    public void load() {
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

    public String get(UUID id) {
        return id == null ? null : values.get(id);
    }

    public boolean contains(UUID id) {
        return id != null && !values.isEmpty() && values.containsKey(id);
    }

    public boolean put(UUID id, String value) {
        boolean changed = !value.equals(values.put(id, value));
        if (changed) {
            dirty.set(true);
        }
        return changed;
    }

    public boolean remove(UUID id) {
        boolean removed = values.remove(id) != null;
        if (removed) {
            dirty.set(true);
        }
        return removed;
    }

    public int size() {
        return values.size();
    }

    public void save() {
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
