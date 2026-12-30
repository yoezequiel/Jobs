package dev.jobs;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Tablón de encargos: por cada trabajo salen unos pocos encargos que rotan cada N horas (iguales para todos).
 * Cada jugador puede tener uno en curso por trabajo. Son de acciones, nunca de entregar ítems,
 * para que no se puedan completar comprando en la tienda.
 */
final class Contracts {
    record Template(String job, String id, String name, Job.Action action, Set<String> targets, int amount,
                    int minutes, double money, double xp, List<Moment.ItemReward> items, boolean night) {}

    private final Jobs plugin;
    private final Map<String, Map<String, Template>> templates = new LinkedHashMap<>();
    private int hours, perJob;

    Contracts(Jobs plugin) { this.plugin = plugin; }

    void load() {
        templates.clear();
        File f = new File(plugin.getDataFolder(), "encargos.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        hours = Math.max(1, y.getInt("rotacion-horas", 4));
        perJob = Math.max(1, y.getInt("por-trabajo", 3));
        ConfigurationSection root = y.getConfigurationSection("encargos");
        if (root == null) return;
        for (String job : root.getKeys(false)) {
            ConfigurationSection js = root.getConfigurationSection(job);
            if (js == null || !plugin.jobs().containsKey(job)) continue;
            Map<String, Template> m = new LinkedHashMap<>();
            for (String id : js.getKeys(false)) {
                ConfigurationSection s = js.getConfigurationSection(id);
                if (s == null) continue;
                Job.Action a = Job.Action.parse(s.getString("accion", ""));
                if (a == null) { plugin.getLogger().warning("Encargo " + job + "." + id + ": acción desconocida"); continue; }
                m.put(id, new Template(job, id, Lang.text(s, "nombre", id), a, Job.expandMixed(s.getStringList("objetivos")),
                        Math.max(1, s.getInt("cantidad", 10)), Math.max(1, s.getInt("minutos", 60)),
                        s.getDouble("dinero"), s.getDouble("xp"), Moment.ItemReward.list(s.getStringList("items")),
                        s.getBoolean("de-noche")));
            }
            templates.put(job, m);
        }
    }

    String period() { return String.valueOf(System.currentTimeMillis() / (hours * 3_600_000L)); }

    /** Milisegundos hasta que cambia el tablón. */
    long untilRotation() {
        long p = hours * 3_600_000L;
        return p - System.currentTimeMillis() % p;
    }

    Template template(String job, String id) {
        Map<String, Template> m = templates.get(job);
        return m == null ? null : m.get(id);
    }

    List<Template> offers(String job) {
        Map<String, Template> m = templates.get(job);
        if (m == null || m.isEmpty()) return List.of();
        List<Template> all = new ArrayList<>(m.values());
        Collections.shuffle(all, new Random(Long.parseLong(period()) * 1_000_003L + job.hashCode()));
        return all.subList(0, Math.min(perJob, all.size()));
    }

    boolean done(PlayerData d, Template t) { return d.doneContracts.contains(period() + ":" + t.job + ":" + t.id); }

    void accept(Player p, PlayerData d, Template t) {
        if (!d.has(t.job)) { plugin.lang().send(p, "encargo-sin-trabajo"); return; }
        if (d.contracts.containsKey(t.job)) { plugin.lang().send(p, "encargo-ya-tenes"); return; }
        if (!offers(t.job).contains(t)) { plugin.lang().send(p, "encargo-vencido"); return; }
        if (done(d, t)) { plugin.lang().send(p, "encargo-ya-hecho"); return; }
        PlayerData.Contract c = new PlayerData.Contract();
        c.job = t.job;
        c.id = t.id;
        c.period = period();
        c.deadline = System.currentTimeMillis() + t.minutes * 60_000L;
        d.contracts.put(t.job, c);
        d.dirty = true;
        plugin.lang().send(p, "encargo-aceptado", "encargo", t.name, "minutos", t.minutes);
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1, 1.2f);
    }

    void cancel(Player p, PlayerData d, String job) {
        if (d.contracts.remove(job) != null) { d.dirty = true; plugin.lang().send(p, "encargo-cancelado"); }
    }

    /** Llamado con cada acción que pagó. */
    void progress(Player p, PlayerData d, Job job, Job.Action a, String key, int amount) {
        PlayerData.Contract c = d.contracts.get(job.id);
        if (c == null) return;
        Template t = template(job.id, c.id);
        if (t == null) { d.contracts.remove(job.id); d.dirty = true; return; }
        if (t.action != a || !Job.matches(t.targets, key)) return;
        if (t.night && !isNight(p)) return;
        if (System.currentTimeMillis() > c.deadline) return; // lo cierra el chequeo periódico
        c.progress += amount;
        d.dirty = true;
        if (c.progress >= t.amount) complete(p, d, t);
        else if (c.progress % Math.max(1, t.amount / 4) == 0)
            p.sendActionBar(plugin.lang().get("encargo-barra", "encargo", t.name, "progreso", c.progress, "total", t.amount));
    }

    private static boolean isNight(Player p) {
        long t = p.getWorld().getTime();
        return t >= 13000 && t <= 23000;
    }

    private void complete(Player p, PlayerData d, Template t) {
        d.contracts.remove(t.job);
        d.doneContracts.add(period() + ":" + t.job + ":" + t.id);
        d.dirty = true;
        double money = t.money * plugin.community().boost();
        if (money > 0) plugin.deposit(p, money);
        plugin.give(p, t.items);
        Job job = plugin.jobs().get(t.job);
        if (job != null && t.xp > 0) plugin.work().addXp(p, d, job, t.xp * plugin.community().boost());
        p.showTitle(net.kyori.adventure.title.Title.title(plugin.lang().get("encargo-completo-titulo"),
                plugin.lang().get("encargo-completo-sub", "encargo", t.name)));
        plugin.lang().send(p, "encargo-completo", "encargo", t.name, "dinero", Jobs.money(money), "xp", Jobs.fmt(t.xp * plugin.community().boost()));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
    }

    /** Cada 20 s: vence los encargos pasados de tiempo y limpia los de otros periodos. */
    void tick() {
        long now = System.currentTimeMillis();
        String cur = period();
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().find(p.getUniqueId());
            if (d == null) continue;
            for (var it = d.contracts.values().iterator(); it.hasNext(); ) {
                PlayerData.Contract c = it.next();
                Template t = template(c.job, c.id);
                if (t == null || now > c.deadline || !d.has(c.job)) {
                    it.remove();
                    d.dirty = true;
                    if (t != null && now > c.deadline) plugin.lang().send(p, "encargo-fallido", "encargo", t.name);
                }
            }
            if (d.doneContracts.removeIf(s -> !s.startsWith(cur + ":"))) d.dirty = true;
        }
    }
}
