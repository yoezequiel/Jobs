package dev.jobs;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Todo lo de un jugador. Lo que no se guarda está marcado como "en memoria". */
final class PlayerData {
    static final class Progress {
        int level = 1;
        double xp;
        int prestige;
        /** nivel del escalón → 'a' o 'b' */
        final Map<Integer, Character> talents = new TreeMap<>();
        double earned;
        long actions;
    }

    static final class Contract {
        String job, id, period;
        int progress;
        long deadline;
    }

    final UUID id;
    String name;
    final Map<String, Progress> progress = new HashMap<>();
    final List<String> active = new ArrayList<>();
    String shown = "";
    long lastLeave;

    // jornada del día
    String day = "";
    int minutes;
    long minuteMark;
    double earnedToday;

    // objetivo comunitario
    String week = "";
    int contributed;
    String pendingReward = "";

    final Map<String, Contract> contracts = new HashMap<>();
    final Set<String> doneContracts = new HashSet<>();

    // --- en memoria ---
    boolean dirty;
    double pendingMoney;
    final Map<String, Double> pendingMoneyByJob = new HashMap<>();
    final Map<String, Double> pendingXp = new HashMap<>();
    double comboPoints;
    long lastAction;
    final Map<String, Long> lastJobAction = new HashMap<>();
    String momentJob;
    long momentUntil;
    long momentCooldownUntil;
    long lastBar;
    String confirmKey;
    long confirmAt;

    PlayerData(UUID id, String name) { this.id = id; this.name = name; }

    Progress progress(String job) { return progress.computeIfAbsent(job, k -> new Progress()); }

    boolean has(String job) { return active.contains(job); }

    /** Acciones que piden dos clics: true si es el segundo clic sobre lo mismo dentro de 10 s. */
    boolean confirm(String key) {
        long now = System.currentTimeMillis();
        if (key.equals(confirmKey) && now - confirmAt < 10_000L) { confirmKey = null; return true; }
        confirmKey = key;
        confirmAt = now;
        return false;
    }

    YamlConfiguration save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("nombre", name);
        y.set("activos", active);
        y.set("mostrado", shown);
        y.set("ultima-salida", lastLeave);
        y.set("dia.fecha", day);
        y.set("dia.minutos", minutes);
        y.set("dia.ganado", earnedToday);
        y.set("comunidad.semana", week);
        y.set("comunidad.aporte", contributed);
        y.set("comunidad.premio-pendiente", pendingReward);
        for (var e : progress.entrySet()) {
            String b = "trabajos." + e.getKey() + ".";
            Progress p = e.getValue();
            y.set(b + "nivel", p.level);
            y.set(b + "xp", p.xp);
            y.set(b + "prestigio", p.prestige);
            y.set(b + "ganado", p.earned);
            y.set(b + "acciones", p.actions);
            for (var t : p.talents.entrySet()) y.set(b + "talentos." + t.getKey(), String.valueOf(t.getValue()));
        }
        for (var e : contracts.entrySet()) {
            String b = "encargos." + e.getKey() + ".";
            Contract c = e.getValue();
            y.set(b + "id", c.id);
            y.set(b + "periodo", c.period);
            y.set(b + "progreso", c.progress);
            y.set(b + "limite", c.deadline);
        }
        y.set("encargos-hechos", new ArrayList<>(doneContracts));
        return y;
    }

    static PlayerData load(UUID id, YamlConfiguration y) {
        PlayerData d = new PlayerData(id, y.getString("nombre", "?"));
        d.active.addAll(y.getStringList("activos"));
        d.shown = y.getString("mostrado", "");
        d.lastLeave = y.getLong("ultima-salida");
        d.day = y.getString("dia.fecha", "");
        d.minutes = y.getInt("dia.minutos");
        d.earnedToday = y.getDouble("dia.ganado");
        d.week = y.getString("comunidad.semana", "");
        d.contributed = y.getInt("comunidad.aporte");
        d.pendingReward = y.getString("comunidad.premio-pendiente", "");
        ConfigurationSection t = y.getConfigurationSection("trabajos");
        if (t != null) for (String job : t.getKeys(false)) {
            ConfigurationSection s = t.getConfigurationSection(job);
            if (s == null) continue;
            Progress p = d.progress(job);
            p.level = Math.max(1, s.getInt("nivel", 1));
            p.xp = s.getDouble("xp");
            p.prestige = s.getInt("prestigio");
            p.earned = s.getDouble("ganado");
            p.actions = s.getLong("acciones");
            ConfigurationSection ts = s.getConfigurationSection("talentos");
            if (ts != null) for (String lv : ts.getKeys(false)) {
                String v = ts.getString(lv, "");
                try { if (!v.isEmpty()) p.talents.put(Integer.parseInt(lv), v.charAt(0)); } catch (NumberFormatException ignored) { }
            }
        }
        ConfigurationSection c = y.getConfigurationSection("encargos");
        if (c != null) for (String job : c.getKeys(false)) {
            Contract k = new Contract();
            k.job = job;
            k.id = c.getString(job + ".id");
            k.period = c.getString(job + ".periodo", "");
            k.progress = c.getInt(job + ".progreso");
            k.deadline = c.getLong(job + ".limite");
            if (k.id != null) d.contracts.put(job, k);
        }
        d.doneContracts.addAll(y.getStringList("encargos-hechos"));
        return d;
    }
}
