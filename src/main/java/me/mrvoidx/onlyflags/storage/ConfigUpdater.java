package me.mrvoidx.onlyflags.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ConfigUpdater {

    private static final Pattern KEY = Pattern.compile("^([A-Za-z0-9_-]+):.*$");

    private ConfigUpdater() {
    }

    public static boolean update(Path file, String template, Logger log) {
        try {
            if (!Files.exists(file)) {
                return false;
            }
            Map<String, List<String>> current = blocks(Files.readString(file));
            if (current.keySet().containsAll(blocks(template).keySet())) {
                return false;
            }
            Files.copy(file, file.resolveSibling("config.old.yml"), StandardCopyOption.REPLACE_EXISTING);
            PropertiesIo.replaceText(file, merge(template, current));
            log.info("config.yml was updated with new options. Your values were kept; the previous file is saved as config.old.yml.");
            return true;
        } catch (IOException | RuntimeException e) {
            log.warning("Could not update config.yml: " + e.getMessage());
            return false;
        }
    }

    static Map<String, List<String>> blocks(String text) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        List<String> current = null;
        for (String line : text.split("\r?\n", -1)) {
            Matcher matcher = KEY.matcher(line);
            if (matcher.matches()) {
                current = new ArrayList<>();
                current.add(line);
                out.put(matcher.group(1), current);
            } else if (current != null && continues(line)) {
                current.add(line);
            } else {
                current = null;
            }
        }
        return out;
    }

    static String merge(String template, Map<String, List<String>> current) {
        List<String> out = new ArrayList<>();
        boolean replacing = false;
        for (String line : template.split("\r?\n", -1)) {
            Matcher matcher = KEY.matcher(line);
            if (matcher.matches()) {
                List<String> kept = current.get(matcher.group(1));
                replacing = kept != null;
                if (replacing) {
                    out.addAll(kept);
                    continue;
                }
            } else if (replacing && continues(line)) {
                continue;
            } else {
                replacing = false;
            }
            out.add(line);
        }
        return String.join("\n", out).stripTrailing() + "\n";
    }

    private static boolean continues(String line) {
        return !line.isBlank()
                && !line.stripLeading().startsWith("#")
                && (Character.isWhitespace(line.charAt(0)) || line.startsWith("-"));
    }
}
