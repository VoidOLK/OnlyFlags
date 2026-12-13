package me.mrvoidx.onlyflags.papi;

import java.util.Locale;
import java.util.UUID;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.mrvoidx.onlyflags.core.FlagService;
import org.bukkit.OfflinePlayer;

public final class FlagExpansion extends PlaceholderExpansion {

    private final String version;
    private final FlagService service;

    public FlagExpansion(String version, FlagService service) {
        this.version = version;
        this.service = service;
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
                case "flag" -> service.tag(id);
                case "country" -> service.countryName(id);
                case "code" -> service.countryCode(id);
                default -> null;
            };
        } catch (Exception e) {
            return "";
        }
    }
}
