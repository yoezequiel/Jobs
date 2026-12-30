package dev.jobs;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Los subcomandos funcionan siempre en español y en inglés, sin importar el idioma elegido.
 * /trabajos | /jobs                         abre el menú
 * unirse|join, salir|leave <trabajo>
 * encargos|contracts, comunidad|community, top
 * admin recargar|reload, guardar|save, idioma|language <es|en>, nivel|level <jugador> <trabajo> <nivel>,
 *       xp <jugador> <trabajo> <cantidad>, momento|moment <jugador> <trabajo>, comunidad-completar|complete-community
 */
final class JobsCommand implements CommandExecutor, TabCompleter {
    /** Cada subcomando con su palabra en español y en inglés. */
    private enum Sub {
        JOIN("unirse", "join"), LEAVE("salir", "leave"), CONTRACTS("encargos", "contracts"), COMMUNITY("comunidad", "community"),
        TOP("top", "top"), ADMIN("admin", "admin"),
        RELOAD("recargar", "reload"), SAVE("guardar", "save"), LANGUAGE("idioma", "language"), LEVEL("nivel", "level"),
        XP("xp", "xp"), MOMENT("momento", "moment"), COMPLETE("comunidad-completar", "complete-community");

        final String es, en;
        Sub(String es, String en) { this.es = es; this.en = en; }

        static Sub of(String s) {
            for (Sub x : values()) if (x.es.equalsIgnoreCase(s) || x.en.equalsIgnoreCase(s)) return x;
            return null;
        }

        String word() { return Lang.code.equals("en") ? en : es; }
    }

    private static final List<Sub> PLAYER = List.of(Sub.JOIN, Sub.LEAVE, Sub.CONTRACTS, Sub.COMMUNITY, Sub.TOP);
    private static final List<Sub> ADMIN = List.of(Sub.RELOAD, Sub.SAVE, Sub.LANGUAGE, Sub.LEVEL, Sub.XP, Sub.MOMENT, Sub.COMPLETE);

    private final Jobs plugin;

    JobsCommand(Jobs plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (a.length > 0 && Sub.of(a[0]) == Sub.ADMIN) return admin(s, a);
        if (!(s instanceof Player p)) { plugin.lang().send(s, "solo-jugadores"); return true; }
        if (a.length == 0) { plugin.menus().main(p); return true; }
        Sub sub = Sub.of(a[0]);
        if (sub == Sub.JOIN) withJob(p, a, j -> plugin.join(p, j));
        else if (sub == Sub.LEAVE) withJob(p, a, j -> plugin.leave(p, j));
        else if (sub == Sub.CONTRACTS) plugin.menus().contracts(p);
        else if (sub == Sub.COMMUNITY) plugin.menus().community(p);
        else if (sub == Sub.TOP) plugin.menus().top(p, a.length > 1 && plugin.job(a[1]) != null ? plugin.job(a[1]).id : Tops.GENERAL);
        else {
            Job j = plugin.job(a[0]);
            if (j != null) plugin.menus().job(p, j); else plugin.lang().send(p, "uso");
        }
        return true;
    }

    private void withJob(Player p, String[] a, java.util.function.Consumer<Job> f) {
        Job j = a.length > 1 ? plugin.job(a[1]) : null;
        if (j == null) { plugin.lang().send(p, "trabajo-no-existe"); return; }
        f.accept(j);
    }

    private boolean admin(CommandSender s, String[] a) {
        if (!s.hasPermission("jobs.admin")) { plugin.lang().send(s, "sin-permiso"); return true; }
        Sub sub = a.length > 1 ? Sub.of(a[1]) : null;
        if (sub == null || !ADMIN.contains(sub)) { plugin.lang().send(s, "uso-admin"); return true; }
        switch (sub) {
            case RELOAD -> { plugin.menus().closeAll(); plugin.reload(); plugin.lang().send(s, "recargado", "cantidad", plugin.jobs().size()); }
            case SAVE -> { plugin.community().persist(); plugin.data().save(true); plugin.lang().send(s, "guardado"); }
            case COMPLETE -> plugin.community().complete();
            case LANGUAGE -> {
                if (a.length < 3) { plugin.lang().send(s, "idioma-actual", "idioma", Lang.code); return true; }
                plugin.setLanguage(a[2]);
                plugin.lang().send(s, "idioma-cambiado", "idioma", Lang.code);
            }
            case LEVEL, XP -> {
                if (a.length < 5) { plugin.lang().send(s, "uso-admin"); return true; }
                PlayerData d = plugin.data().byName(a[2]);
                Job j = plugin.job(a[3]);
                double v;
                try { v = Double.parseDouble(a[4]); } catch (NumberFormatException e) { v = -1; }
                if (d == null || j == null || v < 0) { plugin.lang().send(s, "uso-admin"); return true; }
                PlayerData.Progress pr = d.progress(j.id);
                Player online = Bukkit.getPlayer(d.id);
                if (sub == Sub.LEVEL) {
                    pr.level = (int) Math.max(1, Math.min(plugin.work().maxLevel(), v));
                    pr.xp = 0;
                    pr.talents.keySet().removeIf(lv -> lv > pr.level);
                } else if (online != null) plugin.work().addXp(online, d, j, v);
                else pr.xp += v;
                d.dirty = true;
                plugin.tops().invalidate();
                plugin.lang().send(s, "admin-hecho", "jugador", d.name, "trabajo", Lang.parse(j.name), "nivel", pr.level);
            }
            case MOMENT -> {
                Player t = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
                Job j = a.length > 3 ? plugin.job(a[3]) : null;
                if (t == null || j == null) { plugin.lang().send(s, "uso-admin"); return true; }
                plugin.work().startMoment(t, plugin.work().data(t), j, t.getLocation());
            }
            default -> plugin.lang().send(s, "uso-admin");
        }
        return true;
    }

    private List<String> jobWords() {
        List<String> out = new ArrayList<>();
        for (Job j : plugin.jobs().values()) out.add(Lang.code.equals("en") && !j.aliases.isEmpty() ? j.aliases.get(0) : j.id);
        return out;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        boolean admin = a.length > 0 && Sub.of(a[0]) == Sub.ADMIN && s.hasPermission("jobs.admin");
        if (a.length == 1) {
            for (Sub x : PLAYER) out.add(x.word());
            out.addAll(jobWords());
            if (s.hasPermission("jobs.admin")) out.add("admin");
        } else if (admin) {
            Sub sub = Sub.of(a[1]);
            if (a.length == 2) for (Sub x : ADMIN) out.add(x.word());
            else if (sub == Sub.LANGUAGE && a.length == 3) out.addAll(Lang.CODES);
            else if (a.length == 3 && (sub == Sub.LEVEL || sub == Sub.XP || sub == Sub.MOMENT)) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            else if (a.length == 4 && (sub == Sub.LEVEL || sub == Sub.XP || sub == Sub.MOMENT)) out.addAll(jobWords());
        } else if (a.length == 2) {
            Sub sub = Sub.of(a[0]);
            if (sub == Sub.JOIN || sub == Sub.LEAVE || sub == Sub.TOP) out.addAll(jobWords());
        }
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
        return out;
    }
}
