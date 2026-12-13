package me.mrvoidx.onlyflags.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SortedSet;
import java.util.UUID;
import me.mrvoidx.onlyflags.core.FlagService;
import me.mrvoidx.onlyflags.core.Settings;
import me.mrvoidx.onlyflags.country.Countries;
import me.mrvoidx.onlyflags.flag.TextureQueue;
import me.mrvoidx.onlyflags.menu.MenuModel;
import me.mrvoidx.onlyflags.player.Players;
import me.mrvoidx.onlyflags.stats.Period;
import me.mrvoidx.onlyflags.stats.Stats;

final class Reports {

    private Reports() {
    }

    static List<String> status(FlagService service) {
        Settings settings = service.settings();
        TextureQueue queue = service.queue();
        Players players = service.players();
        Stats stats = service.stats();
        List<String> out = new ArrayList<>();

        int ready = service.textures().size();
        out.add("Flags ready: " + ready
                + (ready == 0 ? "" : " (" + String.join(", ", service.textures().codes()) + ")"));
        SortedSet<String> pending = queue.pendingCodes();
        out.add("Generating / queued: " + (pending.isEmpty() ? "none" : String.join(", ", pending)));
        List<TextureQueue.Failure> failures = queue.failures();
        if (!failures.isEmpty()) {
            List<String> failed = new ArrayList<>();
            for (TextureQueue.Failure failure : failures) {
                failed.add(failure.code() + (failure.permanent() ? " (no such flag)" : " (retrying later)"));
            }
            out.add("Failed: " + String.join(", ", failed));
        }
        long wait = queue.waitMillis();
        if (wait > 1_000 && !pending.isEmpty()) {
            out.add("Next MineSkin request in: " + (wait / 1_000) + "s");
        }
        out.add("Statistics: " + (settings.statistics() ? "on" : "off") + ", " + stats.playersToday()
                + " player(s) counted today");
        out.add("Overrides: " + players.overrideCount() + ", hidden flags: " + players.hiddenCount());
        out.add("Players tracked: " + players.tracked()
                + (settings.remember() ? " (remembered: " + players.rememberedCount() + ")" : ""));
        out.add("MineSkin API key: " + (settings.hasApiKey() ? "set" : "not set (strict limits)"));
        return out;
    }

    static List<String> describe(FlagService service, UUID id) {
        Players players = service.players();
        List<String> out = new ArrayList<>();
        String code = players.code(id);
        String forced = players.override(id);
        if (code == null) {
            out.add("Not tracked: the player is offline or still being detected.");
            if (forced != null) {
                out.add("Override saved: " + Countries.display(forced));
            }
        } else {
            out.add("Country: " + Countries.display(code));
            out.add("Source: " + source(players.source(id)));
            out.add("Flag texture: " + texture(service, code));
        }
        out.add("Shown in TAB: " + (players.hidden(id) ? "no (hidden by the player)" : "yes"));
        return out;
    }

    static List<String> top(FlagService service, String periodName) {
        Period period = Period.parse(periodName);
        if (period == null) {
            return List.of("Usage: /onlyflags top [day|week|month|all]");
        }
        List<Stats.Entry> entries = service.stats().top(period.days());
        int total = MenuModel.total(entries);
        if (total == 0) {
            return List.of("No statistics for " + period.label() + " yet.");
        }
        List<MenuModel.Row> rows = MenuModel.rows(entries, 10);
        List<String> out = new ArrayList<>();
        out.add("Top countries, " + period.label() + " (each player counted once per day, UTC):");
        for (MenuModel.Row row : rows) {
            out.add(String.format(Locale.ROOT, "%d. %s - %d (%.0f%%)",
                    row.rank(), Countries.display(row.code()), row.count(), row.percent()));
        }
        if (entries.size() > rows.size()) {
            out.add("... and " + (entries.size() - rows.size()) + " more");
        }
        out.add("Total: " + total);
        return out;
    }

    private static String texture(FlagService service, String code) {
        if (service.textures().has(code)) {
            return "ready";
        }
        if (service.queue().isPending(code)) {
            return "being generated";
        }
        if (service.queue().hasFailed(code)) {
            return "failed (fallback head shown)";
        }
        return "not requested yet";
    }

    private static String source(Players.Source source) {
        if (source == null) {
            return "unknown";
        }
        return switch (source) {
            case OVERRIDE -> "manual override";
            case DETECTED -> "detected from the player's IP";
            case REMEMBERED -> "remembered from an earlier visit";
            case DEFAULT_COUNTRY -> "default-country (could not be detected)";
            case UNDETECTED -> "could not be detected";
        };
    }
}
