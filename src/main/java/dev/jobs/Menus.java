package dev.jobs;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Todos los menús. Solo clics simples para que funcionen igual en Java y en Bedrock. */
final class Menus {
    private final Jobs plugin;

    Menus(Jobs plugin) { this.plugin = plugin; }

    private Lang lang() { return plugin.lang(); }

    private PlayerData data(Player p) { return plugin.work().data(p); }

    private static void click(Player p) { p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f); }

    static String bar(double value, double max, int len) {
        int filled = max <= 0 ? len : (int) Math.round(Math.min(1, value / max) * len);
        return "<green>" + "|".repeat(filled) + "<dark_gray>" + "|".repeat(len - filled);
    }

    String stars(int n) { return n <= 0 ? "" : "<gold>" + "★".repeat(n); }

    private List<Component> lines(List<String> mini) {
        List<Component> out = new ArrayList<>();
        for (String s : mini) out.add(Lang.parse(s));
        return out;
    }

    /** Nombre de un bloque, ítem o mob en el idioma del cliente de cada jugador. */
    Component thing(String key) {
        if (key.equals("*")) return Lang.parse(lang().raw("menu.pagos-cualquiera"));
        Material m = Material.matchMaterial(key);
        if (m != null) return Component.translatable(m.translationKey());
        try { return Component.translatable(org.bukkit.entity.EntityType.valueOf(key).translationKey()); }
        catch (IllegalArgumentException e) { return Component.text(WorkListener.pretty(key)); }
    }

    /** " + 4x Linterna + 2x Manzana dorada" */
    Component itemsText(List<Moment.ItemReward> items) {
        Component c = Component.empty();
        for (Moment.ItemReward r : items) c = c.append(Component.text(" + " + r.amount() + "x ")).append(thing(r.material().name()));
        return c;
    }

    private ItemStack back() { return Menu.item(Material.ARROW, lang().item("menu.volver"), List.of(), false); }

    // ------------------------------------------------------------------ principal

    void main(Player p) {
        PlayerData d = data(p);
        plugin.work().tickDay(d);
        Menu m = new Menu(5, lang().get("menu.titulo"));
        m.set(4, status(p, d), null);

        List<Job> jobs = new ArrayList<>(plugin.jobs().values());
        int[] slots = jobs.size() <= 6 ? new int[]{10, 11, 12, 14, 15, 16} : new int[]{10, 11, 12, 14, 15, 16, 19, 20, 21, 23, 24, 25};
        for (int i = 0; i < jobs.size() && i < slots.length; i++) {
            Job j = jobs.get(i);
            m.set(slots[i], jobItem(d, j, true), pl -> { click(pl); job(pl, j); });
        }

        Job dj = plugin.daily().job();
        if (dj != null) m.set(13, Menu.item(Material.CLOCK, lang().item("menu.bonus-nombre"),
                lang().itemList("menu.bonus-lore", "bonus", plugin.daily().text()), true), null);

        m.set(29, Menu.item(Material.WRITABLE_BOOK, lang().item("menu.encargos-nombre"), lang().itemList("menu.encargos-lore"), false),
                pl -> { click(pl); contracts(pl); });
        Community.Goal g = plugin.community().goal();
        m.set(31, Menu.item(Material.BEACON, lang().item("menu.comunidad-nombre"),
                lang().itemList("menu.comunidad-lore", "objetivo", g == null ? "-" : g.name(),
                        "barra", Lang.parse(bar(plugin.community().progress(), g == null ? 1 : g.amount(), 20))), plugin.community().completed()),
                pl -> { click(pl); community(pl); });
        m.set(33, Menu.item(Material.GOLDEN_HELMET, lang().item("menu.top-nombre"), lang().itemList("menu.top-lore"), false),
                pl -> { click(pl); top(pl, Tops.GENERAL); });

        String backCmd = plugin.getConfig().getString("boton-volver", "");
        if (backCmd != null && !backCmd.isBlank())
            m.set(40, back(), pl -> { click(pl); pl.closeInventory(); pl.performCommand(backCmd); });
        else m.set(40, Menu.item(Material.BARRIER, lang().item("menu.cerrar"), List.of(), false), Player::closeInventory);
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    private ItemStack status(Player p, PlayerData d) {
        Work w = plugin.work();
        List<String> names = new ArrayList<>();
        for (String id : d.active) { Job j = plugin.jobs().get(id); if (j != null) names.add(j.name); }
        String moment = "<gray>-";
        if (d.momentJob != null && System.currentTimeMillis() < d.momentUntil) {
            Job mj = plugin.jobs().get(d.momentJob);
            if (mj != null && mj.moment != null) moment = mj.moment.name();
        }
        double boost = plugin.community().boost();
        return Menu.item(Material.SUNFLOWER, lang().item("menu.jornada-nombre", "jugador", p.getName()),
                lang().itemList("menu.jornada-lore",
                        "activos", Lang.parse(names.isEmpty() ? "<gray>ninguno" : String.join("<gray>, ", names)),
                        "max", plugin.getConfig().getInt("max-trabajos", 2),
                        "racha", Jobs.fmt(w.combo(d)),
                        "cansancio", Math.round(w.fatigue(d) * 100),
                        "minutos", d.minutes,
                        "ganado", Jobs.money(d.earnedToday),
                        "pendiente", Jobs.money(d.pendingMoney),
                        "construcciones", w.pendingBuilds(p.getUniqueId()),
                        "momento", Lang.parse(moment),
                        "comunidad", Lang.parse(boost > 1 ? "<green>x" + Jobs.fmt(boost) : "<gray>-")), false);
    }

    private ItemStack jobItem(PlayerData d, Job j, boolean hint) {
        PlayerData.Progress pr = d.progress.getOrDefault(j.id, new PlayerData.Progress());
        Work w = plugin.work();
        boolean max = pr.level >= w.maxLevel();
        List<Component> lore = lines(j.description);
        lore.addAll(lang().itemList("menu.trabajo-lore",
                "nivel", pr.level, "max", w.maxLevel(),
                "estrellas", Lang.parse(stars(pr.prestige)),
                "barra", Lang.parse(max ? "<gold>NIVEL MÁXIMO" : bar(pr.xp, w.need(pr.level), 20)),
                "xp", Math.round(pr.xp), "xp-necesaria", Math.round(w.need(pr.level)),
                "mercado", Lang.parse(plugin.market().arrow(j.id)),
                "trabajadores", plugin.market().workers(j.id),
                "ganado", Jobs.money(pr.earned)));
        if (hint) lore.add(lang().item(d.has(j.id) ? "menu.estado-activo" : "menu.estado-inactivo"));
        return Menu.item(j.icon, Lang.parse(j.name + " " + stars(pr.prestige)), lore, d.has(j.id));
    }

    // ------------------------------------------------------------------ un trabajo

    void job(Player p, Job j) {
        PlayerData d = data(p);
        PlayerData.Progress pr = d.progress.getOrDefault(j.id, new PlayerData.Progress());
        Menu m = new Menu(5, lang().get("menu.trabajo-titulo", "trabajo", Lang.parse(j.name)));
        ItemStack head = jobItem(d, j, false);
        var meta = head.getItemMeta();
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
        lore.add(Component.empty());
        lore.add(lang().item(j.id.equals(d.shown) ? "menu.tag-actual" : "menu.tag-elegir"));
        meta.lore(lore);
        head.setItemMeta(meta);
        m.set(4, head, pl -> {
            PlayerData dd = data(pl);
            if (!dd.progress.containsKey(j.id) || j.id.equals(dd.shown)) return;
            dd.shown = j.id;
            dd.dirty = true;
            click(pl);
            lang().send(pl, "tag-cambiado", "trabajo", Lang.parse(j.name));
            job(pl, j);
        });

        int n = Math.min(7, j.tiers.size());
        int start = (9 - n) / 2;
        for (int i = 0; i < n; i++) {
            Job.Tier t = j.tiers.get(i);
            Character chosen = pr.talents.get(t.level());
            m.set(9 + start + i, talentItem(t, t.a(), chosen, pr.level), pl -> chooseTalent(pl, j, t, 'a'));
            m.set(18 + start + i, talentItem(t, t.b(), chosen, pr.level), pl -> chooseTalent(pl, j, t, 'b'));
        }

        boolean active = d.has(j.id);
        m.set(29, Menu.item(active ? Material.RED_DYE : Material.LIME_DYE,
                lang().item(active ? "menu.salir-nombre" : "menu.unirse-nombre"),
                lang().itemList(active ? "menu.salir-lore" : "menu.unirse-lore",
                        "minutos", plugin.getConfig().getInt("espera-cambio-minutos", 30),
                        "max", plugin.getConfig().getInt("max-trabajos", 2)), false),
                pl -> { click(pl); if (active) plugin.leave(pl, j); else plugin.join(pl, j); job(pl, j); });

        m.set(31, Menu.item(Material.BOOK, lang().item("menu.pagos-nombre"), paysLore(j), false), null);

        boolean canPrestige = pr.level >= plugin.work().maxLevel() && pr.prestige < plugin.getConfig().getInt("prestigio.maximo", 5);
        m.set(33, Menu.item(Material.NETHER_STAR, lang().item("menu.prestigio-nombre"),
                lang().itemList(canPrestige ? "menu.prestigio-lore-listo" : "menu.prestigio-lore",
                        "estrellas", Lang.parse(pr.prestige == 0 ? "<gray>ninguna" : stars(pr.prestige)),
                        "max", plugin.work().maxLevel(),
                        "bonus", Jobs.fmt(plugin.getConfig().getDouble("prestigio.bonus-por-estrella", 2))), canPrestige),
                pl -> { if (canPrestige) { click(pl); plugin.prestige(pl, j); job(pl, j); } });

        m.set(40, back(), pl -> { click(pl); main(pl); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    private ItemStack talentItem(Job.Tier t, Talent tal, Character chosen, int level) {
        List<Component> lore = lines(tal.lore());
        String state;
        boolean glow = false;
        if (chosen != null && tal.id().endsWith(String.valueOf(chosen))) { state = "menu.talento-elegido"; glow = true; }
        else if (chosen != null) state = "menu.talento-otro";
        else if (level < t.level()) state = "menu.talento-bloqueado";
        else state = "menu.talento-disponible";
        lore.add(Component.empty());
        lore.add(lang().item(state, "nivel", t.level()));
        Material icon = state.equals("menu.talento-otro") || state.equals("menu.talento-bloqueado") ? Material.GRAY_DYE : tal.icon();
        return Menu.item(icon, Lang.parse(tal.name()), lore, glow);
    }

    private void chooseTalent(Player p, Job j, Job.Tier t, char c) {
        PlayerData d = data(p);
        PlayerData.Progress pr = d.progress(j.id);
        if (pr.talents.containsKey(t.level())) return;
        if (pr.level < t.level()) { lang().send(p, "talento-bloqueado", "nivel", t.level()); return; }
        if (!d.confirm("talento:" + j.id + ":" + t.level() + c)) {
            lang().send(p, "talento-confirmar", "talento", Lang.parse(t.get(c).name()));
            click(p);
            return;
        }
        pr.talents.put(t.level(), c);
        d.dirty = true;
        lang().send(p, "talento-elegido", "talento", Lang.parse(t.get(c).name()));
        p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1, 1.2f);
        job(p, j);
    }

    private List<Component> paysLore(Job j) {
        List<Component> out = new ArrayList<>();
        for (var e : j.pays.entrySet()) {
            out.add(lang().item("menu.pagos-accion", "accion", lang().raw("acciones." + e.getKey().key)));
            List<Map.Entry<String, Job.Reward>> list = new ArrayList<>(e.getValue().entrySet());
            list.sort((a, b) -> Double.compare(b.getValue().money(), a.getValue().money()));
            int shown = 0;
            for (var r : list) {
                if (shown++ >= 8) { out.add(lang().item("menu.pagos-mas", "cantidad", list.size() - 8)); break; }
                out.add(lang().item("menu.pagos-linea", "cosa", thing(r.getKey()), "dinero", Jobs.money(r.getValue().money()), "xp", Jobs.fmt(r.getValue().xp())));
            }
        }
        if (j.pays(Job.Action.PLACE))
            out.add(lang().item("menu.pagos-construccion", "minutos", plugin.getConfig().getInt("constructor.segundos-en-pie", 300) / 60));
        if (j.moment != null) {
            out.add(Component.empty());
            out.add(lang().item("menu.pagos-momento", "momento", Lang.parse(j.moment.name())));
            out.add(Lang.parse("<gray>" + j.moment.message()));
        }
        return out;
    }

    // ------------------------------------------------------------------ encargos

    void contracts(Player p) {
        PlayerData d = data(p);
        Contracts cs = plugin.contracts();
        Menu m = new Menu(5, lang().get("menu.encargos-titulo"));
        long left = cs.untilRotation() / 60_000L;
        m.set(4, Menu.item(Material.WRITABLE_BOOK, lang().item("menu.encargos-nombre"),
                lang().itemList("menu.encargos-info", "horas", left / 60, "minutos", left % 60), false), null);
        if (d.active.isEmpty()) {
            m.set(22, Menu.item(Material.BARRIER, lang().item("menu.encargos-sin-trabajo"), List.of(), false), pl -> { click(pl); main(pl); });
        }
        int row = 1;
        for (String id : d.active) {
            Job j = plugin.jobs().get(id);
            if (j == null || row > 3) continue;
            int base = row * 9;
            m.set(base + 1, Menu.item(j.icon, Lang.parse(j.name), List.of(), false), null);
            PlayerData.Contract cur = d.contracts.get(j.id);
            List<Contracts.Template> offers = cs.offers(j.id);
            for (int i = 0; i < offers.size() && i < 4; i++) {
                Contracts.Template t = offers.get(i);
                boolean isCur = cur != null && cur.id.equals(t.id());
                boolean done = cs.done(d, t);
                String state = isCur ? "menu.encargo-en-curso" : done ? "menu.encargo-hecho" : cur != null ? "menu.encargo-ocupado" : "menu.encargo-aceptar";
                List<Component> lore = contractLore(t);
                lore.add(Component.empty());
                lore.add(lang().item(state));
                m.set(base + 3 + i, Menu.item(done ? Material.MAP : Material.PAPER, Lang.parse("<yellow>" + t.name()), lore, isCur),
                        pl -> { if (!isCur && !done && cur == null) { click(pl); cs.accept(pl, d, t); contracts(pl); } });
            }
            if (cur != null) {
                Contracts.Template t = cs.template(j.id, cur.id);
                if (t != null) {
                    long mins = Math.max(0, (cur.deadline - System.currentTimeMillis()) / 60_000L);
                    m.set(base + 8, Menu.item(Material.FILLED_MAP, lang().item("menu.encargo-actual", "encargo", t.name()),
                            lang().itemList("menu.encargo-actual-lore", "barra", Lang.parse(bar(cur.progress, t.amount(), 20)),
                                    "progreso", cur.progress, "total", t.amount(), "minutos", mins), true),
                            pl -> {
                                if (data(pl).confirm("cancelar:" + j.id)) { cs.cancel(pl, data(pl), j.id); contracts(pl); }
                                else lang().send(pl, "encargo-cancelar-confirmar");
                            });
                }
            }
            row += 2;
        }
        m.set(40, back(), pl -> { click(pl); main(pl); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    private List<Component> contractLore(Contracts.Template t) {
        Component names = Component.empty();
        int n = 0;
        for (String k : t.targets()) {
            if (n == 3) { names = names.append(Component.text(", …")); break; }
            names = names.append(n++ == 0 ? Component.empty() : Component.text(", ")).append(thing(k));
        }
        Component items = itemsText(t.items());
        List<Component> lore = lang().itemList("menu.encargo-lore",
                "accion", lang().raw("acciones." + t.action().key), "cantidad", t.amount(), "cosas", names,
                "minutos", t.minutes(), "dinero", Jobs.money(t.money()), "xp", Jobs.fmt(t.xp()), "items", items);
        if (t.night()) lore.add(lang().item("menu.encargo-noche"));
        return lore;
    }

    // ------------------------------------------------------------------ comunidad

    void community(Player p) {
        Community c = plugin.community();
        Community.Goal g = c.goal();
        Menu m = new Menu(3, lang().get("menu.comunidad-titulo"));
        if (g == null) {
            m.set(13, Menu.item(Material.BARRIER, lang().item("menu.comunidad-sin-objetivo"), List.of(), false), null);
        } else {
            long boostLeft = Math.max(0, (c.boostUntil() - System.currentTimeMillis()) / 60_000L);
            m.set(13, Menu.item(Material.BEACON, Lang.parse("<gold>" + g.name()),
                    lang().itemList(c.completed() ? "menu.comunidad-completa-lore" : "menu.comunidad-objetivo-lore",
                            "descripcion", g.description(),
                            "barra", Lang.parse(bar(c.progress(), g.amount(), 30)),
                            "progreso", c.progress(), "total", g.amount(),
                            "porcentaje", Math.min(100, Math.round(c.progress() * 100.0 / g.amount())),
                            "aporte", c.contribution(p.getUniqueId()), "minimo", c.minContribution(),
                            "x", Jobs.fmt(c.boostMultiplier()), "horas", c.boostHours(),
                            "restante", boostLeft / 60 + "h " + boostLeft % 60 + "m"), c.completed()), null);
            List<Component> top = new ArrayList<>();
            int i = 1;
            for (var e : c.top(5)) {
                PlayerData d = plugin.data().find(e.getKey());
                top.add(lang().item("menu.comunidad-top-linea", "puesto", i++, "jugador", d == null ? "?" : d.name, "cantidad", e.getValue()));
            }
            if (top.isEmpty()) top.add(lang().item("menu.comunidad-top-vacio"));
            m.set(11, Menu.item(Material.GOLD_INGOT, lang().item("menu.comunidad-top"), top, false), null);
            Component items = itemsText(Moment.ItemReward.list(c.rewardItems()));
            m.set(15, Menu.item(Material.CHEST, lang().item("menu.comunidad-premio"),
                    lang().itemList("menu.comunidad-premio-lore", "x", Jobs.fmt(c.boostMultiplier()), "horas", c.boostHours(),
                            "dinero", Jobs.money(c.rewardMoney()), "items", items, "minimo", c.minContribution()), false), null);
        }
        m.set(22, back(), pl -> { click(pl); main(pl); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    // ------------------------------------------------------------------ top

    void top(Player p, String category) {
        Menu m = new Menu(6, lang().get("menu.top-titulo"));
        int slot = 1;
        for (Job j : plugin.jobs().values()) {
            if (slot > 6) break;
            boolean sel = j.id.equals(category);
            m.set(slot++, Menu.item(j.icon, Lang.parse(j.name), lang().itemList("menu.top-categoria"), sel), pl -> { click(pl); top(pl, j.id); });
        }
        m.set(7, Menu.item(Material.EXPERIENCE_BOTTLE, lang().item("menu.top-general"), lang().itemList("menu.top-general-lore"), category.equals(Tops.GENERAL)),
                pl -> { click(pl); top(pl, Tops.GENERAL); });

        List<Tops.Entry> list = plugin.tops().get(category);
        int[] slots = {13, 21, 22, 23, 29, 30, 31, 32, 33, 40};
        Material[] mats = {Material.GOLD_BLOCK, Material.IRON_BLOCK, Material.COPPER_BLOCK};
        for (int i = 0; i < slots.length; i++) {
            if (i >= list.size()) {
                m.set(slots[i], Menu.item(Material.LIGHT_GRAY_STAINED_GLASS_PANE, lang().item("menu.top-vacio", "puesto", i + 1), List.of(), false), null);
                continue;
            }
            Tops.Entry e = list.get(i);
            m.set(slots[i], Menu.item(i < 3 ? mats[i] : Material.NAME_TAG,
                    lang().item("menu.top-puesto", "puesto", i + 1, "jugador", e.name(), "estrellas", Lang.parse(stars(e.prestige()))),
                    category.equals(Tops.GENERAL)
                            ? lang().itemList("menu.top-linea-general", "total", e.score())
                            : lang().itemList("menu.top-linea", "nivel", e.level(), "xp", Math.round(e.xp())), false), null);
        }
        int pos = plugin.tops().position(category, p.getUniqueId());
        m.set(49, Menu.item(Material.SUNFLOWER, lang().item("menu.top-tu-puesto", "puesto", pos == 0 ? "-" : "#" + pos), List.of(), false), null);
        m.set(45, back(), pl -> { click(pl); main(pl); });
        m.fill(Material.GRAY_STAINED_GLASS_PANE).open(p);
    }

    /** Refresca el menú si el jugador lo tiene abierto (por ejemplo, tras un cambio desde un comando). */
    void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
    }
}
