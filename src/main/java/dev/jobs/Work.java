package dev.jobs;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** El corazón del plugin: decide cuánto paga cada acción y aplica racha, mercado, cansancio, momentos y talentos. */
final class Work {
    private record Gain(Job job, double money, double xp) {}

    private record Build(UUID player, UUID world, int x, int y, int z, Material type, long at, List<Gain> gains) {}

    /** Último bloque que pagó, para saber si duplicar lo que suelta (el evento de drops llega después). */
    record LastBreak(UUID world, int x, int y, int z, String key, List<String> jobs) {}

    private final Jobs plugin;
    private final Random rnd = new Random();
    final NamespacedKey preyKey;
    final NamespacedKey noPayKey;

    private final Map<UUID, Integer> lookSig = new HashMap<>();
    private final Map<UUID, Long> lookChanged = new HashMap<>();
    private final Deque<Build> builds = new ArrayDeque<>();
    private final Set<String> pendingBuildPos = new HashSet<>();
    final Map<UUID, LastBreak> lastBreak = new HashMap<>();

    Work(Jobs plugin) {
        this.plugin = plugin;
        preyKey = new NamespacedKey(plugin, "presa");
        noPayKey = new NamespacedKey(plugin, "sin-pago");
    }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    // ------------------------------------------------------------------ quién puede cobrar

    boolean canWork(Player p) {
        GameMode g = p.getGameMode();
        if (g != GameMode.SURVIVAL && g != GameMode.ADVENTURE) return false;
        return !cfg().getStringList("mundos-desactivados").contains(p.getWorld().getName());
    }

    /** Quieto (sin mover la vista ni caminar) más de X segundos: no cobra. Corta granjas AFK de pesca y similares. */
    boolean idle(Player p) {
        Long t = lookChanged.get(p.getUniqueId());
        return t != null && System.currentTimeMillis() - t > cfg().getLong("afk.segundos-quieto", 90) * 1000L;
    }

