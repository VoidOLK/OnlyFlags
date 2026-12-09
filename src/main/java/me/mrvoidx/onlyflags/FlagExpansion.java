package me.mrvoidx.onlyflags;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class FlagExpansion extends PlaceholderExpansion {
    private final OnlyFlags plugin;
    private final FlagManager manager;

    FlagExpansion(OnlyFlags plugin, FlagManager manager) {
        this.plugin = plugin;
        this.manager = manager;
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
        return plugin.getDescription().getVersion();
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
