package dev.jobs;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;

/**
 * Oferta y demanda: el trabajo que hace mucha gente paga un poco menos y el que no hace nadie, más.
 * Se recalcula una vez por minuto y se mueve de a poco hacia el valor objetivo.
 */
final class Market {
    private final Jobs plugin;
    private final Map<String, Double> mult = new HashMap<>();
    private final Map<String, Integer> workers = new HashMap<>();

    Market(Jobs plugin) {
        this.plugin = plugin;
        ConfigurationSection s = plugin.data().global.getConfigurationSection("mercado");
        if (s != null) for (String k : s.getKeys(false)) mult.put(k, s.getDouble(k, 1));
    }

    double get(String job) { return mult.getOrDefault(job, 1.0); }

    int workers(String job) { return workers.getOrDefault(job, 0); }

    void tick() {
        var c = plugin.getConfig();
        double min = c.getDouble("mercado.minimo", 0.7), max = c.getDouble("mercado.maximo", 1.4);
        double full = Math.max(1, c.getDouble("mercado.jugadores-para-efecto-completo", 6));
        double smooth = c.getDouble("mercado.suavizado", 0.25);
        long window = c.getLong("mercado.ventana-minutos", 5) * 60_000L;
        long now = System.currentTimeMillis();

        workers.clear();
        int total = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().find(p.getUniqueId());
            if (d == null) continue;
            for (String j : d.active) {
                Long t = d.lastJobAction.get(j);
                if (t != null && now - t < window) { workers.merge(j, 1, Integer::sum); total++; }
            }
        }
        int n = plugin.jobs().size();
        double expected = 1.0 / n;
        double weight = Math.min(1, total / full); // con poca gente el mercado casi no se mueve
        for (String j : plugin.jobs().keySet()) {
            double share = total == 0 ? expected : workers(j) / (double) total;
            double raw = share >= expected
                    ? 1 - (1 - min) * (share - expected) / (1 - expected)
                    : 1 + (max - 1) * (expected - share) / expected;
            double target = 1 + weight * (raw - 1);
            double cur = get(j);
            double next = cur + (target - cur) * smooth;
            next = Math.round(next * 1000) / 1000.0;
            mult.put(j, next);
            plugin.data().global.set("mercado." + j, next);
        }
    }

    /** ▲ verde, ▼ rojo o ■ gris, con el multiplicador. */
    String arrow(String job) {
        double m = get(job);
        String v = Jobs.fmt(m);
        if (m >= 1.05) return "<green>▲ x" + v;
        if (m <= 0.95) return "<red>▼ x" + v;
        return "<gray>■ x" + v;
    }
}
