package dev.jobs;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** El bonus del día: un trabajo y una lista de bloques o mobs que pagan doble. Sale igual para todos. */
final class Daily {
    private final Jobs plugin;
    private LocalDate day;
    private Job job;
    private Job.Bonus bonus;

    Daily(Jobs plugin) { this.plugin = plugin; }

    private void refresh() {
        LocalDate today = plugin.today();
        if (today.equals(day)) return;
        day = today;
        job = null;
        bonus = null;
        List<Job> withOptions = new ArrayList<>();
        for (Job j : plugin.jobs().values()) if (!j.dailyOptions.isEmpty()) withOptions.add(j);
        if (withOptions.isEmpty()) return;
        Random r = new Random(today.toEpochDay() * 31L + 7);
        job = withOptions.get(r.nextInt(withOptions.size()));
        bonus = job.dailyOptions.get(r.nextInt(job.dailyOptions.size()));
    }

    Job job() { refresh(); return job; }

    Job.Bonus bonus() { refresh(); return bonus; }

    double mult(Job j, String key) {
        refresh();
        if (job == null || j != job || !Job.matches(bonus.targets(), key)) return 1;
        return plugin.getConfig().getDouble("bonus-del-dia.multiplicador", 2);
    }

    /** Texto corto para scoreboard y menús, p. ej. "⛏ Minero: Cobre x2". */
    String text() {
        refresh();
        if (job == null) return "-";
        return job.symbol + " " + Lang.plain(job.name).replace(job.symbol, "").trim() + ": " + bonus.name()
                + " x" + Jobs.fmt(plugin.getConfig().getDouble("bonus-del-dia.multiplicador", 2));
    }

    void reset() { day = null; }
}
