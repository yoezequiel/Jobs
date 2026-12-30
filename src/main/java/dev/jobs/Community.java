package dev.jobs;

import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Objetivo semanal de todo el servidor. Si se cumple, todos cobran más por un tiempo y los que aportaron reciben un premio. */
final class Community {
    record Goal(String id, String name, String description, String job, Job.Action action, Set<String> targets, long amount) {}

    private final Jobs plugin;
    private final List<Goal> goals = new ArrayList<>();
    private YamlConfiguration cfg = new YamlConfiguration();

    private String week = "";
    private Goal goal;
    private long progress;
    private boolean completed;
    private long boostUntil;
    private final Map<UUID, Integer> contributors = new HashMap<>();

    Community(Jobs plugin) { this.plugin = plugin; }

    void load() {
        goals.clear();
        cfg = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "comunidad.yml"));
        ConfigurationSection g = cfg.getConfigurationSection("objetivos");
        if (g != null) for (String id : g.getKeys(false)) {
            ConfigurationSection s = g.getConfigurationSection(id);
            if (s == null) continue;
            Job.Action a = Job.Action.parse(s.getString("accion", ""));
            if (a == null) continue;
            goals.add(new Goal(id, Lang.text(s, "nombre", id), Lang.text(s, "descripcion", ""), s.getString("trabajo", ""),
                    a, Job.expandMixed(s.getStringList("objetivos")), Math.max(1, s.getLong("cantidad", 1000))));
        }
        YamlConfiguration gl = plugin.data().global;
        week = gl.getString("comunidad.semana", "");
        progress = gl.getLong("comunidad.progreso");
        completed = gl.getBoolean("comunidad.completo");
        boostUntil = gl.getLong("comunidad.bonus-hasta");
        contributors.clear();
        ConfigurationSection c = gl.getConfigurationSection("comunidad.aportes");
        if (c != null) for (String k : c.getKeys(false)) {
            try { contributors.put(UUID.fromString(k), c.getInt(k)); } catch (IllegalArgumentException ignored) { }
        }
        goal = null;
        refresh();
    }

    static String weekKey(java.time.LocalDate d) {
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    private void refresh() {
        String w = weekKey(plugin.today());
        if (!w.equals(week)) {
            week = w;
            progress = 0;
            completed = false;
            contributors.clear();
            goal = null;
            save();
        }
        if (goal == null && !goals.isEmpty()) goal = goals.get(new Random(w.hashCode() * 17L).nextInt(goals.size()));
    }

    private void save() {
        YamlConfiguration gl = plugin.data().global;
        gl.set("comunidad.semana", week);
        gl.set("comunidad.progreso", progress);
        gl.set("comunidad.completo", completed);
        gl.set("comunidad.bonus-hasta", boostUntil);
        gl.set("comunidad.aportes", null);
        for (var e : contributors.entrySet()) gl.set("comunidad.aportes." + e.getKey(), e.getValue());
    }

    Goal goal() { refresh(); return goal; }
    long progress() { refresh(); return progress; }
    boolean completed() { refresh(); return completed; }
    String week() { refresh(); return week; }
    int contribution(UUID id) { refresh(); return contributors.getOrDefault(id, 0); }
    long boostUntil() { return boostUntil; }
    int minContribution() { return cfg.getInt("recompensa.minimo-aporte", 50); }
    double rewardMoney() { return cfg.getDouble("recompensa.dinero", 0); }
    List<String> rewardItems() { return cfg.getStringList("recompensa.items"); }
    double boostMultiplier() { return cfg.getDouble("recompensa.multiplicador", 1.5); }
    int boostHours() { return cfg.getInt("recompensa.horas", 48); }

    double boost() { return System.currentTimeMillis() < boostUntil ? boostMultiplier() : 1; }

    List<Map.Entry<UUID, Integer>> top(int n) {
        refresh();
        List<Map.Entry<UUID, Integer>> l = new ArrayList<>(contributors.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        return l.subList(0, Math.min(n, l.size()));
    }

    void progress(Player p, PlayerData d, Job job, Job.Action a, String key, int amount) {
        refresh();
        if (goal == null || completed) return;
        if (!goal.job.isEmpty() && !goal.job.equals(job.id)) return;
        if (goal.action != a || !Job.matches(goal.targets, key)) return;
        progress += amount;
        contributors.merge(p.getUniqueId(), amount, Integer::sum);
        if (!week.equals(d.week)) { d.week = week; d.contributed = 0; }
        d.contributed += amount;
        d.dirty = true;
        if (progress >= goal.amount) complete();
        else if (progress % 250 == 0) save();
    }

    void complete() {
        refresh();
        if (completed) return;
        completed = true;
        progress = Math.max(progress, goal == null ? 0 : goal.amount);
        boostUntil = System.currentTimeMillis() + boostHours() * 3_600_000L;
        save();
        String name = goal == null ? "" : goal.name;
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(Title.title(plugin.lang().get("comunidad-titulo"), plugin.lang().get("comunidad-sub", "x", Jobs.fmt(boostMultiplier()), "horas", boostHours())));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
        }
        Bukkit.broadcast(plugin.lang().get("prefijo").append(plugin.lang().get("comunidad-completa", "objetivo", name,
                "x", Jobs.fmt(boostMultiplier()), "horas", boostHours())));
        int min = minContribution();
        for (var e : contributors.entrySet()) {
            if (e.getValue() < min) continue;
            PlayerData d = plugin.data().find(e.getKey());
            if (d == null) continue;
            d.pendingReward = week;
            d.dirty = true;
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) deliver(p, d);
        }
    }

    /** Entrega el premio de la semana si quedó pendiente (por ejemplo, si estaba desconectado). */
    void deliver(Player p, PlayerData d) {
        if (d.pendingReward.isEmpty()) return;
        d.pendingReward = "";
        d.dirty = true;
        if (rewardMoney() > 0) plugin.deposit(p, rewardMoney());
        plugin.give(p, Moment.ItemReward.list(rewardItems()));
        plugin.lang().send(p, "comunidad-premio", "dinero", Jobs.money(rewardMoney()));
    }

    void persist() { save(); }
}
