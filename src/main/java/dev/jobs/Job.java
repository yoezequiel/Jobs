package dev.jobs;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Un trabajo leído de trabajos.yml: qué paga, sus talentos, su momento especial y sus bonus del día. */
final class Job {
    enum Action {
        BREAK("romper"), HARVEST("cosechar"), PLACE("colocar"), KILL("matar"), FISH("pescar"), BREED("criar");
        final String key;
        Action(String key) { this.key = key; }

        static Action parse(String s) {
            for (Action a : values()) if (a.key.equalsIgnoreCase(s) || a.name().equalsIgnoreCase(s)) return a;
            return null;
        }

        boolean entities() { return this == KILL || this == BREED; }
    }

    record Reward(double money, double xp) {}

    record Tier(int level, Talent a, Talent b) {
        Talent get(char c) { return c == 'a' ? a : c == 'b' ? b : null; }
    }

    record Bonus(String name, Set<String> targets) {}

    final String id;
    final String name;
    final String symbol;
    final String color;
    final Material icon;
    final List<String> description;
    final List<String> aliases = new ArrayList<>();
    final Map<Action, Map<String, Reward>> pays = new EnumMap<>(Action.class);
    final List<Tier> tiers = new ArrayList<>();
    final Moment moment;
    final String masterParticle;
    final List<Bonus> dailyOptions = new ArrayList<>();

    Job(String id, ConfigurationSection s, Logger log) {
        this.id = id;
        this.name = Lang.text(s, "nombre", id);
        this.symbol = s.getString("simbolo", "•");
        this.color = s.getString("color", "#ffffff");
        this.icon = material(s.getString("icono"), Material.BOOK);
        this.description = Lang.texts(s, "descripcion");
        for (String a : s.getStringList("alias")) aliases.add(a.toLowerCase(Locale.ROOT));
        this.masterParticle = s.getString("particula-maestro", "");

        ConfigurationSection p = s.getConfigurationSection("pagos");
        if (p != null) for (String ak : p.getKeys(false)) {
            Action a = Action.parse(ak);
            ConfigurationSection rs = p.getConfigurationSection(ak);
            if (a == null || rs == null) { log.warning("[" + id + "] acción desconocida en pagos: " + ak); continue; }
            Map<String, Reward> out = new HashMap<>();
            Map<String, Reward> exact = new HashMap<>();
            for (String k : rs.getKeys(false)) {
                List<Double> v = rs.getDoubleList(k);
                Reward r = new Reward(v.isEmpty() ? rs.getDouble(k) : v.get(0), v.size() > 1 ? v.get(1) : 0);
                String key = k.toUpperCase(Locale.ROOT);
                if (key.equals("*")) out.put("*", r);
                else if (key.contains("*")) for (String m : expand(List.of(key), a.entities())) out.put(m, r);
                else exact.put(key, r);
            }
            out.putAll(exact); // lo exacto manda sobre los comodines
            pays.put(a, out);
        }

        ConfigurationSection t = s.getConfigurationSection("talentos");
        if (t != null) for (String lv : t.getKeys(false)) {
            int level;
            try { level = Integer.parseInt(lv); } catch (NumberFormatException e) { continue; }
            Talent a = Talent.load(lv + "a", t.getConfigurationSection(lv + ".a"), log);
            Talent b = Talent.load(lv + "b", t.getConfigurationSection(lv + ".b"), log);
            if (a != null && b != null) tiers.add(new Tier(level, a, b));
        }
        tiers.sort((x, y) -> Integer.compare(x.level, y.level));

        this.moment = Moment.load(s.getConfigurationSection("momento"));

        for (Map<?, ?> m : s.getMapList("bonus-del-dia")) {
            Object n = m.get("nombre");
            Object o = m.get("objetivos");
            if (n == null || !(o instanceof List<?> l)) continue;
            List<String> keys = l.stream().map(String::valueOf).toList();
            dailyOptions.add(new Bonus(Lang.text(n), expandMixed(keys)));
        }
    }

    Reward reward(Action a, String key) {
        Map<String, Reward> m = pays.get(a);
        if (m == null) return null;
        Reward r = m.get(key);
        return r != null ? r : m.get("*");
    }

    boolean pays(Action a) { return pays.containsKey(a); }

    Tier tier(int level) {
        for (Tier t : tiers) if (t.level == level) return t;
        return null;
    }

    // --- utilidades para nombres de bloques, ítems y entidades con comodines ---

    static Material material(String name, Material def) {
        if (name == null) return def;
        Material m = Material.matchMaterial(name);
        return m != null ? m : def;
    }

    /** Expande comodines como "*_LOG" contra los materiales o entidades que existen en esta versión. */
    static Set<String> expand(Collection<String> keys, boolean entities) {
        Set<String> out = new LinkedHashSet<>();
        for (String raw : keys) {
            String k = raw.toUpperCase(Locale.ROOT);
            if (!k.contains("*")) { out.add(k); continue; }
            if (k.equals("*")) { out.add("*"); continue; }
            Pattern p = Pattern.compile(Pattern.quote(k).replace("*", "\\E.*\\Q"));
            if (entities) { for (EntityType e : EntityType.values()) if (p.matcher(e.name()).matches()) out.add(e.name()); }
            else for (Material m : Material.values()) if (!m.isLegacy() && p.matcher(m.name()).matches()) out.add(m.name());
        }
        return out;
    }

    /** Para listas que pueden mezclar bloques y entidades (bonus, encargos, objetivos). */
    static Set<String> expandMixed(Collection<String> keys) {
        Set<String> out = new LinkedHashSet<>(expand(keys, false));
        out.addAll(expand(keys, true));
        out.removeIf(k -> k.contains("*") && !k.equals("*"));
        return out;
    }

    static boolean matches(Set<String> targets, String key) {
        return targets.contains("*") || targets.contains(key);
    }
}
