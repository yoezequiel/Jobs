package dev.jobs;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Todos los jugadores quedan en memoria (son pocos y los tops los necesitan).
 * Se guardan solo los que cambiaron: se arma el texto en el hilo principal y se escribe a disco aparte.
 */
final class DataStore {
    private final Jobs plugin;
    private final File folder;
    private final File globalFile;
    private final Map<UUID, PlayerData> players = new HashMap<>();
    YamlConfiguration global = new YamlConfiguration();

    DataStore(Jobs plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "datos/jugadores");
        this.globalFile = new File(plugin.getDataFolder(), "datos/global.yml");
    }

    void loadAll() {
        folder.mkdirs();
        File[] files = folder.listFiles((d, n) -> n.endsWith(".yml"));
        if (files != null) for (File f : files) {
            try {
                UUID id = UUID.fromString(f.getName().substring(0, f.getName().length() - 4));
                players.put(id, PlayerData.load(id, YamlConfiguration.loadConfiguration(f)));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Archivo de jugador ignorado: " + f.getName());
            }
        }
        if (globalFile.exists()) global = YamlConfiguration.loadConfiguration(globalFile);
    }

    PlayerData get(UUID id, String name) {
        PlayerData d = players.computeIfAbsent(id, k -> new PlayerData(k, name));
        if (name != null && !name.equals(d.name)) { d.name = name; d.dirty = true; }
        return d;
    }

    PlayerData find(UUID id) { return players.get(id); }

    PlayerData byName(String name) {
        for (PlayerData d : players.values()) if (d.name.equalsIgnoreCase(name)) return d;
        return null;
    }

    Collection<PlayerData> all() { return players.values(); }

    /** Guarda lo que cambió. async=false solo al apagar. */
    void save(boolean async) {
        Map<File, String> out = new HashMap<>();
        for (PlayerData d : players.values()) {
            if (!d.dirty) continue;
            d.dirty = false;
            out.put(new File(folder, d.id + ".yml"), d.save().saveToString());
        }
        out.put(globalFile, global.saveToString());
        if (async) Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(out));
        else write(out);
    }

    private synchronized void write(Map<File, String> files) {
        folder.mkdirs();
        List<String> failed = new ArrayList<>();
        for (var e : files.entrySet()) {
            File f = e.getKey();
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            try {
                Files.writeString(tmp.toPath(), e.getValue(), StandardCharsets.UTF_8);
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ex) {
                failed.add(f.getName() + " (" + ex.getMessage() + ")");
            }
        }
        if (!failed.isEmpty()) plugin.getLogger().warning("No se pudieron guardar: " + String.join(", ", failed).toLowerCase(Locale.ROOT));
    }
}
