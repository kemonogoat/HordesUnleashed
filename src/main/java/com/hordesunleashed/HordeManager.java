package com.hordesunleashed;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Ciclo de la horda: aviso, inicio, oleadas, fin, regeneración. */
public final class HordeManager {
    public static ServerLevel ow;
    public static HordaData data;
    public static int breakBudget;

    private static ServerBossEvent bar;
    private static long tick;
    /** maxspawn alcanzado: la siguiente oleada espera a que maten mobs. */
    private static boolean paused;
    private static long lastWaveTick = Long.MIN_VALUE / 2;
    /** tick en que se limpió la última oleada (todos sus mobs muertos), -1 = no limpia */
    private static long clearedAt = -1;
    /** separacion minima entre oleadas atrasadas que salen seguidas al liberarse espacio (5 s) */
    private static final int GAP = 100;
    private static final RandomSource RNG = RandomSource.create();
    private static final ArrayDeque<Pending> QUEUE = new ArrayDeque<>();
    /** Mobs apareciendo: 1,5 s de almas saliendo del suelo antes de que salga el mob. */
    private static final List<Rise> RISING = new ArrayList<>();
    private static final int RISE_TICKS = 30, SPAWN_EVERY = 10;   // 2 mobs por segundo

    private static final class Rise {
        final HordaConfig.MobCfg cfg;
        final UUID player;
        final Vec3 pos;
        int t;
        Rise(HordaConfig.MobCfg cfg, UUID player, Vec3 pos) { this.cfg = cfg; this.player = player; this.pos = pos; }
    }

    private record Pending(HordaConfig.MobCfg cfg, UUID player, double dist) {}

    /** Config de la horda que manda en la oleada actual (orquesta) -> romper, distancia, maxspawn... */
    private static HordaConfig cur = HordaConfig.C;
    /** Presets de la orquesta ya leídos (se vacía al cambiar la config y cada 10 s). */
    private static final java.util.Map<String, HordaConfig> STAGE = new java.util.HashMap<>();

    /** Una oleada concreta: de qué horda sale, qué número de oleada es DENTRO de esa horda y si abre un tramo nuevo. */
    public record Slot(HordaConfig cfg, int local, int seg, boolean segStart) {}

    private static HordaConfig preset(String name) {
        HordaConfig c = HordaConfig.C;
        if (name == null || name.isBlank()) return c;
        return STAGE.computeIfAbsent(name, k -> {
            String t = HordaStore.presets().get(k);
            if (t == null) { HordeEquip.warn("horda \"" + k + "\" de la orquesta (no existe: se usa la cargada)"); return c; }
            try { return HordaConfig.parse(t); }
            catch (Exception e) { HordeEquip.warn("horda \"" + k + "\" de la orquesta (" + e.getMessage() + ")"); return c; }
        });
    }

    private static int duration() { return HordaConfig.C.duracion(); }

    /** Oleadas de un tramo: de "from" a "to" (0 = hasta la última de esa horda). */
    private static int segLen(HordaConfig.Stage st) {
        HordaConfig h = preset(st.preset);
        int last = st.to > 0 ? st.to : h.oleadasEn(duration());
        return Math.max(1, last - st.from + 1);
    }

    /** Orquesta apocalipsis aplicada (o null si no hay o no existe). */
    public static HordaConfig apocCfg() {
        String n = HordaConfig.C.apocNombre;
        if (n == null || n.isBlank()) return null;
        HordaConfig a = STAGE.computeIfAbsent("\u0000apoc/" + n, k -> {
            String t = HordaStore.presets("orch").get(n);
            try { return t == null ? null : HordaConfig.parse(t); } catch (Exception e) { return null; }
        });
        return a == null || a.etapas.isEmpty() ? null : a;
    }

    private static List<HordaConfig.Stage> etapas() {
        if (data != null && data.active && data.apoc) { HordaConfig a = apocCfg(); return a == null ? List.of() : a.etapas; }
        return HordaConfig.C.orquesta ? HordaConfig.C.etapas : List.of();
    }

