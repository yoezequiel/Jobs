package dev.jobs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** Rankings por trabajo y general. Se recalculan como mucho una vez por minuto. */
final class Tops {
    record Entry(String name, java.util.UUID id, int level, int prestige, double xp, long score) {}

    static final String GENERAL = "general";
    private final Jobs plugin;
    private final Map<String, List<Entry>> cache = new HashMap<>();
    private long builtAt;

    Tops(Jobs plugin) { this.plugin = plugin; }

    void invalidate() { builtAt = 0; }

    List<Entry> get(String category) {
        if (System.currentTimeMillis() - builtAt > 60_000L) rebuild();
        return cache.getOrDefault(category, List.of());
    }

    int position(String category, java.util.UUID id) {
        List<Entry> l = get(category);
        for (int i = 0; i < l.size(); i++) if (l.get(i).id().equals(id)) return i + 1;
        return 0;
    }

    private void rebuild() {
        cache.clear();
        int max = plugin.work().maxLevel();
        List<Entry> general = new ArrayList<>();
        for (String job : plugin.jobs().keySet()) {
            List<Entry> l = new ArrayList<>();
            for (PlayerData d : plugin.data().all()) {
                PlayerData.Progress p = d.progress.get(job);
                if (p == null || (p.level <= 1 && p.xp <= 0 && p.prestige == 0)) continue;
                l.add(new Entry(d.name, d.id, p.level, p.prestige, p.xp, 0));
            }
            l.sort((a, b) -> a.prestige() != b.prestige() ? Integer.compare(b.prestige(), a.prestige())
                    : a.level() != b.level() ? Integer.compare(b.level(), a.level()) : Double.compare(b.xp(), a.xp()));
            cache.put(job, l);
        }
        for (PlayerData d : plugin.data().all()) {
            long total = 0;
            int stars = 0;
            for (String job : plugin.jobs().keySet()) {
                PlayerData.Progress p = d.progress.get(job);
                if (p == null) continue;
                total += p.level + (long) p.prestige * max;
                stars += p.prestige;
            }
            if (total > plugin.jobs().size()) general.add(new Entry(d.name, d.id, 0, stars, 0, total));
        }
        general.sort((a, b) -> Long.compare(b.score(), a.score()));
        cache.put(GENERAL, general);
        builtAt = System.currentTimeMillis();
    }
}
