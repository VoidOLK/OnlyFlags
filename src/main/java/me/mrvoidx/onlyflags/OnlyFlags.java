package me.mrvoidx.onlyflags;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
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

    private static final String PREFIX = "§6[OnlyFlags] §7";
    private static final String ADMIN = "onlyflags.admin";
    private static final String MENU = "onlyflags.menu";
    private static final String HIDE = "onlyflags.hide";
    private static final String UPDATE = "onlyflags.update";
    private static final String DENIED = "§cYou don't have permission to do that.";

    private FlagManager manager;
    private FlagExpansion expansion;
    private UpdateChecker updateChecker;
    private String version;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        refreshConfig();

        manager = new FlagManager(this);
        manager.start();

        expansion = new FlagExpansion(this, manager);
        if (!expansion.register()) {
            getLogger().warning("PlaceholderAPI refused to register the OnlyFlags placeholders.");
        }

        getServer().getPluginManager().registerEvents(this, this);
        try {
            getServer().getPluginManager().registerEvents(new MenuListener(manager, getLogger()), this);
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.WARNING, "The top-countries menu is not available on this server version", e);
        }

        for (Player player : getServer().getOnlinePlayers()) {
            manager.track(player);
        }

        applyUpdateChecker();

        if (getConfig().getString("mineskin-api-key", "").isBlank()) {
            getLogger().info("No MineSkin API key set - this works, but MineSkin applies strict limits. "
                    + "Free keys: https://account.mineskin.org/keys");
        }
    }

    @Override
    public void onDisable() {
        if (updateChecker != null) {
            updateChecker.stop();
        }
        if (expansion != null) {
            expansion.unregister();
        }
        if (manager != null) {
            manager.shutdown();
        }
    }

    String version() {
        if (version == null) {
            version = readVersion();
        }
        return version;
    }

    private String readVersion() {
        try (InputStream in = getResource("plugin.yml")) {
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

    private void refreshConfig() {
        try (InputStream template = getResource("config.yml")) {
            if (template == null) {
                return;
            }
            String text = new String(template.readAllBytes(), StandardCharsets.UTF_8);
            if (ConfigUpdater.update(getDataFolder().toPath().resolve("config.yml"), text, getLogger())) {
                reloadConfig();
            }
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Could not check config.yml for new options", e);
        }
    }

    private void applyUpdateChecker() {
        boolean enabled = !"false".equalsIgnoreCase(getConfig().getString("update-checker", "true"));
        if (enabled && updateChecker == null) {
            updateChecker = new UpdateChecker(version(), UpdateChecker.DEFAULT_BASE, getLogger());
            updateChecker.start();
        } else if (!enabled && updateChecker != null) {
            updateChecker.stop();
            updateChecker = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        try {
            manager.track(player);
            UpdateChecker checker = updateChecker;
            String latest = checker == null ? null : checker.latest();
            if (latest != null && player.hasPermission(UPDATE)) {
                player.sendMessage(PREFIX + "A new version is available: §a" + latest
                        + " §7(you have " + version() + "). §f" + UpdateChecker.PAGE);
            }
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
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.isEmpty()) {
            sub = sender.hasPermission(ADMIN) ? "status" : "help";
        }
        try {
            switch (sub) {
                case "status" -> {
                    if (allowed(sender, ADMIN)) {
                        sendAll(sender, manager.status());
                    }
                }
                case "top" -> {
                    if (allowed(sender, ADMIN)) {
                        sendAll(sender, manager.topLines(args.length > 1 ? args[1] : "week"));
                    }
                }
                case "reload" -> {
                    if (allowed(sender, ADMIN)) {
                        reloadConfig();
                        manager.reload(getConfig());
                        applyUpdateChecker();
                        send(sender, "Config reloaded. Failed flags will be retried now.");
                    }
                }
                case "lookup" -> lookup(sender, args);
                case "set" -> set(sender, args);
                case "reset" -> reset(sender, args);
                case "menu" -> menu(sender, args);
                case "hide" -> hide(sender, true);
                case "show" -> hide(sender, false);
                default -> help(sender, label);
            }
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "Command failed", e);
            send(sender, "§cSomething went wrong - see the console.");
        }
        return true;
    }

    private void lookup(CommandSender sender, String[] args) {
        if (!allowed(sender, ADMIN)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /onlyflags lookup <player|uuid>");
            return;
        }
        UUID id = target(sender, args[1]);
        if (id != null) {
            send(sender, "§f" + args[1] + "§7:");
            sendAll(sender, manager.describe(id));
        }
    }

    private void set(CommandSender sender, String[] args) {
        if (!allowed(sender, ADMIN)) {
            return;
        }
        if (args.length < 3) {
            send(sender, "Usage: /onlyflags set <player|uuid> <country code>");
            return;
        }
        UUID id = target(sender, args[1]);
        if (id == null) {
            return;
        }
        String code = manager.setOverride(id, args[2]);
        if (code == null) {
            send(sender, "§c'" + args[2] + "' is not a valid two-letter country code (for example PL, DE, US).");
            return;
        }
        send(sender, args[1] + " now shows " + Countries.display(code)
                + ". Undo it with /onlyflags reset " + args[1] + ".");
    }

    private void reset(CommandSender sender, String[] args) {
        if (!allowed(sender, ADMIN)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /onlyflags reset <player|uuid>");
            return;
        }
        UUID id = target(sender, args[1]);
        if (id != null) {
            send(sender, manager.clearOverride(id)
                    ? "Override removed. Their country is detected again the next time they join."
                    : "That player has no override.");
        }
    }

    private void menu(CommandSender sender, String[] args) {
        if (!allowed(sender, MENU)) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "Only players can open the menu.");
            return;
        }
        Period period = args.length > 1 ? Period.parse(args[1]) : Period.WEEK;
        if (period == null) {
            send(sender, "Usage: /onlyflags menu [day|week|month|all]");
            return;
        }
        try {
            Menu.open(player, manager, period);
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.WARNING, "Could not open the menu", e);
            send(sender, "§cThe menu is not available on this server version.");
        }
    }

    private void hide(CommandSender sender, boolean hide) {
        if (!allowed(sender, HIDE)) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "Only players can use this.");
            return;
        }
        boolean changed = manager.setHidden(player.getUniqueId(), hide);
        if (hide) {
            send(sender, changed ? "Your flag is now hidden. Use /onlyflags show to bring it back."
                    : "Your flag is already hidden.");
        } else {
            send(sender, changed ? "Your flag is visible again." : "Your flag is already visible.");
        }
    }

    private void help(CommandSender sender, String label) {
        List<String> names = subcommands(sender);
        if (names.isEmpty()) {
            send(sender, DENIED);
        } else {
            send(sender, "Usage: /" + label + " <" + String.join("|", names) + ">");
        }
    }

    private static List<String> subcommands(CommandSender sender) {
        List<String> names = new ArrayList<>();
        if (sender.hasPermission(ADMIN)) {
            names.addAll(List.of("status", "top", "lookup", "set", "reset", "reload"));
        }
        if (sender.hasPermission(MENU)) {
            names.add("menu");
        }
        if (sender.hasPermission(HIDE)) {
            names.add("hide");
            names.add("show");
        }
        return names;
    }

    private UUID target(CommandSender sender, String arg) {
        if (arg.length() == 36) {
            try {
                return UUID.fromString(arg);
            } catch (IllegalArgumentException ignored) {
            }
        }
        Player player = getServer().getPlayerExact(arg);
        if (player == null) {
            send(sender, "§cPlayer '" + arg + "' is not online. Use their UUID for offline players.");
            return null;
        }
        return player.getUniqueId();
    }

    private static boolean allowed(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        send(sender, DENIED);
        return false;
    }

    private static void send(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + message);
    }

    private static void sendAll(CommandSender sender, List<String> lines) {
        for (String line : lines) {
            send(sender, line);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            return subcommands(sender).stream().filter(s -> s.startsWith(typed)).sorted().toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            String typed = args[1].toLowerCase(Locale.ROOT);
            boolean admin = sender.hasPermission(ADMIN);
            if ((sub.equals("top") && admin) || (sub.equals("menu") && sender.hasPermission(MENU))) {
                return List.of("day", "week", "month", "all").stream().filter(s -> s.startsWith(typed)).toList();
            }
            if (admin && (sub.equals("lookup") || sub.equals("set") || sub.equals("reset"))) {
                List<String> names = new ArrayList<>();
                for (Player player : getServer().getOnlinePlayers()) {
                    if (player.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                        names.add(player.getName());
                    }
                }
                return names;
            }
        }
        return List.of();
    }
}
