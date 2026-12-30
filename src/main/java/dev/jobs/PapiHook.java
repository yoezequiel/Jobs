package dev.jobs;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * %jobs_tag% (con &), %jobs_tag_mm% (MiniMessage), %jobs_tag_plain%,
 * %jobs_tags% (todos los trabajos activos con su nivel, en MiniMessage; "ninguno" si no tiene),
 * %jobs_level_<trabajo>%, %jobs_xp_<trabajo>%, %jobs_xp_need_<trabajo>%, %jobs_prestige_<trabajo>%,
 * %jobs_active%, %jobs_active_count%, %jobs_combo%, %jobs_fatigue%, %jobs_earned_today%, %jobs_pending%,
 * %jobs_daily%, %jobs_market_<trabajo>%, %jobs_moment%,
 * %jobs_community_name%, %jobs_community_progress%, %jobs_community_total%, %jobs_community_percent%, %jobs_community_boost%,
 * %jobs_top_<trabajo|general>_<1-10>_<name|value>%
 */
final class PapiHook extends PlaceholderExpansion {
    private final Jobs plugin;

    PapiHook(Jobs plugin) { this.plugin = plugin; }

    @Override public String getIdentifier() { return "jobs"; }
    @Override public String getAuthor() { return "yoezequiel"; }
    @Override public String getVersion() { return plugin.getDescription().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params.startsWith("top_")) return top(params);
        switch (params) {
            case "daily": return plugin.daily().text();
            case "community_name": { Community.Goal g = plugin.community().goal(); return g == null ? "-" : g.name(); }
            case "community_progress": return String.valueOf(plugin.community().progress());
            case "community_total": { Community.Goal g = plugin.community().goal(); return g == null ? "0" : String.valueOf(g.amount()); }
            case "community_percent": {
                Community.Goal g = plugin.community().goal();
                return g == null ? "0" : String.valueOf(Math.min(100, Math.round(plugin.community().progress() * 100.0 / g.amount())));
            }
            case "community_boost": return Jobs.fmt(plugin.community().boost());
            default: break;
        }
        if (params.startsWith("market_")) {
            Job j = plugin.jobs().get(params.substring(7));
            return j == null ? "" : Jobs.fmt(plugin.market().get(j.id));
        }
        if (player == null) return "";
        PlayerData d = plugin.data().find(player.getUniqueId());
        if (d == null) d = new PlayerData(player.getUniqueId(), player.getName());

        for (String pre : List.of("level_", "xp_need_", "xp_", "prestige_")) {
            if (!params.startsWith(pre)) continue;
            Job j = plugin.jobs().get(params.substring(pre.length()));
            if (j == null) return "";
            PlayerData.Progress p = d.progress.getOrDefault(j.id, new PlayerData.Progress());
            return switch (pre) {
                case "level_" -> String.valueOf(p.level);
                case "xp_need_" -> String.valueOf(Math.round(plugin.work().need(p.level)));
                case "xp_" -> String.valueOf(Math.round(p.xp));
                default -> String.valueOf(p.prestige);
            };
        }
        return switch (params) {
            case "tag" -> tag(d).isEmpty() ? "" : Lang.legacy(tag(d));
            case "tag_mm" -> tag(d);
            case "tag_plain" -> Lang.plain(tag(d));
            case "tags" -> {
                List<String> out = new ArrayList<>();
                for (String id : d.active) if (plugin.jobs().containsKey(id)) out.add(tag(d, id));
                yield out.isEmpty() ? plugin.lang().raw("papi-sin-trabajo") : String.join("<gray>, ", out);
            }
            case "active" -> {
                List<String> names = new ArrayList<>();
                for (String id : d.active) { Job j = plugin.jobs().get(id); if (j != null) names.add(Lang.plain(j.name)); }
                yield names.isEmpty() ? "-" : String.join(", ", names);
            }
            case "active_count" -> String.valueOf(d.active.size());
            case "combo" -> Jobs.fmt(plugin.work().combo(d));
            case "fatigue" -> String.valueOf(Math.round(plugin.work().fatigue(d) * 100));
            case "earned_today" -> Jobs.money(d.earnedToday);
            case "pending" -> Jobs.money(d.pendingMoney);
            case "moment" -> {
                if (d.momentJob == null || System.currentTimeMillis() > d.momentUntil) yield "";
                Job j = plugin.jobs().get(d.momentJob);
                yield j == null || j.moment == null ? "" : Lang.plain(j.moment.name());
            }
            default -> null;
        };
    }

    /** El trabajo que eligió mostrar (o el primero activo), con su nivel y estrellas de prestigio. */
    String tag(PlayerData d) {
        return tag(d, !d.shown.isEmpty() && plugin.jobs().containsKey(d.shown) ? d.shown : d.active.isEmpty() ? null : d.active.get(0));
    }

    String tag(PlayerData d, String id) {
        Job j = id == null ? null : plugin.jobs().get(id);
        if (j == null) return "";
        PlayerData.Progress p = d.progress.getOrDefault(j.id, new PlayerData.Progress());
        String name = Lang.plain(j.name).replace(j.symbol, "").trim();
        return plugin.lang().raw("tag")
                .replace("{color}", j.color)
                .replace("{simbolo}", j.symbol)
                .replace("{nombre}", name)
                .replace("{nivel}", String.valueOf(p.level))
                .replace("{estrellas}", p.prestige > 0 ? "<gold>" + "★".repeat(p.prestige) : "");
    }

    private String top(String params) {
        // top_<categoría>_<n>_<name|value>; la categoría puede ser "general" o un id de trabajo
        String[] p = params.split("_");
        if (p.length != 4) return "";
        int pos;
        try { pos = Integer.parseInt(p[2]); } catch (NumberFormatException e) { return ""; }
        String cat = p[1].equals(Tops.GENERAL) ? Tops.GENERAL : plugin.jobs().containsKey(p[1]) ? p[1] : null;
        if (cat == null) return "";
        List<Tops.Entry> l = plugin.tops().get(cat);
        boolean name = p[3].equals("name");
        if (pos < 1 || pos > l.size()) return name ? "-" : "0";
        Tops.Entry e = l.get(pos - 1);
        if (name) return e.name();
        return cat.equals(Tops.GENERAL) ? String.valueOf(e.score()) : e.level() + (e.prestige() > 0 ? " " + "★".repeat(e.prestige()) : "");
    }
}
