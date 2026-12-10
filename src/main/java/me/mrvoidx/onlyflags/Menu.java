package me.mrvoidx.onlyflags;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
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

final class Menu {

    static final int SIZE = 54;
    static final int COUNTRY_SLOTS = 36;
    static final int SLOT_CLOSE = 53;

    private static final String TITLE = "§6§lOnlyFlags §8» §eTop Countries";
    private static final int[] PERIOD_SLOTS = {46, 47, 48, 49};
    private static final Period[] PERIODS = {Period.DAY, Period.WEEK, Period.MONTH, Period.ALL};
    private static final Material[] PERIOD_ICONS = {Material.SUNFLOWER, Material.CLOCK, Material.MAP, Material.NETHER_STAR};

    static final class Holder implements InventoryHolder {

        private Inventory inventory;
        private Period period;

        Holder(Period period) {
            this.period = period;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        Period period() {
            return period;
        }

        void period(Period period) {
            this.period = period;
        }
    }

    private Menu() {
    }

    static void open(Player player, FlagManager manager, Period period) {
        Holder holder = new Holder(period);
        Inventory inventory = Bukkit.createInventory(holder, SIZE, TITLE);
        holder.inventory = inventory;
        render(holder, manager);
        player.openInventory(inventory);
    }

    static Period periodAt(int slot) {
        for (int i = 0; i < PERIOD_SLOTS.length; i++) {
            if (PERIOD_SLOTS[i] == slot) {
                return PERIODS[i];
            }
        }
        return null;
    }

    static void render(Holder holder, FlagManager manager) {
        Inventory inventory = holder.inventory;
        inventory.clear();
        List<Stats.Entry> entries = manager.statsFor(holder.period);
        List<MenuModel.Row> rows = MenuModel.rows(entries, COUNTRY_SLOTS);
        int total = MenuModel.total(entries);

        for (int i = 0; i < rows.size(); i++) {
            inventory.setItem(i, countryItem(rows.get(i), manager));
        }
        if (rows.isEmpty()) {
            inventory.setItem(22, simple(Material.PAPER, "§cNo data yet",
                    List.of("§7Nobody was counted for", "§7" + holder.period.label + " yet.")));
        }
        for (int slot = 45; slot < SIZE; slot++) {
            inventory.setItem(slot, simple(Material.GRAY_STAINED_GLASS_PANE, " ", List.of()));
        }
        for (int i = 0; i < PERIODS.length; i++) {
            boolean selected = PERIODS[i] == holder.period;
            List<String> lore = selected
                    ? List.of("§7Players counted: §a" + total, "§8(each player once per day, UTC)")
                    : List.of("§7Click to show this period");
            inventory.setItem(PERIOD_SLOTS[i], simple(PERIOD_ICONS[i],
                    (selected ? "§a§l▶ " : "§e") + PERIODS[i].title, lore));
        }
        inventory.setItem(SLOT_CLOSE, simple(Material.BARRIER, "§cClose", List.of()));
    }

    private static ItemStack countryItem(MenuModel.Row row, FlagManager manager) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        String hash = manager.textureHash(row.code());
        if (hash == null) {
            hash = manager.textureHash(FlagManager.UNKNOWN);
        }
        if (hash != null && meta instanceof SkullMeta skull) {
            try {
                applyTexture(skull, hash);
            } catch (Exception | LinkageError ignored) {
            }
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7Country code: §f" + row.code());
        lore.add("§7Players: §a" + row.count());
        lore.add(String.format(Locale.ROOT, "§7Share: §a%.1f%%", row.percent()));
        meta.setDisplayName("§e§l#" + row.rank() + " §f§l" + row.name());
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
