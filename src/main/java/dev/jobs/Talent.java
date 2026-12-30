package dev.jobs;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/** Una de las dos opciones de un escalón de talentos. */
record Talent(String id, String name, List<String> lore, Material icon, Type type,
              double amount, Set<String> targets, String effect, int amplifier, int seconds) {

    enum Type {
        /** Efecto de poción mientras trabajás (efecto, nivel, segundos). */
        POCION,
        /** Probabilidad (cantidad, %) de duplicar lo que sueltan los objetivos. */
        DOBLE_DROP,
        /** % extra de dinero en este trabajo. */
        MAS_DINERO,
        /** % extra de experiencia en este trabajo. */
        MAS_XP,
        /** % extra de probabilidad de que salga el momento especial. */
        MAS_MOMENTOS,
        /** % menos de espera al pescar. */
        PESCA_RAPIDA,
        /** Probabilidad (%) de no gastar hambre mientras el trabajo está activo. */
        MENOS_HAMBRE
    }

    static Talent load(String id, ConfigurationSection s, Logger log) {
        if (s == null) return null;
        Type type;
        try { type = Type.valueOf(s.getString("tipo", "").toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { log.warning("Talento " + id + ": tipo desconocido " + s.getString("tipo")); return null; }
        double amount = s.getDouble("cantidad", s.getDouble("probabilidad", s.getDouble("porcentaje", 0)));
        return new Talent(id, Lang.text(s, "nombre", id), Lang.texts(s, "descripcion"),
                Job.material(s.getString("icono"), Material.BOOK), type, amount,
                Job.expandMixed(s.getStringList("objetivos")),
                s.getString("efecto", "haste").toLowerCase(Locale.ROOT), s.getInt("nivel", 0), s.getInt("segundos", 6));
    }
}