    private static boolean orchestrated() { return !etapas().isEmpty(); }

    private static boolean apocNow() { return data != null && data.active && data.apoc; }

    /** maxspawn de una horda (x2 en apocalipsis). */
    private static int cap(HordaConfig h) { return apocNow() ? h.maxSpawn * 2 : h.maxSpawn; }

    /** Total de oleadas de la horda aplicada (individual u orquestada). */
    public static int totalWaves() {
        if (!orchestrated()) return HordaConfig.C.oleadasEn(duration());
        int n = 0;
        for (HordaConfig.Stage st : etapas()) n += segLen(st);
        return Math.max(1, n);
    }

    /** Oleada global n (1..) -> horda, oleada local y tramo. */
    public static Slot slot(int n) {
        if (!orchestrated()) return new Slot(HordaConfig.C, Math.max(1, n), 0, false);
        int acc = 0, i = 0;
        List<HordaConfig.Stage> et = etapas();
        for (HordaConfig.Stage st : et) {
            int len = segLen(st);
            if (n <= acc + len) return new Slot(preset(st.preset), st.from + (n - acc) - 1, i, n == acc + 1);
            acc += len;
            i++;
        }
        HordaConfig.Stage last = et.get(et.size() - 1);
        return new Slot(preset(last.preset), last.from + segLen(last) - 1, et.size() - 1, false);
    }

    public static HordaConfig stageCfg(int wave) { HordaConfig h = slot(wave).cfg(); return h.mobs.isEmpty() ? HordaConfig.C : h; }

    private HordeManager() {}

    public static void init(MinecraftServer s) {
        clearedAt = -1;
        STAGE.clear();
        cur = HordaConfig.C;
        paused = false;
        lastWaveTick = Long.MIN_VALUE / 2;
        ow = s.overworld();
        data = HordaData.get(ow);
        QUEUE.clear();
        RISING.clear();
        HordeMobs.clear();
        SkyFx.init(s);
        bar = null;
        if (data.active) createBar();
    }

    public static void shutdown() {
        if (bar != null) bar.removeAllPlayers();
        bar = null;
        QUEUE.clear();
        RISING.clear();
        HordeMobs.clear();
        ow = null;
        data = null;
    }

    /** La config cambió (GUI o archivo): la horda activa toma los valores nuevos al momento. */
    public static void onConfigChanged() {
        STAGE.clear();
        cur = HordaConfig.C;
        if (ow == null || data == null || !data.active) return;
        HordaConfig c = HordaConfig.C;
        data.totalWaves = Math.max(data.wavesDone, totalWaves());
        if (!data.apoc) data.endAbs = data.startAbs + (c.orquesta && !c.etapas.isEmpty()
                ? HordaConfig.span(c.orqInicio >= 0 ? c.orqInicio : c.inicioTick, c.orqFin >= 0 ? c.orqFin : c.finTick) : c.duracion());
        data.setDirty();
        if (bar != null) {
            bar.setDarkenScreen(c.oscurecer);
            bar.setCreateWorldFog(c.oscurecer);
        }
        updateBarName();
        HordaConfig.LOG.info("[Hordes Unleashed] Config nueva aplicada a la horda activa ({} oleadas)", data.totalWaves);
    }

    public static boolean canBreak() {
        return data != null && data.active && cur.romper;
    }

    public static void tick(MinecraftServer s) {
        if (ow == null || data == null) return;
        HordaConfig c = HordaConfig.C;
        tick++;
        breakBudget = c.bloquesPorTick;
        long t = ow.getDayTime();

        if (tick % 10 == 0) schedule(t, c);
        if (data.active) activeTick(t, c);
        spawnQueued(c);
        HordeMobs.tick(ow, tick);
        SkyFx.tick(ow, data.active && c.ambiente, data.apoc);
        if (tick % 20 == 0) syncBar();
    }

    // ---------------- calendario ----------------

