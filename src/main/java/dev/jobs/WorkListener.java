package dev.jobs;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldSaveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

final class WorkListener implements Listener {
    /** Bloques que se "cosechan": pagan solo maduros y aunque los haya plantado un jugador. */
    private static final Set<Material> CROPS = Set.of(Material.WHEAT, Material.CARROTS, Material.POTATOES,
            Material.BEETROOTS, Material.NETHER_WART, Material.COCOA, Material.TORCHFLOWER_CROP, Material.PITCHER_CROP);

    private final Jobs plugin;

    WorkListener(Jobs plugin) { this.plugin = plugin; }

    // ------------------------------------------------------------------ bloques

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        Material type = b.getType();
        Placed placed = plugin.placed();
        boolean wasPlaced = placed.isPlaced(b);
        if (wasPlaced) placed.setPlaced(b, false);

        List<String> paid;
        if (CROPS.contains(type)) {
            if (!(b.getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) return;
            paid = plugin.work().act(p, Job.Action.HARVEST, type.name(), b.getLocation(), 1);
        } else {
            if (wasPlaced) return;
            paid = plugin.work().act(p, Job.Action.BREAK, type.name(), b.getLocation(), 1);
        }
        if (!paid.isEmpty())
            plugin.work().lastBreak.put(p.getUniqueId(), new Work.LastBreak(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ(), type.name(), paid));
    }

    /** Duplica lo que soltó el bloque si hay momento o talento de doble drop. Va antes que otros plugins que muevan los drops. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        Work.LastBreak lb = plugin.work().lastBreak.remove(e.getPlayer().getUniqueId());
        BlockState s = e.getBlockState();
        if (lb == null || !lb.world().equals(s.getWorld().getUID()) || lb.x() != s.getX() || lb.y() != s.getY() || lb.z() != s.getZ()) return;
        if (!plugin.work().doubleDrop(e.getPlayer(), lb.key(), lb.jobs())) return;
        for (Item it : e.getItems()) {
            ItemStack st = it.getItemStack();
            st.setAmount(Math.min(st.getMaxStackSize(), st.getAmount() * 2));
            it.setItemStack(st);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        if (!CROPS.contains(b.getType())) plugin.placed().setPlaced(b, true);
        plugin.work().place(e.getPlayer(), b);
    }

    /** Piedra, roca y obsidiana de generadores con agua y lava: no pagan al romperlas. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        Material m = e.getNewState().getType();
        if (m == Material.STONE || m == Material.COBBLESTONE || m == Material.BASALT || m == Material.OBSIDIAN || m == Material.COBBLED_DEEPSLATE)
            plugin.placed().setPlaced(e.getBlock(), true);
    }

    /** Un bloque movido por pistón deja de contar como natural (evita "mover" menas colocadas). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) plugin.placed().setPlaced(b.getRelative(e.getDirection()), true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) {
            plugin.placed().setPlaced(b.getRelative(e.getDirection()), true);
            plugin.placed().setPlaced(b.getRelative(e.getDirection().getOppositeFace()), true);
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent e) { plugin.placed().unload(e.getChunk()); }

    @EventHandler
    public void onWorldSave(WorldSaveEvent e) { plugin.placed().flush(e.getWorld()); }

    // ------------------------------------------------------------------ mobs

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (plugin.getConfig().getStringList("spawn-sin-pago").contains(e.getSpawnReason().name()))
            e.getEntity().getPersistentDataContainer().set(plugin.work().noPayKey, PersistentDataType.BYTE, (byte) 1);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player killer = dead.getKiller();
        if (killer == null || dead instanceof Player || plugin.work().noPay(dead)) return;
        String key = dead.getType().name();
        List<String> paid = plugin.work().act(killer, Job.Action.KILL, key, dead.getLocation(), 1);
        if (paid.isEmpty()) return;
        plugin.work().preyKilled(killer, dead);
        if (plugin.work().doubleDrop(killer, key, paid)) {
            List<ItemStack> extra = e.getDrops().stream().filter(i -> i.getType().getMaxDurability() == 0).map(ItemStack::clone).toList();
            e.getDrops().addAll(extra);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (e.getBreeder() instanceof Player p) plugin.work().act(p, Job.Action.BREED, e.getEntity().getType().name(), e.getEntity().getLocation(), 1);
    }

    // ------------------------------------------------------------------ pesca y hambre

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        if (e.getState() == PlayerFishEvent.State.FISHING) {
            double f = plugin.work().fishingFactor(p);
            if (f < 0.999) {
                FishHook h = e.getHook();
                int min = Math.max(1, (int) (h.getMinWaitTime() * f));
                int max = Math.max(min + 1, (int) (h.getMaxWaitTime() * f));
                h.setWaitTime(min, max);
            }
            return;
        }
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item item)) return;
        String key = item.getItemStack().getType().name();
        List<String> paid = plugin.work().act(p, Job.Action.FISH, key, item.getLocation(), 1);
        if (!paid.isEmpty() && plugin.work().doubleDrop(p, key, paid)) {
            ItemStack st = item.getItemStack();
            if (st.getMaxStackSize() > 1) { st.setAmount(Math.min(st.getMaxStackSize(), st.getAmount() * 2)); item.setItemStack(st); }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getFoodLevel() >= p.getFoodLevel()) return;
        double c = plugin.work().hungerSaveChance(p);
        if (c > 0 && ThreadLocalRandom.current().nextDouble() * 100 < c) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ entrada y salida

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.work().data(p);
        plugin.work().tickDay(d);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            plugin.community().deliver(p, d);
            if (plugin.getConfig().getBoolean("anunciar-bonus-al-entrar", true) && plugin.daily().job() != null)
                plugin.lang().send(p, "bonus-al-entrar", "bonus", plugin.daily().text());
        }, 60L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data().find(p.getUniqueId());
        if (d != null) plugin.work().payout(p, d, true);
        plugin.work().forget(p);
    }

    // ------------------------------------------------------------------ menús

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (e.getWhoClicked() instanceof Player p) m.click(p, e.getRawSlot());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    static String pretty(String key) {
        String s = key.toLowerCase(Locale.ROOT).replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
