package me.mrvoidx.onlyflags.flag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import me.mrvoidx.onlyflags.storage.PropertiesIo;

public final class TextureCache {

    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{32,64}");
    private static final String RENDER_KEY = "_render";

    private final Path file;
    private final Logger log;
    private final Map<String, String> hashes = new ConcurrentHashMap<>();
    private final Map<String, String> tags = new ConcurrentHashMap<>();
    private volatile boolean protectColor;

    public TextureCache(Path file, Logger log, boolean protectColor) {
        this.file = file;
        this.log = log;
        this.protectColor = protectColor;
    }

    public void protectColor(boolean protect) {
        if (protectColor != protect) {
            protectColor = protect;
            hashes.forEach((code, hash) -> tags.put(code, tagFor(hash)));
        }
    }

    public boolean has(String code) {
        return hashes.containsKey(code);
    }

    public String hash(String code) {
        return hashes.get(code);
    }

    public String tag(String code) {
        return tags.get(code);
    }

    public int size() {
        return hashes.size();
    }

    public SortedSet<String> codes() {
        return new TreeSet<>(hashes.keySet());
    }

    public void put(String code, String hash) {
        hashes.put(code, hash);
        tags.put(code, tagFor(hash));
        save();
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        Properties props;
        try {
            props = PropertiesIo.load(file);
        } catch (IOException e) {
            log.warning("Could not read cache.properties: " + e.getMessage());
            return;
        }
        String version = props.getProperty(RENDER_KEY, "1").trim();
        boolean migrated = !version.equals(String.valueOf(FlagSkin.RENDER_VERSION));
        if (migrated) {
            try {
                Files.copy(file, file.resolveSibling("cache.v" + version + ".properties"),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                log.warning("Could not back up the flag cache: " + e.getMessage());
            }
            props = classicBackup();
        }
        for (String key : props.stringPropertyNames()) {
            String value = props.getProperty(key).trim();
            if (HASH.matcher(value).matches()) {
                String code = key.trim().toUpperCase(Locale.ROOT);
                hashes.put(code, value);
                tags.put(code, tagFor(value));
            }
        }
        if (migrated) {
            log.info("The flag cache came from a different rendering. " + hashes.size()
                    + " classic flag texture(s) were restored; missing ones are generated as needed.");
            if (!hashes.isEmpty()) {
                save();
            }
            return;
        }
        log.info("Loaded " + hashes.size() + " cached flag texture(s).");
    }

    private String tagFor(String hash) {
        String head = "<head_texture:" + hash + ">";
        return protectColor ? "<white>" + head + "</white>" : head;
    }

    private Properties classicBackup() {
        Path backup = file.resolveSibling("cache.old.properties");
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

    private void save() {
        Properties props = new Properties();
        props.putAll(hashes);
        props.setProperty(RENDER_KEY, String.valueOf(FlagSkin.RENDER_VERSION));
        try {
            PropertiesIo.save(file, props, "OnlyFlags texture cache (country = texture hash). Delete a line to regenerate it.");
        } catch (IOException e) {
            log.warning("Could not write cache.properties: " + e.getMessage());
        }
    }
}
