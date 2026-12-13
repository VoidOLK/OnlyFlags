package me.mrvoidx.onlyflags.menu;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import me.mrvoidx.onlyflags.country.Countries;
import me.mrvoidx.onlyflags.flag.TextureCache;
import me.mrvoidx.onlyflags.stats.Period;
import me.mrvoidx.onlyflags.stats.Stats;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

public final class Menu {

    public static final int SIZE = 54;
    public static final int COUNTRY_SLOTS = 36;
    public static final int SLOT_CLOSE = 53;

    private static final String TITLE = "§8§lTop Countries";
    private static final String RULE = "§8§m                        ";
    private static final int BAR_LENGTH = 12;
    private static final int[] PERIOD_SLOTS = {46, 47, 48, 49};
    private static final Period[] PERIODS = {Period.DAY, Period.WEEK, Period.MONTH, Period.ALL};
    private static final Material[] PERIOD_ICONS = {Material.SUNFLOWER, Material.CLOCK, Material.MAP, Material.NETHER_STAR};

    public static final class Holder implements InventoryHolder {

        private Inventory inventory;
        private Period period;

        Holder(Period period) {
            this.period = period;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public Period period() {
            return period;
        }

        public void period(Period period) {
            this.period = period;
        }
    }

    private final Stats stats;
    private final TextureCache textures;

    public Menu(Stats stats, TextureCache textures) {
        this.stats = stats;
        this.textures = textures;
    }

    public void open(Player player, Period period) {
        Holder holder = new Holder(period);
        Inventory inventory = Bukkit.createInventory(holder, SIZE, TITLE);
        holder.inventory = inventory;
        render(holder);
        player.openInventory(inventory);
    }

    public static Period periodAt(int slot) {
        for (int i = 0; i < PERIOD_SLOTS.length; i++) {
            if (PERIOD_SLOTS[i] == slot) {
                return PERIODS[i];
            }
        }
        return null;
    }

    public void render(Holder holder) {
        Inventory inventory = holder.inventory;
        inventory.clear();
        List<Stats.Entry> entries = stats.top(holder.period.days());
        List<MenuModel.Row> rows = MenuModel.rows(entries, COUNTRY_SLOTS);
        int total = MenuModel.total(entries);

        for (int i = 0; i < rows.size(); i++) {
            inventory.setItem(i, countryItem(rows.get(i)));
        }
        if (rows.isEmpty()) {
            inventory.setItem(22, simple(Material.PAPER, "§7No data yet",
                    List.of("§8Nothing was counted", "§8for " + holder.period.label() + ".")));
        }
        for (int slot = 45; slot < SIZE; slot++) {
            inventory.setItem(slot, simple(Material.BLACK_STAINED_GLASS_PANE, " ", List.of()));
        }
        for (int i = 0; i < PERIODS.length; i++) {
            boolean selected = PERIODS[i] == holder.period;
            inventory.setItem(PERIOD_SLOTS[i], selected
                    ? simple(PERIOD_ICONS[i], "§a§l" + PERIODS[i].title(),
                            List.of(RULE, "§7Players counted §f" + total, "§8Once per player per day, UTC"))
                    : simple(PERIOD_ICONS[i], "§f" + PERIODS[i].title(), List.of("§8Click to view")));
        }
        inventory.setItem(SLOT_CLOSE, simple(Material.BARRIER, "§cClose", List.of()));
    }

    private static String rankColor(int rank) {
        return switch (rank) {
            case 1 -> "§6";
            case 2 -> "§f";
            case 3 -> "§c";
            default -> "§7";
        };
    }

    private static String bar(double percent) {
        int filled = (int) Math.round(percent / 100.0 * BAR_LENGTH);
        if (percent > 0 && filled == 0) {
            filled = 1;
        }
        return "§a" + "█".repeat(filled) + "§8" + "█".repeat(BAR_LENGTH - filled);
    }

    private ItemStack countryItem(MenuModel.Row row) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        String hash = textures.hash(row.code());
        if (hash == null) {
            hash = textures.hash(Countries.UNKNOWN);
        }
        if (hash != null && meta instanceof SkullMeta skull) {
            try {
                applyTexture(skull, hash);
            } catch (Exception | LinkageError ignored) {
            }
        }
        List<String> lore = new ArrayList<>();
        lore.add(RULE);
        lore.add("§7Rank " + rankColor(row.rank()) + "#" + row.rank());
        lore.add("§7Players §f" + row.count());
        lore.add(String.format(Locale.ROOT, "§7Share §f%.1f%%", row.percent()));
        lore.add(bar(row.percent()));
        meta.setDisplayName("§b§l" + row.name());
        meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private static void applyTexture(SkullMeta meta, String hash) throws Exception {
        PlayerProfile profile = Bukkit.createPlayerProfile(
                UUID.nameUUIDFromBytes(hash.getBytes(StandardCharsets.UTF_8)), "OnlyFlags");
        PlayerTextures textures = profile.getTextures();
        textures.setSkin(URI.create("https://textures.minecraft.net/texture/" + hash).toURL());
        profile.setTextures(textures);
        meta.setOwnerProfile(profile);
    }

    private static ItemStack simple(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (!lore.isEmpty()) {
                meta.setLore(lore);
            }
            item.setItemMeta(meta);
        }
        return item;
    }
}
