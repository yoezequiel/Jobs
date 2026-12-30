package dev.jobs;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Inventario con acciones por casilla. Cualquier clic vale, también desde Bedrock. */
final class Menu implements InventoryHolder {
    private final Inventory inventory;
    private final Map<Integer, Consumer<Player>> actions = new HashMap<>();

    Menu(int rows, Component title) {
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    @Override public Inventory getInventory() { return inventory; }

    Menu set(int slot, ItemStack item, Consumer<Player> action) {
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
        return this;
    }

    Menu fill(Material glass) {
        ItemStack pane = item(glass, Component.text(" "), List.of(), false);
        for (int i = 0; i < inventory.getSize(); i++) if (inventory.getItem(i) == null) inventory.setItem(i, pane);
        return this;
    }

    void click(Player p, int slot) {
        Consumer<Player> a = actions.get(slot);
        if (a != null) a.accept(p);
    }

    void open(Player p) { p.openInventory(inventory); }

    static ItemStack item(Material m, Component name, List<Component> lore, boolean glow) {
        ItemStack i = new ItemStack(m == null || !m.isItem() ? Material.PAPER : m);
        ItemMeta meta = i.getItemMeta();
        if (meta != null) {
            meta.displayName(Lang.noItalic(name));
            meta.lore(lore.stream().map(Lang::noItalic).toList());
            meta.addItemFlags(ItemFlag.values());
            if (glow) meta.setEnchantmentGlintOverride(true);
            i.setItemMeta(meta);
        }
        return i;
    }
}
