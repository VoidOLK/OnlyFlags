package me.mrvoidx.onlyflags.core;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.country.Countries;
import me.mrvoidx.onlyflags.flag.TextureCache;
import me.mrvoidx.onlyflags.flag.TextureQueue;
import me.mrvoidx.onlyflags.net.GeoIp;
import me.mrvoidx.onlyflags.net.MineSkinClient;
import me.mrvoidx.onlyflags.player.Players;
import me.mrvoidx.onlyflags.stats.Stats;
import org.bukkit.entity.Player;

public final class FlagService {

    private static final long MAINTENANCE_MINUTES = 10;

    private final Logger log;
    private final HttpClient http;
    private final Background background;
    private final GeoIp geo;
    private final Players players;
    private final Stats stats;
    private final TextureCache textures;
    private final TextureQueue queue;
    private volatile Settings settings;
    private volatile boolean stopped;
    private ScheduledFuture<?> maintenance;

    public FlagService(Path dir, Logger log, Settings settings, Background background, HttpClient http) {
        this.log = log;
        this.http = http;
        this.background = background;
        this.settings = settings;
        this.geo = new GeoIp(http, log);
        this.players = new Players(dir, log);
        this.stats = new Stats(dir.resolve("stats.properties"), log);
        this.textures = new TextureCache(dir.resolve("cache.properties"), log, settings.protectColor());
        this.queue = new TextureQueue(textures, http, background.jobs(), mineSkin(settings), log);
    }

    public Settings settings() {
        return settings;
    }

    public Players players() {
        return players;
    }

    public Stats stats() {
        return stats;
    }

    public TextureCache textures() {
        return textures;
    }

    public TextureQueue queue() {
        return queue;
    }

    public void start() {
        textures.load();
        stats.load();
        players.load();
        if (settings.remember()) {
            players.loadRemembered();
        }
        seed();
        maintenance = background.jobs().scheduleWithFixedDelay(this::maintain,
                MAINTENANCE_MINUTES, MAINTENANCE_MINUTES, TimeUnit.MINUTES);
    }

    public void reload(Settings updated) {
        settings = updated;
        textures.protectColor(updated.protectColor());
        queue.client(mineSkin(updated));
        if (updated.remember()) {
            players.loadRemembered();
        }
        queue.retryFailed();
        seed();
        for (String code : players.activeCountries()) {
            queue.ensure(code);
        }
    }

    public void shutdown() {
        stopped = true;
        if (maintenance != null) {
            maintenance.cancel(false);
        }
        queue.stop();
        players.saveAll(settings.remember());
        stats.save();
    }

    public void track(Player player) {
        if (stopped) {
            return;
        }
        UUID id = player.getUniqueId();
        String ip = ipOf(player);
        players.markOnline(id);

        String forced = players.override(id);
        if (forced != null) {
            apply(id, forced, Players.Source.OVERRIDE);
            return;
        }

        Players.Known remembered = settings.remember() ? players.remembered(id) : null;
        if (remembered != null && remembered.fresh()) {
            apply(id, remembered.code(), Players.Source.REMEMBERED);
            return;
        }

        try {
            background.lookups().execute(() -> resolve(id, ip, remembered));
        } catch (RejectedExecutionException ignored) {
        }
    }

    public void forget(UUID id) {
        players.leave(id);
    }

    public String tag(UUID id) {
        String code = id == null || players.hidden(id) ? null : players.code(id);
        String tag = code == null ? null : textures.tag(code);
        if (tag == null) {
            tag = textures.tag(Countries.UNKNOWN);
        }
        return tag == null ? settings.fallbackText() : tag;
    }

    public String countryCode(UUID id) {
        if (id == null || players.hidden(id)) {
            return Countries.UNKNOWN;
        }
        String code = players.code(id);
        return code == null ? Countries.UNKNOWN : code;
    }

    public String countryName(UUID id) {
        return Countries.name(countryCode(id));
    }

    public String setOverride(UUID id, String raw) {
        String code = Countries.normalize(raw);
        if (code == null) {
            return null;
        }
        players.putOverride(id, code);
        if (players.isOnline(id)) {
            players.assign(id, code, Players.Source.OVERRIDE);
        }
        queue.ensure(code);
        saveAsync(players::saveOverrides);
        return code;
    }

    public boolean clearOverride(UUID id) {
        boolean removed = players.removeOverride(id);
        if (removed) {
            saveAsync(players::saveOverrides);
        }
        return removed;
    }

    public boolean setHidden(UUID id, boolean hide) {
        boolean changed = players.setHidden(id, hide);
        if (changed) {
            saveAsync(players::saveHidden);
        }
        return changed;
    }

    private MineSkinClient mineSkin(Settings current) {
        return new MineSkinClient(http, current.mineSkinKey(), MineSkinClient.DEFAULT_BASE);
    }

    private void seed() {
        Settings current = settings;
        queue.ensure(Countries.UNKNOWN);
        if (!current.defaultCountry().isEmpty()) {
            queue.ensure(current.defaultCountry());
        }
        int missing = 0;
        for (String code : current.pregenerate()) {
            if (!textures.has(code)) {
                missing++;
            }
            queue.ensure(code);
        }
        if (missing > 0) {
            log.info("Pre-generating " + missing + " flag texture(s) in the background...");
        }
    }

    private void maintain() {
        try {
            queue.ensure(Countries.UNKNOWN);
            for (String code : players.activeCountries()) {
                queue.ensure(code);
            }
            players.saveAll(settings.remember());
            stats.save();
        } catch (Exception e) {
            log.log(Level.WARNING, "Maintenance task failed", e);
        }
    }

    private void apply(UUID id, String code, Players.Source source) {
        players.assign(id, code, source);
        count(id, code);
        queue.ensure(code);
    }

    private void resolve(UUID id, String ip, Players.Known remembered) {
        try {
            Settings current = settings;
            String detected = geo.lookup(ip);
            String country;
            Players.Source source;
            if (detected != null) {
                country = detected;
                source = Players.Source.DETECTED;
                if (current.remember()) {
                    players.remember(id, detected);
                }
            } else if (remembered != null) {
                country = remembered.code();
                source = Players.Source.REMEMBERED;
            } else if (!current.defaultCountry().isEmpty()) {
                country = current.defaultCountry();
                source = Players.Source.DEFAULT_COUNTRY;
            } else {
                country = Countries.UNKNOWN;
                source = Players.Source.UNDETECTED;
            }
            if (players.isOnline(id) && !players.hasOverride(id)) {
                players.assign(id, country, source);
                count(id, country);
            }
            queue.ensure(country);
        } catch (Exception e) {
            log.log(Level.WARNING, "Country detection failed", e);
        }
    }

    private void count(UUID id, String country) {
        if (settings.statistics()) {
            stats.record(id, country);
        }
    }

    private void saveAsync(Runnable save) {
        try {
            background.lookups().execute(save);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private static String ipOf(Player player) {
        try {
            InetSocketAddress address = player.getAddress();
            return (address == null || address.getAddress() == null) ? null : address.getAddress().getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }
}
