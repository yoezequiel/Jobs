package dev.jobs;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

/** El momento especial de un trabajo: sale al azar mientras trabajás y dura unos segundos. */
record Moment(String name, String message, double chance, int seconds, double multiplier,
              boolean doubleDrops, boolean fastFishing, boolean markPrey, double preyMoney, double preyXp,
              String particle, String sound, List<ItemReward> rewards) {

    record ItemReward(Material material, int amount, double chance) {
        /** "MATERIAL cantidad probabilidad%" — la probabilidad es opcional (100 por defecto). */
        static ItemReward parse(String s) {
            String[] p = s.trim().split("\\s+");
            Material m = Job.material(p[0], null);
            if (m == null) return null;
            int amount = 1;
            double chance = 100;
            try {
                if (p.length > 1) amount = Integer.parseInt(p[1]);
                if (p.length > 2) chance = Double.parseDouble(p[2].replace("%", ""));
            } catch (NumberFormatException ignored) { }
            return new ItemReward(m, Math.max(1, amount), chance);
        }

        static List<ItemReward> list(List<String> raw) {
            List<ItemReward> out = new ArrayList<>();
            for (String s : raw) { ItemReward r = parse(s); if (r != null) out.add(r); }
            return out;
        }
    }

    static Moment load(ConfigurationSection s) {
        if (s == null) return null;
        return new Moment(Lang.text(s, "nombre", "Momento"), Lang.text(s, "mensaje", ""),
                s.getDouble("probabilidad", 0.3), s.getInt("segundos", 30), s.getDouble("multiplicador", 2),
                s.getBoolean("doble-drop"), s.getBoolean("pesca-rapida"), s.getBoolean("marcar-presa"),
                s.getDouble("presa-dinero", 0), s.getDouble("presa-xp", 0),
                s.getString("particula", ""), s.getString("sonido", ""),
                ItemReward.list(s.getStringList("recompensas")));
    }
}
