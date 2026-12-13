package me.mrvoidx.onlyflags.menu;

import java.util.logging.Level;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.stats.Period;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

public final class MenuListener implements Listener {

    private final Menu menu;
    private final Logger log;

    public MenuListener(Menu menu, Logger log) {
        this.menu = menu;
        this.log = log;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Menu.Holder holder)) {
            return;
        }
        event.setCancelled(true);
        int slot = event.getRawSlot();
        try {
            if (slot == Menu.SLOT_CLOSE) {
                event.getWhoClicked().closeInventory();
                return;
            }
            Period period = Menu.periodAt(slot);
            if (period != null && period != holder.period()) {
                holder.period(period);
                menu.render(holder);
            }
        } catch (Exception | LinkageError e) {
            log.log(Level.WARNING, "Menu click failed", e);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu.Holder) {
            event.setCancelled(true);
        }
    }
}