    /** Cada 5 s: mira si cambió la vista o la posición de cada jugador, y cierra momentos vencidos. */
    void sample() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            int sig = java.util.Objects.hash(Math.round(l.getYaw() / 3), Math.round(l.getPitch() / 3), l.getBlockX(), l.getBlockY(), l.getBlockZ(), l.getWorld().getName());
            Integer old = lookSig.put(p.getUniqueId(), sig);
            if (old == null || old != sig) lookChanged.put(p.getUniqueId(), now);
            PlayerData d = plugin.data().find(p.getUniqueId());
            if (d != null && d.momentJob != null && now > d.momentUntil) {
                Job j = plugin.jobs().get(d.momentJob);
                d.momentJob = null;
                if (j != null && j.moment != null) p.sendActionBar(plugin.lang().get("momento-fin", "momento", Lang.parse(j.moment.name())));
            }
        }
    }

    void forget(Player p) {
        lookSig.remove(p.getUniqueId());
        lookChanged.remove(p.getUniqueId());
        lastBreak.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------------ jornada, racha y cansancio

    void tickDay(PlayerData d) {
        String today = plugin.today().toString();
        if (!today.equals(d.day)) {
            d.day = today;
            d.minutes = 0;
            d.minuteMark = 0;
            d.earnedToday = 0;
            d.dirty = true;
        }
    }

    private void countMinute(PlayerData d, long now) {
        tickDay(d);
        if (now - d.minuteMark >= 60_000L) { d.minutes++; d.minuteMark = now; d.dirty = true; }
    }

    double fatigue(PlayerData d) {
        tickDay(d);
        double full = cfg().getDouble("cansancio.minutos-completos", 60);
        double at = Math.max(full + 1, cfg().getDouble("cansancio.minutos-minimo", 180));
        double min = cfg().getDouble("cansancio.minimo", 0.3);
        if (d.minutes <= full) return 1;
        if (d.minutes >= at) return min;
        return 1 - (1 - min) * (d.minutes - full) / (at - full);
    }

    private double comboPoints(PlayerData d, long now) {
        double grace = cfg().getDouble("racha.segundos-gracia", 8) * 1000;
        double lost = Math.max(0, now - d.lastAction - grace) / 1000.0 * cfg().getDouble("racha.perdida-por-segundo", 4);
        return Math.max(0, d.comboPoints - lost);
    }

    double combo(PlayerData d) {
        double max = cfg().getDouble("racha.maximo", 1.5);
        double need = Math.max(1, cfg().getDouble("racha.acciones-para-maximo", 200));
        return 1 + (max - 1) * Math.min(1, comboPoints(d, System.currentTimeMillis()) / need);
    }

    private void bumpCombo(PlayerData d, long now) {
        double need = Math.max(1, cfg().getDouble("racha.acciones-para-maximo", 200));
        d.comboPoints = Math.min(need, comboPoints(d, now) + 1);
        d.lastAction = now;
    }

    // ------------------------------------------------------------------ talentos y momentos

    List<Talent> talents(PlayerData d, Job job) {
        PlayerData.Progress pr = d.progress.get(job.id);
        if (pr == null || pr.talents.isEmpty()) return List.of();
        List<Talent> out = new ArrayList<>();
        for (Job.Tier t : job.tiers) {
            Character c = pr.talents.get(t.level());
            if (c != null && t.get(c) != null) out.add(t.get(c));
        }
        return out;
    }

    double talentSum(PlayerData d, Job job, Talent.Type type) {
        double s = 0;
        for (Talent t : talents(d, job)) if (t.type() == type) s += t.amount();
        return s;
    }

    boolean momentActive(PlayerData d, Job job) {
        return job.id.equals(d.momentJob) && System.currentTimeMillis() < d.momentUntil;
    }

    private double momentMult(PlayerData d, Job job) {
        return momentActive(d, job) && job.moment != null ? job.moment.multiplier() : 1;
    }

    private void rollMoment(Player p, PlayerData d, Job job, Location at) {
        Moment m = job.moment;
        long now = System.currentTimeMillis();
        if (m == null || now < d.momentCooldownUntil || (d.momentJob != null && now < d.momentUntil)) return;
        double chance = m.chance() * (1 + talentSum(d, job, Talent.Type.MAS_MOMENTOS) / 100);
        if (rnd.nextDouble() * 100 >= chance) return;
        startMoment(p, d, job, at);
    }

    void startMoment(Player p, PlayerData d, Job job, Location at) {
        Moment m = job.moment;
        if (m == null) return;
        long now = System.currentTimeMillis();
        d.momentJob = job.id;
        d.momentUntil = now + m.seconds() * 1000L;
        d.momentCooldownUntil = d.momentUntil + cfg().getLong("momentos.espera-segundos", 120) * 1000L;
        p.showTitle(Title.title(Lang.parse(m.name()), Lang.parse(m.message()),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(2200), Duration.ofMillis(500))));
        if (!m.sound().isEmpty()) p.playSound(p.getLocation(), m.sound(), 1, 1);
        particle(at == null ? p.getLocation() : at, m.particle(), 40, 0.6);
        List<Moment.ItemReward> got = new ArrayList<>();
        for (Moment.ItemReward r : m.rewards()) if (rnd.nextDouble() * 100 < r.chance()) got.add(r);
        plugin.give(p, got);
        if (m.markPrey()) markPrey(p, job, m);
    }

    private void markPrey(Player p, Job job, Moment m) {
        Monster best = null;
        double bd = Double.MAX_VALUE;
        for (Entity e : p.getNearbyEntities(24, 12, 24)) {
            if (!(e instanceof Monster mo) || mo.isDead() || noPay(mo) || mo.getPersistentDataContainer().has(preyKey)) continue;
            double dd = e.getLocation().distanceSquared(p.getLocation());
            if (dd < bd) { bd = dd; best = mo; }
        }
        if (best == null) { plugin.lang().send(p, "presa-no-hay"); return; }
        Monster prey = best;
        boolean wasGlowing = prey.isGlowing();
        prey.setGlowing(true);
        prey.getPersistentDataContainer().set(preyKey, PersistentDataType.STRING, p.getUniqueId() + "|" + job.id);
        plugin.lang().send(p, "presa-marcada", "mob", Component.translatable(prey.getType().translationKey()));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!prey.isValid()) return;
            prey.getPersistentDataContainer().remove(preyKey);
            if (!wasGlowing) prey.setGlowing(false);
        }, Math.max(20, m.seconds() * 20L));
    }

    /** Si el mob muerto era la presa marcada de este jugador, paga el extra. */
    void preyKilled(Player killer, LivingEntity dead) {
        String tag = dead.getPersistentDataContainer().get(preyKey, PersistentDataType.STRING);
        if (tag == null) return;
        String[] s = tag.split("\\|");
        if (s.length != 2 || !s[0].equals(killer.getUniqueId().toString())) return;
        Job job = plugin.jobs().get(s[1]);
        if (job == null || job.moment == null) return;
        PlayerData d = data(killer);
        double boost = plugin.community().boost();
        credit(killer, d, job, null, null, job.moment.preyMoney() * boost, job.moment.preyXp() * boost, 0, dead.getLocation());
        plugin.lang().send(killer, "presa-cazada", "dinero", Jobs.money(job.moment.preyMoney() * boost));
        killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
    }

    boolean noPay(Entity e) { return e.getPersistentDataContainer().has(noPayKey); }

    /** ¿Se duplica lo que soltó esta acción? Por el momento especial o por un talento de doble drop. */
    boolean doubleDrop(Player p, String key, List<String> jobs) {
        PlayerData d = plugin.data().find(p.getUniqueId());
        if (d == null) return false;
        for (String id : jobs) {
            Job job = plugin.jobs().get(id);
            if (job == null) continue;
            if (momentActive(d, job) && job.moment != null && job.moment.doubleDrops()) return true;
            for (Talent t : talents(d, job))
                if (t.type() == Talent.Type.DOBLE_DROP && Job.matches(t.targets(), key) && rnd.nextDouble() * 100 < t.amount()) return true;
        }
        return false;
    }

    /** Factor para el tiempo de espera al pescar (1 = normal). */
    double fishingFactor(Player p) {
        PlayerData d = plugin.data().find(p.getUniqueId());
        if (d == null) return 1;
        double f = 1;
        for (String id : d.active) {
            Job job = plugin.jobs().get(id);
            if (job == null || !job.pays(Job.Action.FISH)) continue;
            f *= Math.max(0.2, 1 - talentSum(d, job, Talent.Type.PESCA_RAPIDA) / 100);
            if (momentActive(d, job) && job.moment != null && job.moment.fastFishing()) f *= 0.35;
        }
        return f;
    }

    double hungerSaveChance(Player p) {
        PlayerData d = plugin.data().find(p.getUniqueId());
        if (d == null) return 0;
        double c = 0;
        for (String id : d.active) {
            Job job = plugin.jobs().get(id);
            if (job != null) c += talentSum(d, job, Talent.Type.MENOS_HAMBRE);
        }
        return Math.min(90, c);
    }

    private void potions(Player p, PlayerData d, Job job) {
        for (Talent t : talents(d, job)) {
            if (t.type() != Talent.Type.POCION) continue;
            PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(t.effect()));
            if (type == null) continue;
            PotionEffect cur = p.getPotionEffect(type);
            if (cur != null && (cur.getAmplifier() > t.amplifier() || cur.getDuration() > 40)) continue;
            p.addPotionEffect(new PotionEffect(type, t.seconds() * 20, t.amplifier(), true, false, true));
        }
    }

    static void particle(Location at, String name, int count, double spread) {
        if (name == null || name.isEmpty() || at.getWorld() == null) return;
        try {
            Particle pt = Particle.valueOf(name.toUpperCase(Locale.ROOT));
            if (pt.getDataType() != Void.class) return;
            at.getWorld().spawnParticle(pt, at.clone().add(0.5, 0.5, 0.5), count, spread, spread, spread, 0.02);
        } catch (IllegalArgumentException ignored) { }
    }

    /** Avisa (como mucho cada 10 s) que no cobra por estar quieto. */
    private void idleNotice(Player p, PlayerData d) {
        long now = System.currentTimeMillis();
        if (now - d.lastBar < 10_000L) return;
        d.lastBar = now;
        p.sendActionBar(plugin.lang().get("afk-sin-pago"));
    }

    // ------------------------------------------------------------------ cálculo y cobro

    PlayerData data(Player p) { return plugin.data().get(p.getUniqueId(), p.getName()); }

    private Gain gain(PlayerData d, Job job, String key, Job.Reward r, int amount) {
        double combo = combo(d);
        double common = combo * plugin.daily().mult(job, key) * momentMult(d, job) * plugin.community().boost();
        PlayerData.Progress pr = d.progress(job.id);
        double money = r.money() * amount * common * plugin.market().get(job.id) * fatigue(d)
                * (1 + talentSum(d, job, Talent.Type.MAS_DINERO) / 100)
                * (1 + pr.prestige * cfg().getDouble("prestigio.bonus-por-estrella", 2) / 100);
        double xp = r.xp() * amount * common * (1 + talentSum(d, job, Talent.Type.MAS_XP) / 100);
        return new Gain(job, money, xp);
    }

    /**
     * Una acción del jugador (romper, cosechar, matar, pescar, criar). Devuelve los trabajos que pagaron.
     * La construcción va por {@link #place} porque paga más tarde.
     */
    List<String> act(Player p, Job.Action a, String key, Location at, int amount) {
        if (!canWork(p)) return List.of();
        PlayerData d = data(p);
        if (d.active.isEmpty()) return List.of();
        if (idle(p)) { idleNotice(p, d); return List.of(); }
        long now = System.currentTimeMillis();
        List<String> paid = new ArrayList<>(2);
        for (String id : d.active) {
            Job job = plugin.jobs().get(id);
            if (job == null) continue;
            Job.Reward r = job.reward(a, key);
            if (r == null) continue;
            Gain g = gain(d, job, key, r, amount);
            credit(p, d, job, a, key, g.money, g.xp, amount, at);
            potions(p, d, job);
            rollMoment(p, d, job, at);
            paid.add(job.id);
        }
        if (!paid.isEmpty()) {
            bumpCombo(d, now);
            countMinute(d, now);
            bar(p, d, plugin.jobs().get(paid.get(0)));
        }
        return paid;
    }

    /** Suma el dinero a lo pendiente, la experiencia al trabajo y el avance a encargos y comunidad. */
    void credit(Player p, PlayerData d, Job job, Job.Action a, String key, double money, double xp, int amount, Location at) {
        d.pendingMoney += money;
        d.pendingMoneyByJob.merge(job.id, money, Double::sum);
        d.pendingXp.merge(job.id, xp, Double::sum);
        d.lastJobAction.put(job.id, System.currentTimeMillis());
        PlayerData.Progress pr = d.progress(job.id);
        pr.actions += amount;
        d.dirty = true;
        addXp(p, d, job, xp);
        if (a != null) {
            plugin.contracts().progress(p, d, job, a, key, amount);
            plugin.community().progress(p, d, job, a, key, amount);
        }
        if (at != null && (pr.level >= maxLevel() || pr.prestige > 0)) particle(at, job.masterParticle, 6, 0.3);
    }

    // ------------------------------------------------------------------ construcción: paga si sigue en pie

    void place(Player p, Block b) {
        if (!canWork(p)) return;
        PlayerData d = data(p);
        if (d.active.isEmpty()) return;
        if (idle(p)) { idleNotice(p, d); return; }
        String key = b.getType().name();
        List<Gain> gains = new ArrayList<>(1);
        for (String id : d.active) {
            Job job = plugin.jobs().get(id);
            if (job == null) continue;
            Job.Reward r = job.reward(Job.Action.PLACE, key);
            if (r != null) gains.add(gain(d, job, key, r, 1));
        }
        if (gains.isEmpty() || plugin.placed().isBuilt(b)) return;
        String pos = b.getWorld().getUID() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
        if (!pendingBuildPos.add(pos)) return;
        long now = System.currentTimeMillis();
        builds.add(new Build(p.getUniqueId(), b.getWorld().getUID(), b.getX(), b.getY(), b.getZ(), b.getType(), now, gains));
        for (Gain g : gains) {
            d.lastJobAction.put(g.job.id, now);
            potions(p, d, g.job);
            rollMoment(p, d, g.job, b.getLocation());
        }
        bumpCombo(d, now);
        countMinute(d, now);
        bar(p, d, gains.get(0).job);
    }

    /** Cada 10 s: paga las construcciones que siguen en pie después del tiempo configurado. */
    void tickBuilds() {
        long stand = cfg().getLong("constructor.segundos-en-pie", 300) * 1000L;
        long now = System.currentTimeMillis();
        while (!builds.isEmpty() && now - builds.peek().at >= stand) {
            Build b = builds.poll();
            pendingBuildPos.remove(b.world + ":" + b.x + ":" + b.y + ":" + b.z);
            World w = Bukkit.getWorld(b.world);
            if (w == null || !w.isChunkLoaded(b.x >> 4, b.z >> 4)) continue;
            Block block = w.getBlockAt(b.x, b.y, b.z);
            if (block.getType() != b.type || plugin.placed().isBuilt(block)) continue;
            plugin.placed().setBuilt(block);
            Player p = Bukkit.getPlayer(b.player);
            if (p == null) continue;
            PlayerData d = data(p);
            for (Gain g : b.gains) credit(p, d, g.job, Job.Action.PLACE, b.type.name(), g.money, g.xp, 1, null);
        }
    }

    int pendingBuilds(UUID id) {
        int n = 0;
        for (Build b : builds) if (b.player.equals(id)) n++;
        return n;
    }

    // ------------------------------------------------------------------ niveles

    int maxLevel() { return Math.max(2, cfg().getInt("nivel-maximo", 50)); }

    double need(int level) {
        return Math.round(cfg().getDouble("xp.base", 100) * Math.pow(level, cfg().getDouble("xp.exponente", 1.35)));
    }

    void addXp(Player p, PlayerData d, Job job, double xp) {
        PlayerData.Progress pr = d.progress(job.id);
        if (pr.level >= maxLevel()) { pr.xp = 0; return; }
        pr.xp += xp;
        d.dirty = true;
        while (pr.level < maxLevel() && pr.xp >= need(pr.level)) {
            pr.xp -= need(pr.level);
            pr.level++;
            levelUp(p, d, job, pr.level);
        }
        if (pr.level >= maxLevel()) pr.xp = 0;
    }

    private void levelUp(Player p, PlayerData d, Job job, int level) {
        p.showTitle(Title.title(plugin.lang().get("nivel-titulo", "trabajo", Lang.parse(job.name), "nivel", level),
                plugin.lang().get("nivel-sub", "trabajo", Lang.parse(job.name), "nivel", level),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(600))));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1, 1);
        double money = level * cfg().getDouble("recompensas-nivel.dinero-por-nivel", 2);
        if (money > 0) plugin.deposit(p, money);
        plugin.lang().send(p, "nivel-sube", "trabajo", Lang.parse(job.name), "nivel", level, "dinero", Jobs.money(money));
        ConfigurationSection h = cfg().getConfigurationSection("recompensas-nivel.hitos." + level);
        if (h != null) {
            plugin.give(p, Moment.ItemReward.list(h.getStringList("items")));
            for (String c : h.getStringList("comandos"))
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("{jugador}", p.getName()).replace("{trabajo}", job.id).replace("{nivel}", String.valueOf(level)));
            String msg = Lang.text(h, "mensaje", null);
            if (msg != null && !msg.isEmpty()) p.sendMessage(plugin.lang().get("prefijo").append(Lang.parse(msg)));
        }
        if (job.tier(level) != null) plugin.lang().send(p, "talento-disponible", "trabajo", Lang.parse(job.name));
        if (level >= maxLevel()) {
            Bukkit.broadcast(plugin.lang().get("prefijo").append(plugin.lang().get("nivel-maximo-global", "jugador", p.getName(), "trabajo", Lang.parse(job.name))));
            plugin.lang().send(p, "nivel-maximo-info");
        }
    }

    // ------------------------------------------------------------------ cobro periódico y barra

    private void bar(Player p, PlayerData d, Job job) {
        long now = System.currentTimeMillis();
        if (now - d.lastBar < 1500) return;
        d.lastBar = now;
        Component moment = Component.empty();
        if (d.momentJob != null && now < d.momentUntil) {
            Job mj = plugin.jobs().get(d.momentJob);
            if (mj != null && mj.moment != null)
                moment = plugin.lang().get("barra-momento", "momento", Lang.parse(mj.moment.name()), "segundos", (d.momentUntil - now) / 1000 + 1);
        }
        p.sendActionBar(plugin.lang().get("barra", "trabajo", Lang.parse(job.name), "racha", Jobs.fmt(combo(d)),
                "pendiente", Jobs.money(d.pendingMoney), "momento", moment));
    }

    /** Deposita lo pendiente. Se llama cada N segundos y al desconectarse. */
    void payout(Player p, PlayerData d, boolean quiet) {
        if (d.pendingMoney <= 0.0001 && d.pendingXp.isEmpty()) return;
        double money = Math.round(d.pendingMoney * 100) / 100.0;
        if (money > 0 && !plugin.deposit(p, money)) return; // sin economía: queda pendiente
        tickDay(d);
        d.earnedToday += money;
        for (var e : d.pendingMoneyByJob.entrySet()) d.progress(e.getKey()).earned += e.getValue();
        if (!quiet && p.isOnline()) {
            StringBuilder xp = new StringBuilder();
            for (var e : d.pendingXp.entrySet()) {
                Job j = plugin.jobs().get(e.getKey());
                if (j == null || e.getValue() < 0.5) continue;
                if (!xp.isEmpty()) xp.append("  ");
                xp.append(j.symbol).append(" +").append(Math.round(e.getValue())).append(" xp");
            }
            p.sendActionBar(plugin.lang().get("cobro", "dinero", Jobs.money(money), "xp", xp.toString()));
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.4f);
        }
        d.pendingMoney = 0;
        d.pendingMoneyByJob.clear();
        d.pendingXp.clear();
        d.dirty = true;
    }

    void payoutAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().find(p.getUniqueId());
            if (d != null) payout(p, d, false);
        }
    }
}
