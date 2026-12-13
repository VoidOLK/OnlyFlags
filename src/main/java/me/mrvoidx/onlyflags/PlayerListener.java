package me.mrvoidx.onlyflags;

import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.command.FlagCommand;
import me.mrvoidx.onlyflags.command.Permissions;
import me.mrvoidx.onlyflags.core.FlagService;
import me.mrvoidx.onlyflags.net.UpdateChecker;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerListener implements Listener {

    private final FlagService service;
    private final Supplier<String> newerVersion;
    private final String version;
    private final Logger log;

    public PlayerListener(FlagService service, Supplier<String> newerVersion, String version, Logger log) {
        this.service = service;
        this.newerVersion = newerVersion;
        this.version = version;
        this.log = log;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        try {
            service.track(player);
            String newer = newerVersion.get();
            if (newer != null && player.hasPermission(Permissions.UPDATE)) {
                player.sendMessage(FlagCommand.PREFIX + "A new version is available: §a" + newer
                        + " §7(you have " + version + "). §f" + UpdateChecker.PAGE);
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not track player", e);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        try {
            service.forget(event.getPlayer().getUniqueId());
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not forget player", e);
        }
    }
}
