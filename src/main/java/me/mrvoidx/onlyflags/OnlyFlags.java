package me.mrvoidx.onlyflags;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import me.mrvoidx.onlyflags.command.FlagCommand;
import me.mrvoidx.onlyflags.core.Background;
import me.mrvoidx.onlyflags.core.FlagService;
import me.mrvoidx.onlyflags.core.Settings;
import me.mrvoidx.onlyflags.menu.Menu;
import me.mrvoidx.onlyflags.menu.MenuListener;
import me.mrvoidx.onlyflags.net.Http;
import me.mrvoidx.onlyflags.net.UpdateChecker;
import me.mrvoidx.onlyflags.papi.FlagExpansion;
import me.mrvoidx.onlyflags.storage.ConfigUpdater;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class OnlyFlags extends JavaPlugin {

    private Background background;
    private HttpClient http;
    private FlagService service;
    private FlagExpansion expansion;
    private volatile UpdateChecker updateChecker;
    private String version;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        refreshConfig();
        Settings settings = Settings.from(getConfig());

        background = new Background();
        http = Http.client();
        service = new FlagService(getDataFolder().toPath(), getLogger(), settings, background, http);
        service.start();

        expansion = new FlagExpansion(version(), service);
        if (!expansion.register()) {
            getLogger().warning("PlaceholderAPI refused to register the OnlyFlags placeholders.");
        }

        Menu menu = createMenu();
        registerListeners(menu);
        registerCommand(menu);

        for (Player player : getServer().getOnlinePlayers()) {
            service.track(player);
        }
        applyUpdateChecker(settings);

        if (!settings.hasApiKey()) {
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
        if (service != null) {
            service.shutdown();
        }
        if (background != null) {
            background.shutdown();
        }
    }

    private void reload() {
        reloadConfig();
        Settings settings = Settings.from(getConfig());
        service.reload(settings);
        applyUpdateChecker(settings);
    }

    private Menu createMenu() {
        try {
            return new Menu(service.stats(), service.textures());
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.WARNING, "The top-countries menu is not available on this server version", e);
            return null;
        }
    }

    private void registerListeners(Menu menu) {
        getServer().getPluginManager().registerEvents(
                new PlayerListener(service, this::newerVersion, version(), getLogger()), this);
        if (menu != null) {
            try {
                getServer().getPluginManager().registerEvents(new MenuListener(menu, getLogger()), this);
            } catch (Exception | LinkageError e) {
                getLogger().log(Level.WARNING, "The top-countries menu is not available on this server version", e);
            }
        }
    }

    private void registerCommand(Menu menu) {
        PluginCommand command = getCommand("onlyflags");
        if (command != null) {
            FlagCommand handler = new FlagCommand(service, menu, getServer(), getLogger(), this::reload);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }
    }

    private void applyUpdateChecker(Settings settings) {
        if (settings.updateChecker() && updateChecker == null) {
            updateChecker = new UpdateChecker(http, background.jobs(), version(), UpdateChecker.DEFAULT_BASE, getLogger());
            updateChecker.start();
        } else if (!settings.updateChecker() && updateChecker != null) {
            updateChecker.stop();
            updateChecker = null;
        }
    }

    private String newerVersion() {
        UpdateChecker checker = updateChecker;
        return checker == null ? null : checker.latest();
    }

    private String version() {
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
}
