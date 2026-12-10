package me.mrvoidx.onlyflags;

import java.util.Locale;
import java.util.UUID;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

final class FlagExpansion extends PlaceholderExpansion {
    private final String version;
    private final FlagManager manager;

    FlagExpansion(OnlyFlags plugin, FlagManager manager) {
        this.version = plugin.version();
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
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        try {
            UUID id = player == null ? null : player.getUniqueId();
            return switch (params.toLowerCase(Locale.ROOT)) {
                case "flag" -> manager.tag(id);
                case "country" -> manager.countryName(id);
                case "code" -> manager.countryCode(id);
                default -> null;
            };
        } catch (Exception e) {
            return "";
        }
    }
}
