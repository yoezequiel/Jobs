package dev.jobs;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Jobs extends JavaPlugin {
    private Lang lang;
    private DataStore data;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private Market market;
    private Daily daily;
    private Work work;
    private Placed placed;
    private Contracts contracts;
    private Community community;
    private Menus menus;
    private Tops tops;
    private Economy economy;
    private boolean warnedEconomy;
    private ZoneId zone = ZoneId.systemDefault();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String f : List.of("trabajos.yml", "encargos.yml", "comunidad.yml", "lang/es.yml", "lang/en.yml"))
            if (!new File(getDataFolder(), f).exists()) saveResource(f, false);

        data = new DataStore(this);
        data.loadAll();
        placed = new Placed(this);
        work = new Work(this);
        daily = new Daily(this);
        contracts = new Contracts(this);
        community = new Community(this);
        menus = new Menus(this);
        tops = new Tops(this);
        reload();
        market = new Market(this);

        JobsCommand cmd = new JobsCommand(this);
        PluginCommand pc = getCommand("trabajos");
        if (pc != null) { pc.setExecutor(cmd); pc.setTabCompleter(cmd); }
        Bukkit.getPluginManager().registerEvents(new WorkListener(this), this);

        long payTicks = Math.max(5, getConfig().getLong("pago-cada-segundos", 60)) * 20L;
        long saveTicks = Math.max(1, getConfig().getLong("guardar-cada-minutos", 5)) * 1200L;
        Bukkit.getScheduler().runTaskTimer(this, work::payoutAll, payTicks, payTicks);
        Bukkit.getScheduler().runTaskTimer(this, work::sample, 100L, 100L);
        Bukkit.getScheduler().runTaskTimer(this, work::tickBuilds, 200L, 200L);
        Bukkit.getScheduler().runTaskTimer(this, contracts::tick, 400L, 400L);
        Bukkit.getScheduler().runTaskTimer(this, market::tick, 1200L, 1200L);
        Bukkit.getScheduler().runTaskTimer(this, () -> { community.persist(); data.save(true); }, saveTicks, saveTicks);

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) new PapiHook(this).register();
        Bukkit.getScheduler().runTask(this, this::hookEconomy);
        for (Player p : Bukkit.getOnlinePlayers()) work.tickDay(work.data(p));
        getLogger().info(jobs.size() + " trabajos cargados.");
    }

    @Override
    public void onDisable() {
        if (work != null) for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = data.find(p.getUniqueId());
            if (d != null) work.payout(p, d, true);
        }
        if (menus != null) menus.closeAll();
        if (placed != null) for (World w : Bukkit.getWorlds()) placed.flush(w);
        if (community != null) community.persist();
        if (data != null) data.save(false);
    }

    void reload() {
        reloadConfig();
        lang = new Lang(this, getConfig().getString("idioma", "es"));
        try { zone = ZoneId.of(getConfig().getString("zona-horaria", ZoneId.systemDefault().getId())); }
        catch (Exception e) { zone = ZoneId.systemDefault(); getLogger().warning("zona-horaria inválida, uso la del sistema."); }
        jobs.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "trabajos.yml"));
        ConfigurationSection s = y.getConfigurationSection("trabajos");
        if (s != null) for (String id : s.getKeys(false)) {
            ConfigurationSection js = s.getConfigurationSection(id);
            if (js != null) jobs.put(id, new Job(id, js, getLogger()));
        }
        contracts.load();
        community.load();
        daily.reset();
        tops.invalidate();
    }

    // ------------------------------------------------------------------ acceso

    Lang lang() { return lang; }
    DataStore data() { return data; }
    Map<String, Job> jobs() { return jobs; }
    Market market() { return market; }
    Daily daily() { return daily; }
    Work work() { return work; }
    Placed placed() { return placed; }
    Contracts contracts() { return contracts; }
    Community community() { return community; }
    Menus menus() { return menus; }
    Tops tops() { return tops; }

    LocalDate today() { return LocalDate.now(zone); }

    /** Cambia el idioma, lo guarda en config.yml y recarga todo. */
    void setLanguage(String code) {
        getConfig().set("idioma", Lang.normalize(code));
        saveConfig();
        menus.closeAll();
        reload();
    }

    Job job(String id) {
        if (id == null) return null;
        Job j = jobs.get(id.toLowerCase(Locale.ROOT));
        if (j != null) return j;
        String q = id.toLowerCase(Locale.ROOT);
        for (Job x : jobs.values()) if (x.aliases.contains(q)) return x;
        for (Job x : jobs.values()) if (Lang.plain(x.name).toLowerCase(Locale.ROOT).contains(q)) return x;
        return null;
    }

    // ------------------------------------------------------------------ economía e ítems

    private void hookEconomy() {
        if (economy != null) return;
        if (Bukkit.getPluginManager().getPlugin("Vault") == null && Bukkit.getPluginManager().getPlugin("VaultUnlocked") == null) return;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) { economy = rsp.getProvider(); getLogger().info("Economía: " + economy.getName()); }
    }

    boolean deposit(OfflinePlayer p, double amount) {
        if (amount <= 0) return true;
        hookEconomy();
        if (economy == null) {
            if (!warnedEconomy) { warnedEconomy = true; getLogger().warning("No hay economía (Vault). El dinero queda pendiente."); }
            return false;
        }
        return economy.depositPlayer(p, Math.round(amount * 100) / 100.0).transactionSuccess();
    }

    void give(Player p, List<Moment.ItemReward> items) {
        for (Moment.ItemReward r : items) {
            for (ItemStack left : p.getInventory().addItem(new ItemStack(r.material(), r.amount())).values())
                p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    // ------------------------------------------------------------------ unirse, salir, prestigio

    void join(Player p, Job j) {
        PlayerData d = work.data(p);
        if (d.has(j.id)) { lang.send(p, "ya-en-trabajo", "trabajo", Lang.parse(j.name)); return; }
        int max = getConfig().getInt("max-trabajos", 2);
        if (d.active.size() >= max) { lang.send(p, "maximo-trabajos", "max", max); return; }
        long wait = getConfig().getLong("espera-cambio-minutos", 30) * 60_000L - (System.currentTimeMillis() - d.lastLeave);
        if (wait > 0 && !p.hasPermission("jobs.admin")) { lang.send(p, "espera-cambio", "minutos", wait / 60_000L + 1); return; }
        d.active.add(j.id);
        d.progress(j.id);
        if (d.shown.isEmpty()) d.shown = j.id;
        d.dirty = true;
        tops.invalidate();
        lang.send(p, "unido", "trabajo", Lang.parse(j.name));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 1, 1);
    }

    void leave(Player p, Job j) {
        PlayerData d = work.data(p);
        if (!d.has(j.id)) return;
        if (!d.confirm("salir:" + j.id)) {
            lang.send(p, "salir-confirmar", "trabajo", Lang.parse(j.name), "minutos", getConfig().getInt("espera-cambio-minutos", 30));
            return;
        }
        work.payout(p, d, true);
        d.active.remove(j.id);
        d.contracts.remove(j.id);
        if (d.shown.equals(j.id)) d.shown = d.active.isEmpty() ? "" : d.active.get(0);
        d.lastLeave = System.currentTimeMillis();
        d.dirty = true;
        lang.send(p, "salido", "trabajo", Lang.parse(j.name));
    }

    void prestige(Player p, Job j) {
        PlayerData d = work.data(p);
        PlayerData.Progress pr = d.progress(j.id);
        int maxStars = getConfig().getInt("prestigio.maximo", 5);
        if (pr.level < work.maxLevel() || pr.prestige >= maxStars) return;
        if (!d.confirm("prestigio:" + j.id)) { lang.send(p, "prestigio-confirmar", "trabajo", Lang.parse(j.name)); return; }
        pr.prestige++;
        pr.level = 1;
        pr.xp = 0;
        pr.talents.clear();
        d.dirty = true;
        tops.invalidate();
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
        Bukkit.broadcast(lang.get("prefijo").append(lang.get("prestigio-global", "jugador", p.getName(), "trabajo", Lang.parse(j.name), "estrellas", pr.prestige)));
        for (String c : getConfig().getStringList("prestigio.comandos"))
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("{jugador}", p.getName()).replace("{trabajo}", j.id).replace("{estrellas}", String.valueOf(pr.prestige)));
    }

    // ------------------------------------------------------------------ formato

    private static final DecimalFormatSymbols SYM = DecimalFormatSymbols.getInstance(Locale.ROOT);

    /** 1.5 → "1.5", 2.0 → "2", 1.234 → "1.23" */
    static String fmt(double v) { return new DecimalFormat("0.##", SYM).format(v); }

    static String money(double v) { return "$" + new DecimalFormat("#,##0.##", SYM).format(v); }
}
