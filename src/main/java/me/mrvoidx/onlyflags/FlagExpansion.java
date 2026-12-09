package me.mrvoidx.onlyflags;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class FlagExpansion extends PlaceholderExpansion {
    private final String version;
    private final FlagManager manager;

    FlagExpansion(OnlyFlags plugin, FlagManager manager) {
        this.version = readVersion(plugin);
        this.manager = manager;
    }

    private static String readVersion(OnlyFlags plugin) {
        try (InputStream in = plugin.getResource("plugin.yml")) {
            if (in != null) {
                for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\r?\n")) {
                    if (line.startsWith("version:")) {
                        return line.substring("version:".length()).trim().replace("'", "").replace("\"", "");
                    }
                }
            }
        } catch (IOException ignored) {
        }
        return "unknown";
    }

    @Override
    public String getIdentifier() {
        return "onlyflags";
    }

    @Override
    public String getAuthor() {
        return "MrVoidx";
    }

    @Override
    public String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (!params.equalsIgnoreCase("flag")) {
            return null;
        }
        try {
            return manager.tag(player == null ? null : player.getUniqueId());
        } catch (Exception e) {
            return "";
        }
    }
}
