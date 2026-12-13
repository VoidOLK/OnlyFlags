package me.mrvoidx.onlyflags.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.core.FlagService;
import me.mrvoidx.onlyflags.country.Countries;
import me.mrvoidx.onlyflags.menu.Menu;
import me.mrvoidx.onlyflags.stats.Period;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class FlagCommand implements CommandExecutor, TabCompleter {

    public static final String PREFIX = "§6[OnlyFlags] §7";

    private static final String DENIED = "§cYou don't have permission to do that.";

    private final FlagService service;
    private final Menu menu;
    private final Server server;
    private final Logger log;
    private final Runnable reload;

    public FlagCommand(FlagService service, Menu menu, Server server, Logger log, Runnable reload) {
        this.service = service;
        this.menu = menu;
        this.server = server;
        this.log = log;
        this.reload = reload;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (sub.isEmpty()) {
            sub = sender.hasPermission(Permissions.ADMIN) ? "status" : "help";
        }
        try {
            switch (sub) {
                case "status" -> {
                    if (allowed(sender, Permissions.ADMIN)) {
                        sendAll(sender, Reports.status(service));
                    }
                }
                case "top" -> {
                    if (allowed(sender, Permissions.ADMIN)) {
                        sendAll(sender, Reports.top(service, args.length > 1 ? args[1] : "week"));
                    }
                }
                case "reload" -> {
                    if (allowed(sender, Permissions.ADMIN)) {
                        reload.run();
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
            log.log(Level.WARNING, "Command failed", e);
            send(sender, "§cSomething went wrong - see the console.");
        }
        return true;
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
            boolean admin = sender.hasPermission(Permissions.ADMIN);
            if ((sub.equals("top") && admin) || (sub.equals("menu") && sender.hasPermission(Permissions.MENU))) {
                return List.of("day", "week", "month", "all").stream().filter(s -> s.startsWith(typed)).toList();
            }
            if (admin && (sub.equals("lookup") || sub.equals("set") || sub.equals("reset"))) {
                List<String> names = new ArrayList<>();
                for (Player player : server.getOnlinePlayers()) {
                    if (player.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                        names.add(player.getName());
                    }
                }
                return names;
            }
        }
        return List.of();
    }

    private void lookup(CommandSender sender, String[] args) {
        if (!allowed(sender, Permissions.ADMIN)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /onlyflags lookup <player|uuid>");
            return;
        }
        UUID id = target(sender, args[1]);
        if (id != null) {
            send(sender, "§f" + args[1] + "§7:");
            sendAll(sender, Reports.describe(service, id));
        }
    }

    private void set(CommandSender sender, String[] args) {
        if (!allowed(sender, Permissions.ADMIN)) {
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
        String code = service.setOverride(id, args[2]);
        if (code == null) {
            send(sender, "§c'" + args[2] + "' is not a valid two-letter country code (for example PL, DE, US).");
            return;
        }
        send(sender, args[1] + " now shows " + Countries.display(code)
                + ". Undo it with /onlyflags reset " + args[1] + ".");
    }

    private void reset(CommandSender sender, String[] args) {
        if (!allowed(sender, Permissions.ADMIN)) {
            return;
        }
        if (args.length < 2) {
            send(sender, "Usage: /onlyflags reset <player|uuid>");
            return;
        }
        UUID id = target(sender, args[1]);
        if (id != null) {
            send(sender, service.clearOverride(id)
                    ? "Override removed. Their country is detected again the next time they join."
                    : "That player has no override.");
        }
    }

    private void menu(CommandSender sender, String[] args) {
        if (!allowed(sender, Permissions.MENU)) {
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
            if (menu == null) {
                throw new IllegalStateException("menu unavailable");
            }
            menu.open(player, period);
        } catch (Exception | LinkageError e) {
            log.log(Level.WARNING, "Could not open the menu", e);
            send(sender, "§cThe menu is not available on this server version.");
        }
    }

    private void hide(CommandSender sender, boolean hide) {
        if (!allowed(sender, Permissions.HIDE)) {
            return;
        }
        if (!(sender instanceof Player player)) {
            send(sender, "Only players can use this.");
            return;
        }
        boolean changed = service.setHidden(player.getUniqueId(), hide);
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
        if (sender.hasPermission(Permissions.ADMIN)) {
            names.addAll(List.of("status", "top", "lookup", "set", "reset", "reload"));
        }
        if (sender.hasPermission(Permissions.MENU)) {
            names.add("menu");
        }
        if (sender.hasPermission(Permissions.HIDE)) {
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
        Player player = server.getPlayerExact(arg);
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
}
