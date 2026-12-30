package dev.jobs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Mensajes en MiniMessage desde lang/<idioma>.yml (es o en). Los valores que vienen de jugadores entran como texto sin interpretar.
 * Los textos de trabajos, talentos, encargos y objetivos pueden ser un texto simple o uno por idioma: {es: "...", en: "..."}.
 */
final class Lang {
    static final MiniMessage MM = MiniMessage.miniMessage();
    static final List<String> CODES = List.of("es", "en");
    /** Idioma activo; lo usan también los cargadores de trabajos, encargos y comunidad. */
    static String code = "es";
    private final YamlConfiguration messages = new YamlConfiguration();
    private final YamlConfiguration fallback = new YamlConfiguration();

    static String normalize(String c) {
        if (c == null) return "es";
        c = c.toLowerCase(java.util.Locale.ROOT);
        return c.startsWith("en") || c.equals("ingles") || c.equals("inglés") || c.equals("english") ? "en" : "es";
    }

    Lang(Jobs plugin, String c) {
        code = normalize(c);
        String file = "lang/" + code + ".yml";
        File out = new File(plugin.getDataFolder(), file);
        if (!out.exists()) plugin.saveResource(file, false);
        try (var in = plugin.getResource(file)) {
            if (in != null) fallback.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            messages.load(out);
        } catch (Exception e) {
            plugin.getLogger().warning("No se pudo leer " + file + ": " + e.getMessage());
        }
    }

    /** Texto de configuración en el idioma activo: acepta "texto" o {es: ..., en: ...}. */
    static String text(org.bukkit.configuration.ConfigurationSection s, String key, String def) {
        if (s == null) return def;
        if (s.isConfigurationSection(key)) {
            var t = s.getConfigurationSection(key);
            String v = t.getString(code);
            return v != null ? v : t.getString("es", def);
        }
        return s.getString(key, def);
    }

    static List<String> texts(org.bukkit.configuration.ConfigurationSection s, String key) {
        if (s == null) return List.of();
        if (s.isConfigurationSection(key)) {
            var t = s.getConfigurationSection(key);
            List<String> v = t.getStringList(code);
            return v.isEmpty() ? t.getStringList("es") : v;
        }
        return s.getStringList(key);
    }

    /** Lo mismo para valores sueltos de listas de mapas (getMapList). */
    static String text(Object o) {
        if (o instanceof java.util.Map<?, ?> m) {
            Object v = m.get(code);
            return String.valueOf(v != null ? v : m.get("es"));
        }
        return String.valueOf(o);
    }

    /** Variables: pares nombre, valor. Los Component se insertan tal cual; el resto como texto plano. */
    static TagResolver vars(Object... kv) {
        List<TagResolver> list = new ArrayList<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String key = String.valueOf(kv[i]);
            Object v = kv[i + 1];
            list.add(v instanceof Component c ? Placeholder.component(key, c) : Placeholder.unparsed(key, String.valueOf(v)));
        }
        return TagResolver.resolver(list);
    }

    String raw(String key) {
        String v = messages.getString(key);
        return v != null ? v : fallback.getString(key, key);
    }

    List<String> rawList(String key) {
        List<String> v = messages.getStringList(key);
        return v.isEmpty() ? fallback.getStringList(key) : v;
    }

    Component get(String key, Object... kv) { return MM.deserialize(raw(key), vars(kv)); }

    Component item(String key, Object... kv) { return noItalic(get(key, kv)); }

    List<Component> itemList(String key, Object... kv) {
        TagResolver r = vars(kv);
        List<Component> out = new ArrayList<>();
        for (String s : rawList(key)) out.add(noItalic(MM.deserialize(s, r)));
        return out;
    }

    static Component parse(String mini) { return noItalic(MM.deserialize(mini)); }

    /** MiniMessage a texto con códigos & (y &#rrggbb), para plugins que no leen MiniMessage. */
    static String legacy(String mini) {
        return LegacyComponentSerializer.builder().character('&').hexColors().build().serialize(MM.deserialize(mini));
    }

    static String plain(String mini) { return MM.stripTags(mini); }

    static Component noItalic(Component c) {
        return c.decoration(TextDecoration.ITALIC) == TextDecoration.State.NOT_SET ? c.decoration(TextDecoration.ITALIC, false) : c;
    }

    void send(CommandSender to, String key, Object... kv) {
        to.sendMessage(get("prefijo").append(get(key, kv)));
    }
}
