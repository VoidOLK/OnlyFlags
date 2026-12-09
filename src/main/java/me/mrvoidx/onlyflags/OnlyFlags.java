package me.mrvoidx.onlyflags;

import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class OnlyFlags extends JavaPlugin implements Listener {
    static final String USER_AGENT = "OnlyFlags (Minecraft plugin by MrVoidx)";
    private static final String PREFIX = "[OnlyFlags] ";

    private FlagManager manager;
    private FlagExpansion expansion;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        manager = new FlagManager(this);
        manager.start();

        expansion = new FlagExpansion(this, manager);
        if (!expansion.register()) {
            getLogger().warning("PlaceholderAPI refused to register %onlyflags_flag%.");
        }

        getServer().getPluginManager().registerEvents(this, this);

        for (Player player : getServer().getOnlinePlayers()) {
            manager.track(player);
        }

        if (getConfig().getString("mineskin-api-key", "").isBlank()) {
            getLogger().info("No MineSkin API key set - this works, but MineSkin applies strict limits. "
                    + "Free keys: https://account.mineskin.org/keys");
        }
    }

    @Override
    public void onDisable() {
        if (expansion != null) {
            expansion.unregister();
        }
        if (manager != null) {
            manager.shutdown();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        try {
            manager.track(event.getPlayer());
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "Could not track player", e);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        try {
            manager.forget(event.getPlayer().getUniqueId());
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "Could not forget player", e);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("onlyflags.admin")) {
            sender.sendMessage(PREFIX + "You don't have permission to do that.");
            return true;
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "reload" -> {
                    reloadConfig();
                    manager.reload(getConfig());
                    sender.sendMessage(PREFIX + "Config reloaded. Failed flags will be retried now.");
                }
                case "status" -> {
                    for (String line : manager.status()) {
                        sender.sendMessage(PREFIX + line);
                    }
                }
                default -> sender.sendMessage(PREFIX + "Usage: /" + label + " <status|reload>");
            }
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "Command failed", e);
            sender.sendMessage(PREFIX + "Something went wrong - see the console.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("onlyflags.admin")) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            return List.of("status", "reload").stream().filter(s -> s.startsWith(typed)).toList();
        }
        return List.of();
    }
}
