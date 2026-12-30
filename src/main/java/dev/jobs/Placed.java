package dev.jobs;

import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Marca bloques dentro de los datos del propio chunk, sin base de datos aparte:
 * "colocado" (lo puso un jugador o lo formó un generador: no paga al romperlo) y
 * "construido" (ya pagó al constructor: no vuelve a pagar en esa posición).
 * Se mantiene en memoria mientras el chunk está cargado y se escribe al descargarse o al guardar el mundo.
 */
final class Placed {
    private static final class Marks {
        final Set<Integer> placed = new HashSet<>();
        final Set<Integer> built = new HashSet<>();
        boolean dirty;
    }

    private record ChunkId(UUID world, long key) {}

    private final NamespacedKey placedKey;
    private final NamespacedKey builtKey;
    private final Map<ChunkId, Marks> cache = new HashMap<>();

    Placed(Jobs plugin) {
        placedKey = new NamespacedKey(plugin, "colocados");
        builtKey = new NamespacedKey(plugin, "construidos");
    }

    private static int pack(Block b) {
        return (b.getX() & 15) | ((b.getZ() & 15) << 4) | ((b.getY() + 2048) << 8);
    }

    private Marks marks(Chunk c) {
        ChunkId id = new ChunkId(c.getWorld().getUID(), c.getChunkKey());
        Marks m = cache.get(id);
        if (m == null) {
            m = new Marks();
            PersistentDataContainer pdc = c.getPersistentDataContainer();
            int[] a = pdc.get(placedKey, PersistentDataType.INTEGER_ARRAY);
            if (a != null) for (int v : a) m.placed.add(v);
            int[] b = pdc.get(builtKey, PersistentDataType.INTEGER_ARRAY);
            if (b != null) for (int v : b) m.built.add(v);
            cache.put(id, m);
        }
        return m;
    }

    boolean isPlaced(Block b) { return marks(b.getChunk()).placed.contains(pack(b)); }

    void setPlaced(Block b, boolean value) {
        Marks m = marks(b.getChunk());
        if (value ? m.placed.add(pack(b)) : m.placed.remove(pack(b))) m.dirty = true;
    }

    boolean isBuilt(Block b) { return marks(b.getChunk()).built.contains(pack(b)); }

    void setBuilt(Block b) {
        Marks m = marks(b.getChunk());
        if (m.built.add(pack(b))) m.dirty = true;
    }

    private static int[] toArray(Set<Integer> s) {
        int[] a = new int[s.size()];
        int i = 0;
        for (int v : s) a[i++] = v;
        return a;
    }

    private void write(Chunk c, Marks m) {
        PersistentDataContainer pdc = c.getPersistentDataContainer();
        if (m.placed.isEmpty()) pdc.remove(placedKey); else pdc.set(placedKey, PersistentDataType.INTEGER_ARRAY, toArray(m.placed));
        if (m.built.isEmpty()) pdc.remove(builtKey); else pdc.set(builtKey, PersistentDataType.INTEGER_ARRAY, toArray(m.built));
        m.dirty = false;
    }

    /** Al descargarse el chunk: se escribe y se suelta de memoria. */
    void unload(Chunk c) {
        Marks m = cache.remove(new ChunkId(c.getWorld().getUID(), c.getChunkKey()));
        if (m != null && m.dirty) write(c, m);
    }

    /** Antes de que el mundo se guarde (y al apagar). */
    void flush(World w) {
        for (Iterator<Map.Entry<ChunkId, Marks>> it = cache.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (w != null && !e.getKey().world.equals(w.getUID())) continue;
            if (!e.getValue().dirty) continue;
            World world = org.bukkit.Bukkit.getWorld(e.getKey().world);
            if (world == null) { it.remove(); continue; }
            long k = e.getKey().key;
            int x = (int) k, z = (int) (k >> 32);
            if (world.isChunkLoaded(x, z)) write(world.getChunkAt(x, z), e.getValue());
            else it.remove();
        }
    }
}