    public static boolean isHordeDay(long d, HordaConfig c) {
        return d >= c.primerDia && (d - c.primerDia) % c.cadaDias == 0;
    }

    /** Lo que toca un día: tipo (0 horda individual, 1 orquesta, 2 apocalipsis), tick de inicio y duración. */
    private record Plan(int kind, int startTick, long dur) {}

    private static Plan planFor(long d, HordaConfig c) {
        if (!c.activar) return null;
        HordaConfig a = apocCfg();
        if (a != null && d >= c.apocPrimer && (d - c.apocPrimer) % c.apocCada == 0) {
            int ini = a.orqInicio >= 0 ? a.orqInicio : c.inicioTick;
            return new Plan(2, ini, 1_000_000_000_000L);   // apocalipsis: no termina hasta acabar todas sus hordas
        }
        if (!isHordeDay(d, c)) return null;
        if (c.orquesta && !c.etapas.isEmpty()) {
            int ini = c.orqInicio >= 0 ? c.orqInicio : c.inicioTick, fin = c.orqFin >= 0 ? c.orqFin : c.finTick;
            return new Plan(1, ini, HordaConfig.span(ini, fin));
        }
        return new Plan(0, c.inicioTick, c.duracion());
    }

    private static void schedule(long t, HordaConfig c) {
        if (!c.activar || data.active) return;
        long dNow = Math.floorDiv(t, 24000L);
        for (long d = dNow - 1; d <= dNow + 1; d++) {
            Plan pl = planFor(d, c);
            if (pl == null) continue;
            long start = d * 24000L + pl.startTick();
            long end = start + pl.dur();
            if (data.warnedDay != d && t >= start - c.avisoSegundos * 20L && t < start) {
                data.warnedDay = d;
                data.setDirty();
                warnAll(c);
            }
            if (data.lastHordeDay != d && t >= start && t < end) {
                start(d, start, end, c, pl.kind() == 2);
                return;
            }
        }
    }

    /** ¿Bloquear camas? Desde 6000 ticks antes del inicio hasta el fin. */
    public static boolean blocksSleep() {
        if (data == null || ow == null) return false;
        HordaConfig c = HordaConfig.C;
        if (c.dormir) return false;
        if (data.active) return true;
        long t = ow.getDayTime(), dNow = Math.floorDiv(t, 24000L);
        for (long d = dNow - 1; d <= dNow + 1; d++) {
            Plan pl = planFor(d, c);
            if (pl == null) continue;
            long start = d * 24000L + pl.startTick();
            if (t >= start - 6000 && t < start + Math.min(pl.dur(), 24000L)) return true;
        }
        return false;
    }

    public static long nextHordeDay() {
        HordaConfig c = HordaConfig.C;
        long d = Math.max(c.primerDia, Math.floorDiv(ow.getDayTime(), 24000L));
        while (!isHordeDay(d, c)) d++;
        return d;
    }

    // ---------------- inicio / fin ----------------

    private static void start(long day, long start, long end, HordaConfig c, boolean apoc) {
        data.active = true;
        data.apoc = apoc;
        data.startAbs = start;
        data.endAbs = end;
        data.wavesDone = 0;
        data.nextAbs = start;
        STAGE.clear();
        data.totalWaves = totalWaves();
        data.lastHordeDay = day;
        data.hordeNumber = (int) Math.max(1, (day - c.primerDia) / c.cadaDias + 1);
        data.setDirty();
        createBar();
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers())
            for (String snd : c.sonidoInicio) sound(p, snd, c.volumen * 2f, 1f);
        if (apoc) ow.setWeatherParameters(0, 1200, true, true);
        HordaConfig.LOG.info("[Hordes Unleashed] {} #{} iniciada ({} oleadas)", apoc ? "Apocalipsis" : "Horda", data.hordeNumber, data.totalWaves);
    }

    public static void forceStart() { forceStart(false); }

    /** /horda iniciar (horda activa) o /horda apocalipsis. */
    public static boolean forceStart(boolean apoc) {
        if (data.active) return false;
        HordaConfig c = HordaConfig.C;
        if (apoc && apocCfg() == null) return false;
        long t = ow.getDayTime();
        warnAll(c);
        long dur = apoc ? 1_000_000_000_000L : (c.orquesta && !c.etapas.isEmpty())
                ? HordaConfig.span(c.orqInicio >= 0 ? c.orqInicio : c.inicioTick, c.orqFin >= 0 ? c.orqFin : c.finTick) : c.duracion();
        start(Math.floorDiv(t, 24000L), t, t + dur, c, apoc);
        return true;
    }

    public static void finish() {
        if (!data.active) return;
        HordaConfig c = HordaConfig.C;
        if (data.apoc) ow.setWeatherParameters(12000, 0, false, false);   // vuelve el cielo despejado
        data.active = false;
        data.apoc = false;
        data.setDirty();
        QUEUE.clear();
        RISING.clear();
        HordeMobs.stopAllDigging(ow);
        BlockRestorer.restoreAll(ow, data);
        if (bar != null) bar.removeAllPlayers();
        bar = null;
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) {
            title(p, c.tituloVictoria, 0x55FF55, 10, 60, 20);
            sound(p, c.sonidoVictoria, c.volumen, 1f);
        }
        HordaConfig.LOG.info("[Hordes Unleashed] Horda terminada");
    }

    /** Mobs que aún no han salido: en cola + apareciendo (animación de almas). */
    public static int queued() { return QUEUE.size() + RISING.size(); }

    /** Mobs de la horda vivos + los que estan en cola para aparecer. */
    public static int load() { return HordeMobs.alive() + queued(); }

    private static void activeTick(long t, HordaConfig c) {
        boolean apoc = apocNow();   // apocalipsis: no termina al amanecer, solo al acabar todas sus hordas
        if ((!apoc && t >= data.endAbs) || t < data.startAbs - 100) {   // terminó (o alguien cambió la hora)
            finish();
            return;
        }
        // Oleadas en tiempo del SERVIDOR (no por jugador). maxspawn: si los mobs vivos llegan al limite,
        // la oleada que toca espera; en cuanto bajan del limite sale y rellena hasta el limite otra vez.
        if (tick % 200 == 0) STAGE.clear();
        cur = stageCfg(Math.max(1, data.wavesDone));
        HordaConfig h = stageCfg(data.wavesDone + 1);
        if (data.nextAbs <= 0) data.nextAbs = data.startAbs + (long) data.wavesDone * c.intervalo;   // datos viejos
        // victoria: ya salieron todas las oleadas y no queda ningún mob de la horda
        if (data.wavesDone >= data.totalWaves && data.wavesDone > 0 && load() == 0) { finish(); return; }
        boolean due = data.wavesDone < data.totalWaves && t >= data.nextAbs;
        if (apoc && tick % 100 == 0) ow.setWeatherParameters(0, 1200, true, true);   // tormenta constante
        // oleada limpiada (no queda ningún mob): la siguiente sale ya, tras el descanso de la horda que se acaba de limpiar
        if (data.wavesDone > 0 && data.wavesDone < data.totalWaves && load() == 0) {
            if (clearedAt < 0) clearedAt = tick;
            if (tick - clearedAt >= stageCfg(data.wavesDone).descanso) due = true;
        } else clearedAt = -1;
        boolean full = due && load() >= cap(h);
        if (full != paused) { paused = full; updateBarName(); }
        if (due && !full && tick - lastWaveTick >= (clearedAt >= 0 ? 20 : GAP)) { clearedAt = -1; spawnWave(c); }
        if (bar != null) {
            float prog = apoc ? 1f - (float) data.wavesDone / Math.max(1, data.totalWaves)
                    : 1f - (float) (t - data.startAbs) / (data.endAbs - data.startAbs);
            bar.setProgress(Math.max(0f, Math.min(1f, prog)));
        }
    }

    // ---------------- oleadas ----------------

    /** Lanza la siguiente oleada (limitada por maxspawn). false = no cabe ningun mob. */
    public static boolean spawnWave(HordaConfig base) {
        int i = data.wavesDone;
        Slot sl = slot(i + 1);
        HordaConfig c = sl.cfg().mobs.isEmpty() ? HordaConfig.C : sl.cfg();   // opciones y mobs de la horda que manda en esta oleada
        int local = sl.local(), localTotal = Math.max(1, c.oleadasEn(duration()));
        int room = cap(c) - load();
        if (room <= 0) return false;
        // nº de mobs según la oleada DENTRO de su horda (de mobs_inicio a mobs_final de esa horda)
        double f = localTotal <= 1 ? 1.0 : Math.min(1.0, (double) (local - 1) / (localTotal - 1));
        int count = Math.min(room, (int) Math.round(c.mobsInicio + (c.mobsFinal - c.mobsInicio) * f));

        List<ServerPlayer> ps = new ArrayList<>();
        for (ServerPlayer p : ow.players()) if (!p.isSpectator() && !p.isCreative()) ps.add(p);
        data.wavesDone++;
        data.nextAbs = ow.getDayTime() + stageCfg(i + 2).intervalo;   // el intervalo lo pone la horda de la siguiente oleada
        data.setDirty();
        lastWaveTick = tick;
        cur = c;
        updateBarName();
        if (ps.isEmpty()) return true;

        // mobs de esa horda; los de mods que no están instalados se ignoran (la horda sigue con el resto)
        List<HordaConfig.MobCfg> pool = new ArrayList<>();
        for (HordaConfig.MobCfg m : c.mobs) {
            if (net.minecraft.world.entity.EntityType.byString(m.entidad.trim()).isPresent()) pool.add(m);
            else HordeEquip.warn("entidad " + m.entidad + " (falta el mod: se ignora)");
        }
        if (pool.isEmpty()) return true;
        // una sola oleada para todo el servidor: sus mobs se reparten entre los jugadores presentes
        for (int k = 0; k < count; k++) {
            HordaConfig.MobCfg m = HordeMobs.pick(pool, local - 1, RNG);
            if (m != null) QUEUE.add(new Pending(m, ps.get(RNG.nextInt(ps.size())).getUUID(), c.distancia));
        }
        if (i > 0) for (ServerPlayer p : ow.players()) sound(p, c.sonidoOleada, c.volumen, 1f);
        return true;
    }

    /** Reparte el spawn en varios ticks para no dar picos de lag. */
    private static void spawnQueued(HordaConfig c) {
        // 2 por segundo: cada uno se anuncia con almas saliendo del suelo, esparcidos en la superficie alrededor del jugador
        if (tick % SPAWN_EVERY == 0) {
            for (int tries = 0; tries < 4 && !QUEUE.isEmpty() && HordeMobs.alive() + RISING.size() < cap(cur); tries++) {
                Pending pd = QUEUE.poll();
                ServerPlayer p = ow.getServer().getPlayerList().getPlayer(pd.player());
                if (p == null || p.level() != ow || p.isSpectator() || p.isCreative()) continue;
                Vec3 pos = HordeMobs.findPos(ow, p, pd.dist(), RNG);
                if (pos == null) continue;
                RISING.add(new Rise(pd.cfg(), pd.player(), pos));
                ow.playSound(null, BlockPos.containing(pos), SoundEvents.SOUL_SAND_BREAK, SoundSource.HOSTILE, 1f, 0.6f);
                break;
            }
        }
        for (var it = RISING.iterator(); it.hasNext(); ) {
            Rise r = it.next();
            r.t++;
            double x = r.pos.x, y = r.pos.y, z = r.pos.z, k = (double) r.t / RISE_TICKS;
            ow.sendParticles(SOUL_SAND, x, y + 0.05, z, 2, 0.35, 0.02, 0.35, 0.05);
            ow.sendParticles(ParticleTypes.SOUL, x, y + 0.1, z, 1, 0.3, 0.05, 0.3, 0.03);
            double a = r.t * 0.7, rad = 0.7 - 0.4 * k;   // espiral de fuego de almas que sube
            ow.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x + Math.cos(a) * rad, y + 2.0 * k, z + Math.sin(a) * rad, 1, 0, 0, 0, 0);
            ow.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x - Math.cos(a) * rad, y + 2.0 * k, z - Math.sin(a) * rad, 1, 0, 0, 0, 0);
            if (r.t < RISE_TICKS) continue;
            it.remove();
            ow.sendParticles(ParticleTypes.SCULK_SOUL, x, y + 0.8, z, 12, 0.3, 0.6, 0.3, 0.05);
            ow.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y + 0.5, z, 15, 0.3, 0.4, 0.3, 0.04);
            ow.playSound(null, BlockPos.containing(r.pos), SoundEvents.SOUL_SAND_FALL, SoundSource.HOSTILE, 1.2f, 0.5f);
            LivingEntity tgt = ow.getServer().getPlayerList().getPlayer(r.player);
            if (tgt == null || tgt.level() != ow) tgt = ow.getNearestPlayer(x, y, z, 256, true);
            if (tgt != null) HordeMobs.spawnAt(ow, r.cfg, tgt, r.pos, RNG);
        }
    }

    private static final net.minecraft.core.particles.BlockParticleOption SOUL_SAND =
            new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.SOUL_SAND.defaultBlockState());

    // ---------------- avisos ----------------

    private static void warnAll(HordaConfig c) {
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers())
            title(p, c.tituloAviso, c.colorTitulo, 10, Math.max(40, c.avisoSegundos * 20), 20);
    }

    public static void title(ServerPlayer p, String text, int color, int in, int stay, int out) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(in, stay, out));
        p.connection.send(new ClientboundSetTitleTextPacket(
                Component.literal(text).withStyle(st -> st.withColor(color).withBold(true))));
    }

    public static void sound(ServerPlayer p, String id, float vol, float pitch) {
        if (id == null || id.isBlank()) return;
        ResourceLocation rl = ResourceLocation.tryParse(id.trim());
        if (rl == null) return;
        p.playNotifySound(SoundEvent.createVariableRangeEvent(rl), SoundSource.MASTER, vol, pitch);
    }

    private static void createBar() {
        HordaConfig c = HordaConfig.C;
        bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setDarkenScreen(c.oscurecer);
        bar.setCreateWorldFog(c.oscurecer);
        updateBarName();
        syncBar();
    }

    private static void updateBarName() {
        if (bar == null) return;
        String txt = (data.apoc ? "☠ APOCALIPSIS ☠  ·  " : HordaConfig.C.tituloBossbar + "  ·  ") + "Oleada " + data.wavesDone + "/" + data.totalWaves;
        if (paused) txt += "  ·  ¡LÍMITE! Mátalos para que siga";
        bar.setName(Component.literal(txt).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
    }

    private static void syncBar() {
        if (bar == null) return;
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) {
            boolean in = p.level() == ow;
            if (in && !bar.getPlayers().contains(p)) bar.addPlayer(p);
            else if (!in && bar.getPlayers().contains(p)) bar.removePlayer(p);
        }
    }

    public static String info() {
        HordaConfig c = HordaConfig.C;
        if (data.active)
            return "Horda #" + data.hordeNumber + " activa · oleada " + data.wavesDone + "/" + data.totalWaves
                    + (data.apoc ? " · APOCALIPSIS" : "") + " · mobs vivos " + HordeMobs.alive() + "/" + cap(cur) + (paused ? " (pausada por maxspawn)" : "") + " · bloques por regenerar " + data.blocks.size()
                    + " · termina en " + (data.endAbs - ow.getDayTime()) / 20 + " s";
        return "Sin horda activa · próxima horda: día " + nextHordeDay() + " a las " + c.inicioTick
                + " ticks · día actual " + Math.floorDiv(ow.getDayTime(), 24000L);
    }
}
