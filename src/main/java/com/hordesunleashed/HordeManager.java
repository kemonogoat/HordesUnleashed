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
    private static final int RISE_TICKS = 30, SPAWN_PER_SEC = 3;   // 3 mobs por segundo, repartidos

    private static final class Rise {
        final HordaConfig.MobCfg cfg;
        final UUID player;
        final Vec3 pos;
        final int wave;
        final boolean skills, gear;
        final int tries;
        int t;
        Rise(HordaConfig.MobCfg cfg, UUID player, Vec3 pos, int wave, boolean skills, boolean gear, int tries) {
            this.cfg = cfg; this.player = player; this.pos = pos; this.wave = wave; this.skills = skills; this.gear = gear; this.tries = tries;
        }
    }

    private record Pending(HordaConfig.MobCfg cfg, UUID player, double dist, int wave, boolean skills, boolean gear, int tries) {}

    /** Apocalipsis: 1 minuto de aviso antes de reunir a todos los jugadores. */
    public static final int GATHER_TICKS = 1200;
    /** /horda apocalipsis con reunir: tick en que empieza de verdad (tras el minuto de aviso), -1 = nada pendiente */
    private static long pendingApoc = -1;
    private static long gatherWarnedDay = Long.MIN_VALUE;
    /** texto extra de la bossbar (descanso de la línea de tiempo) */
    private static String barExtra = "";
    /** la oleada que toca espera a que haya alguien en supervivencia */
    private static boolean waiting;

    /** Config de la horda que manda en la oleada actual (orquesta) -> romper, distancia, maxspawn... */
    private static HordaConfig cur = HordaConfig.C;
    /** Presets de la orquesta ya leídos (se vacía al guardar, renombrar o borrar una raid y al cambiar la config). */
    private static final java.util.Map<String, HordaConfig> STAGE = new java.util.HashMap<>();

    /** Una oleada concreta: de qué horda sale, qué número de oleada es DENTRO de esa horda y si abre un tramo nuevo. */
    public record Slot(HordaConfig cfg, int local, int seg, boolean segStart) {}

    /** Raid que no existe (borrada o sin elegir): no aporta oleadas. */
    private static final HordaConfig MISSING = new HordaConfig();

    /** Se guardó, renombró o borró una raid u horda: se vuelve a leer del disco. */
    public static void presetsChanged() { STAGE.clear(); }

    private static HordaConfig preset(String name) {
        if (name == null || name.isBlank()) return MISSING;
        return STAGE.computeIfAbsent(name, k -> {
            String t = HordaStore.preset("", k);
            if (t == null) { HordeEquip.warn("raid \"" + k + "\" de la horda (no existe: se salta)"); return MISSING; }
            try { return HordaConfig.parse(t); }
            catch (Exception e) { HordeEquip.warn("raid \"" + k + "\" de la horda (" + e.getMessage() + ")"); return MISSING; }
        });
    }

    /** Noche de horda de referencia para contar las oleadas de cada raid: inicio/fin de la horda (o los globales). */
    private static int duration() {
        HordaConfig c = HordaConfig.C, h = apocNow() ? apocCfg() : c.orquesta ? c : null;
        int ini = h != null && h.orqInicio >= 0 ? h.orqInicio : c.inicioTick;
        int fin = h != null && !apocNow() && h.orqFin >= 0 ? h.orqFin : c.finTick;
        return HordaConfig.span(ini, fin);
    }

    /** Máximo de oleadas que tiene la raid de un tramo en esta noche (no se puede pasar de ahí). */
    private static int maxOf(HordaConfig.Stage st) {
        HordaConfig h = preset(st.preset);
        return h == MISSING ? 0 : h.oleadasEn(duration());
    }

    /** Oleadas de un tramo: de "from" a "to" (0 = hasta la última de esa raid). Un descanso no tiene oleadas. */
    private static int segLen(HordaConfig.Stage st) {
        if (st.isRest()) return 0;
        int max = maxOf(st), last = st.to > 0 ? Math.min(st.to, max) : max;
        return Math.max(0, last - st.from + 1);
    }

    /** Orquesta apocalipsis aplicada (o null si no hay o no existe). */
    public static HordaConfig apocCfg() {
        String n = HordaConfig.C.apocNombre;
        if (n == null || n.isBlank()) return null;
        HordaConfig a = STAGE.computeIfAbsent("\u0000apoc/" + n, k -> {
            String t = HordaStore.preset("orch", n);
            try { return t == null ? MISSING : HordaConfig.parse(t); } catch (Exception e) { return MISSING; }   // también se recuerda que no existe
        });
        return a == null || a.etapas.isEmpty() ? null : a;
    }

    private static List<HordaConfig.Stage> etapas() {
        if (data != null && data.active && data.apoc) { HordaConfig a = apocCfg(); return a == null ? List.of() : a.etapas; }
        return HordaConfig.C.orquesta ? HordaConfig.C.etapas : List.of();
    }

    private static boolean orchestrated() {
        for (HordaConfig.Stage st : etapas()) if (!st.isRest()) return true;
        return false;
    }

    public static boolean apocNow() { return data != null && data.active && data.apoc; }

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
        HordaConfig.Stage last = null;
        for (HordaConfig.Stage st : et) {
            int len = segLen(st);
            if (len == 0) { i++; continue; }   // descanso o tramo sin oleadas
            if (n <= acc + len) return new Slot(preset(st.preset), st.from + (n - acc) - 1, i, n == acc + 1);
            acc += len;
            last = st;
            i++;
        }
        if (last == null) return new Slot(HordaConfig.C, Math.max(1, n), 0, false);
        return new Slot(preset(last.preset), last.from + segLen(last) - 1, et.size() - 1, false);
    }

    /** Ticks de descanso de la línea de tiempo justo antes de la oleada global n (solo si n abre una raid). */
    public static int restBefore(int n) {
        if (!orchestrated() || n < 1) return 0;
        int acc = 0, rest = 0;
        for (HordaConfig.Stage st : etapas()) {
            if (st.isRest()) { rest += st.rest; continue; }
            if (segLen(st) == 0) continue;
            if (n == acc + 1) return rest;
            acc += segLen(st);
            rest = 0;
            if (n <= acc) return 0;
        }
        return 0;
    }

    public static HordaConfig stageCfg(int wave) { HordaConfig h = slot(wave).cfg(); return h.mobs.isEmpty() ? HordaConfig.C : h; }

    private HordeManager() {}

    public static void init(MinecraftServer s) {
        try { HordaStore.validate(); } catch (Exception ignored) {}   // lo aplicado tiene que existir
        lastSky = null;
        clearedAt = -1;
        pendingApoc = -1;
        barExtra = "";
        waiting = false;
        STAGE.clear();
        cur = HordaConfig.C;
        paused = false;
        lastWaveTick = Long.MIN_VALUE / 2;
        ow = s.overworld();
        data = HordaData.get(ow);
        QUEUE.clear();
        RISING.clear();
        HordeMobs.clear();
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
        if (pendingApoc >= 0 && !data.active && tick >= pendingApoc) {   // /horda apocalipsis: pasó el minuto de aviso
            pendingApoc = -1;
            start(Math.floorDiv(t, 24000L), t, t + 1_000_000_000_000L, c, true);
        }
        if (data.active) activeTick(t, c);
        if (tick % 20 == 0) omens(t, c);
        HordaMusic.tick(s);
        spawnQueued(c);
        HordeMobs.tick(ow, tick);
        if (tick % 20 == 0) { syncBar(); syncSky(false); }
    }

    /** todo cambio de ambiente (empezar, cambiar de raid, terminar) se funde en 100 ticks (5 s) */
    private static final int FADE = 100;
    private static HordaNet.Sky lastSky;

    /** Ambiente de la raid que manda ahora (o apagado). */
    public static HordaNet.Sky skyNow() {
        HordaConfig c = HordaConfig.C;
        boolean on = data != null && data.active && cur.ambienteRaid;
        // música: la del apocalipsis manda sobre todas; si no, la de la raid que manda ahora
        String song = "";
        if (data != null && data.active) {
            HordaConfig ap = data.apoc ? apocCfg() : null;
            song = HordaMusic.sha1Of(ap != null && !c.apocCancion.isBlank() ? c.apocCancion : cur.musica);
        }
        return new HordaNet.Sky(on, data != null && data.apoc, cur.lunaRaid, cur.cieloRaid, cur.nieblaRaid,
                cur.estrellasRaid, cur.particulasRaid == null ? "" : cur.particulasRaid, song, FADE);
    }

    /** Manda el ambiente a los clientes con el mod cuando cambia (o a todos si force). */
    public static void syncSky(boolean force) {
        if (ow == null) return;
        HordaNet.Sky s = skyNow();
        if (!force && s.equals(lastSky)) return;
        lastSky = s;
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) HordaNet.sendSky(p, s);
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
        return null;   // solo se aplican hordas (líneas de tiempo); sin horda aplicada no hay noches de horda
    }

    private static void schedule(long t, HordaConfig c) {
        if (!c.activar || data.active) return;
        long dNow = Math.floorDiv(t, 24000L);
        for (long d = dNow - 1; d <= dNow + 1; d++) {
            Plan pl = planFor(d, c);
            if (pl == null) continue;
            long start = d * 24000L + pl.startTick();
            long end = start + pl.dur();
            if (pl.kind() == 2 && c.apocReunir && gatherWarnedDay != d && t >= start - GATHER_TICKS && t < start) {
                gatherWarnedDay = d;
                warnGather();
            }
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

    private static void start(long day, long start, long end, HordaConfig c, boolean apoc) { start(day, start, end, c, apoc, false); }

    /** test = /horda siguiente: no toca el calendario (la horda programada sigue igual). */
    private static void start(long day, long start, long end, HordaConfig c, boolean apoc, boolean test) {
        data.active = true;
        data.apoc = apoc;
        data.startAbs = start;
        data.endAbs = end;
        data.wavesDone = 0;
        STAGE.clear();
        data.nextAbs = start + restBefore(1);   // un descanso al principio de la línea de tiempo retrasa la 1ª oleada
        data.totalWaves = totalWaves();
        if (!test) {
            data.lastHordeDay = day;
            data.hordeNumber = (int) Math.max(1, (day - c.primerDia) / c.cadaDias + 1);
        }
        data.setDirty();
        createBar();
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers())
            for (String snd : c.sonidoInicio) sound(p, snd, c.volumen * 2f, 1f);
        if (apoc) {
            ow.setWeatherParameters(0, 1200, true, true);
            if (c.apocReunir) gather();
        }
        HordaConfig.LOG.info("[Hordes Unleashed] {} #{} iniciada ({} oleadas)", apoc ? "Apocalipsis" : "Horda", data.hordeNumber, data.totalWaves);
    }

    public static void forceStart() { forceStart(false); }

    public static boolean apocPending() { return pendingApoc >= 0; }

    /** /horda iniciar (horda activa) o /horda apocalipsis. */
    public static boolean forceStart(boolean apoc) {
        if (data.active || pendingApoc >= 0) return false;
        HordaConfig c = HordaConfig.C;
        if (apoc && apocCfg() == null) return false;
        long t = ow.getDayTime();
        if (apoc && c.apocReunir) {   // 1 minuto de aviso y luego reúne a todos y empieza
            warnGather();
            pendingApoc = tick + GATHER_TICKS;
            return true;
        }
        warnAll(c);
        long dur = apoc ? 1_000_000_000_000L : (c.orquesta && !c.etapas.isEmpty())
                ? HordaConfig.span(c.orqInicio >= 0 ? c.orqInicio : c.inicioTick, c.orqFin >= 0 ? c.orqFin : c.finTick) : c.duracion();
        start(Math.floorDiv(t, 24000L), t, t + dur, c, apoc);
        return true;
    }

    /**
     * /horda siguiente: empieza YA la próxima horda del calendario (la normal o el apocalipsis, la que toque antes),
     * sea la hora o el día que sea. No cuenta como hecha: la programada sigue en su día.
     * @return lo que empezó, o null si no hay nada programado
     */
    public static String startNext() {
        if (data.active || pendingApoc >= 0) return null;
        HordaConfig c = HordaConfig.C;
        long t = ow.getDayTime(), dNow = Math.floorDiv(t, 24000L);
        for (long d = dNow; d < dNow + 2000; d++) {
            Plan pl = planFor(d, c);
            if (pl == null) continue;
            warnAll(c);
            start(dNow, t, t + pl.dur(), c, pl.kind() == 2, true);
            return (pl.kind() == 2 ? "Apocalipsis " + c.apocNombre : "Horda " + (c.cargada.isBlank() ? "" : c.cargada)) + " (programada para el día " + d + ")";
        }
        return null;
    }

    public static void finish() {
        if (!data.active) return;
        HordaConfig c = HordaConfig.C;
        if (data.apoc) ow.setWeatherParameters(12000, 0, false, false);   // vuelve el cielo despejado
        data.active = false;
        data.apoc = false;
        data.setDirty();
        barExtra = "";
        waiting = false;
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
        cur = stageCfg(Math.max(1, data.wavesDone));
        HordaConfig h = stageCfg(data.wavesDone + 1);
        if (data.nextAbs <= 0) data.nextAbs = data.startAbs + (long) data.wavesDone * c.intervalo;   // datos viejos
        // victoria: ya salieron todas las oleadas y no queda ningún mob de la horda
        if (data.wavesDone >= data.totalWaves && data.wavesDone > 0 && load() == 0) { finish(); return; }
        boolean due = data.wavesDone < data.totalWaves && t >= data.nextAbs;
        if (apoc && tick % 100 == 0) ow.setWeatherParameters(0, 1200, true, true);   // tormenta constante
        if (apoc && tick % 20 == 0) redBolts();
        // oleada limpiada (no queda ningún mob): la siguiente sale al segundo; si la línea de tiempo pone un
        // descanso antes de la siguiente raid, ese descanso se respeta entero desde que se limpió
        int rest = data.wavesDone < data.totalWaves ? restBefore(data.wavesDone + 1) : 0;
        if (data.wavesDone > 0 && data.wavesDone < data.totalWaves && load() == 0 && !waiting) {
            if (clearedAt < 0) clearedAt = tick;
            if (tick - clearedAt >= 20 + rest) due = true;
        } else clearedAt = -1;
        if (tick % 20 == 0) {   // bossbar: cuenta atrás del descanso
            String ex = "";
            if (rest > 0 && !due && load() == 0) {
                long left = clearedAt >= 0 ? Math.min(data.nextAbs - t, 20 + rest - (tick - clearedAt)) : data.nextAbs - t;
                ex = "Descanso " + Math.max(0, left / 20) + " s";
            }
            if (!ex.equals(barExtra)) { barExtra = ex; updateBarName(); }
        }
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
        // nº de mobs según la oleada DENTRO de su raid (de mobs_inicio a mobs_final de esa raid)
        int count = Math.min(room, c.mobsOleada(local, localTotal));

        List<ServerPlayer> ps = targets();
        if (ps.isEmpty()) {   // nadie en supervivencia en este mundo: la oleada espera, no se gasta
            if (!waiting) { waiting = true; updateBarName(); }
            return false;
        }
        if (waiting) { waiting = false; }
        data.wavesDone++;
        // el intervalo lo pone la raid de la oleada que acaba de salir: al terminar sus oleadas, la siguiente raid
        // llega cuando se cumple ese intervalo (más el descanso de la línea de tiempo, si lo hay)
        data.nextAbs = ow.getDayTime() + c.intervalo + restBefore(i + 2);
        data.setDirty();
        lastWaveTick = tick;
        cur = c;
        updateBarName();
        // mobs de esa horda; los de mods que no están instalados se ignoran (la horda sigue con el resto)
        List<HordaConfig.MobCfg> pool = new ArrayList<>();
        for (HordaConfig.MobCfg m : c.mobs) {
            if (net.minecraft.world.entity.EntityType.byString(m.entidad.trim()).isPresent()) pool.add(m);
            else HordeEquip.warn("entidad " + m.entidad + " (falta el mod: se ignora)");
        }
        if (pool.isEmpty()) return true;
        // una sola oleada para todo el servidor: sus mobs se reparten por turnos entre los jugadores presentes.
        // En las hordas normales el maxspawn se divide entre los jugadores activos (cada uno tiene su parte);
        // en el apocalipsis todos están juntos y el límite es común.
        java.util.Collections.shuffle(ps, new java.util.Random(RNG.nextLong()));
        java.util.Map<UUID, Integer> left = new java.util.HashMap<>();
        if (!apocNow()) {
            int per = Math.max(1, (int) Math.ceil(cap(c) / (double) ps.size()));
            java.util.Map<UUID, Integer> used = loadByPlayer();
            for (ServerPlayer p : ps) left.put(p.getUUID(), Math.max(0, per - used.getOrDefault(p.getUUID(), 0)));
        }
        int turn = 0;
        for (int k = 0; k < count; k++) {
            ServerPlayer owner = null;
            for (int tries = 0; tries < ps.size() && owner == null; tries++) {
                ServerPlayer p = ps.get(turn++ % ps.size());
                if (left.isEmpty() || left.get(p.getUUID()) > 0) owner = p;
            }
            if (owner == null) break;   // todos los jugadores tienen su parte del maxspawn llena
            if (!left.isEmpty()) left.merge(owner.getUUID(), -1, Integer::sum);
            HordaConfig.MobCfg m = HordeMobs.pick(pool, local - 1, RNG);
            if (m != null) QUEUE.add(new Pending(m, owner.getUUID(), c.distancia, data.wavesDone, c.habilidades, c.equipoAzar, 0));
        }
        if (i > 0) for (ServerPlayer p : ow.players()) sound(p, c.sonidoOleada, c.volumen, 1f);
        return true;
    }

    /** ¿Toca sacar un mob este tick? 3 por segundo repartidos (ticks 0, 7, 14 de cada segundo), no de golpe. */
    private static boolean spawnBeat() { return (tick * SPAWN_PER_SEC) / 20 != ((tick - 1) * SPAWN_PER_SEC) / 20; }

    /** Jugadores a los que puede ir la horda: en el mundo de la horda, en supervivencia o aventura. */
    private static List<ServerPlayer> targets() {
        List<ServerPlayer> ps = new ArrayList<>();
        for (ServerPlayer p : ow.players()) if (!p.isSpectator() && !p.isCreative() && p.isAlive()) ps.add(p);
        return ps;
    }

    /** Un mob que no pudo salir vuelve a la cola (otro sitio, u otro jugador si el suyo ya no vale). */
    private static String lastFail = "";

    private static void retry(Pending pd) {
        if (pd.tries() >= 40) {
            HordeEquip.warnOnce("spawn " + pd.cfg().entidad + ": " + lastFail);
            return;
        }   // tras 40 intentos (unos 13 s) se da por perdido
        QUEUE.addLast(new Pending(pd.cfg(), pd.player(), pd.dist(), pd.wave(), pd.skills(), pd.gear(), pd.tries() + 1));
    }

    /** Saca los mobs de la cola: cada uno se anuncia 1,5 s antes (suelo brillante + almas) en un sitio al azar. */
    private static void spawnQueued(HordaConfig c) {
        if (spawnBeat() && !QUEUE.isEmpty() && HordeMobs.alive() + RISING.size() < cap(cur)) {
            Pending pd = QUEUE.poll();
            ServerPlayer p = ow.getServer().getPlayerList().getPlayer(pd.player());
            if (p == null || p.level() != ow || p.isSpectator() || p.isCreative() || !p.isAlive()) {
                List<ServerPlayer> ps = targets();   // su jugador se fue o está en creativo: va a por otro
                p = ps.isEmpty() ? null : ps.get(RNG.nextInt(ps.size()));
            }
            Vec3 pos = p == null ? null : HordeMobs.findPos(ow, p, pd.dist(), RNG);
            if (pos == null) { lastFail = p == null ? "no hay jugadores en supervivencia" : "no hay sitio cerca del jugador"; retry(pd); }
            else {
                RISING.add(new Rise(pd.cfg(), p.getUUID(), pos, pd.wave(), pd.skills(), pd.gear(), pd.tries()));
                ow.playSound(null, BlockPos.containing(pos), SoundEvents.SOUL_SAND_BREAK, SoundSource.HOSTILE, 1f, 0.6f);
                HordaNet.SpawnMark mark = new HordaNet.SpawnMark(pos.x, pos.y, pos.z, apocNow());
                for (ServerPlayer q : ow.players())   // el suelo brilla donde va a salir (solo quien tiene el mod)
                    if (q.distanceToSqr(pos) < 128 * 128 && q.connection.hasChannel(HordaNet.SpawnMark.TYPE))
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(q, mark);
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
            LivingEntity tgt = ow.getServer().getPlayerList().getPlayer(r.player);
            if (tgt == null || tgt.level() != ow || (tgt instanceof ServerPlayer sp && (sp.isCreative() || sp.isSpectator())))
                tgt = ow.getNearestPlayer(x, y, z, 256, true);
            Pending back = new Pending(r.cfg, r.player, cur.distancia, r.wave, r.skills, r.gear, r.tries);
            if (tgt == null) { lastFail = "no hay jugadores"; retry(back); continue; }
            lastFail = "la entidad no cabe o no existe";
            if (!HordeMobs.spawnAt(ow, r.cfg, tgt, r.pos, RNG, r.player, r.wave, r.skills, r.gear)) { retry(back); continue; }
            ow.sendParticles(ParticleTypes.SCULK_SOUL, x, y + 0.8, z, 12, 0.3, 0.6, 0.3, 0.05);
            ow.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y + 0.5, z, 15, 0.3, 0.4, 0.3, 0.04);
            ow.playSound(null, BlockPos.containing(r.pos), SoundEvents.SOUL_SAND_FALL, SoundSource.HOSTILE, 1.2f, 0.5f);
        }
    }

    private static final net.minecraft.core.particles.BlockParticleOption SOUL_SAND =
            new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.SOUL_SAND.defaultBlockState());

    /** Mobs de la horda (vivos + en cola) que le tocan a cada jugador. */
    private static java.util.Map<UUID, Integer> loadByPlayer() {
        java.util.Map<UUID, Integer> m = new java.util.HashMap<>();
        for (Pending p : QUEUE) m.merge(p.player(), 1, Integer::sum);
        for (Rise r : RISING) m.merge(r.player, 1, Integer::sum);
        for (net.minecraft.world.entity.Mob mob : HordeMobs.ALIVE) {
            UUID o = HordeMobs.owner(mob);
            if (o != null) m.merge(o, 1, Integer::sum);
        }
        return m;
    }

    /** Mobs de la oleada w que aún no han salido (en cola o apareciendo). */
    public static int queuedFor(int w) {
        int n = 0;
        for (Pending p : QUEUE) if (p.wave() == w) n++;
        for (Rise r : RISING) if (r.wave == w) n++;
        return n;
    }

    // ---------------- apocalipsis: reunir a los jugadores ----------------

    private static void warnGather() {
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 100, 20));
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                    Component.literal("En 1 minuto seréis teletransportados con el grupo de jugadores").withStyle(ChatFormatting.GRAY)));
            p.connection.send(new ClientboundSetTitleTextPacket(
                    Component.literal("☠ APOCALIPSIS EN 1 MINUTO ☠").withStyle(st -> st.withColor(0xAA0000).withBold(true))));
            p.sendSystemMessage(Component.literal("☠ Viene el apocalipsis: en 1 minuto todos seréis teletransportados al grupo de jugadores más grande. ¡Preparaos!")
                    .withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
            sound(p, "minecraft:entity.elder_guardian.curse", 1f, 0.6f);
        }
    }

    /** Teletransporta a todos al grupo de jugadores más grande del mundo de la horda (radio 48 bloques). */
    private static void gather() {
        List<ServerPlayer> all = new ArrayList<>();
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) if (!p.isSpectator()) all.add(p);
        if (all.size() < 2) return;
        ServerPlayer anchor = null;
        int best = -1;
        for (ServerPlayer p : all) {
            if (p.level() != ow) continue;
            int n = 0;
            for (ServerPlayer q : all) if (q.level() == ow && q.distanceToSqr(p) <= 48 * 48) n++;
            if (n > best) { best = n; anchor = p; }
        }
        for (ServerPlayer p : all) {
            if (anchor != null && p.level() == ow && p.distanceToSqr(anchor) <= 48 * 48) continue;
            if (anchor != null) p.teleportTo(ow, anchor.getX(), anchor.getY(), anchor.getZ(), p.getYRot(), p.getXRot());
            else {
                BlockPos sp = ow.getSharedSpawnPos();
                int y = ow.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sp.getX(), sp.getZ());
                p.teleportTo(ow, sp.getX() + 0.5, y, sp.getZ() + 0.5, p.getYRot(), p.getXRot());
            }
            ow.playSound(null, p.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1f, 0.8f);
            ow.sendParticles(ParticleTypes.REVERSE_PORTAL, p.getX(), p.getY() + 1, p.getZ(), 40, 0.4, 0.8, 0.4, 0.05);
        }
    }

    // ---------------- apocalipsis: rayos ----------------

    /** De vez en cuando cae un rayo (solo visual) cerca de cada jugador; en el cliente con el mod es rojo ionizado. */
    private static void redBolts() {
        for (ServerPlayer p : ow.players()) {
            if (p.isSpectator() || RNG.nextInt(18) != 0) continue;   // ~1 cada 18 s por jugador
            double a = RNG.nextDouble() * Math.PI * 2, d = 20 + RNG.nextDouble() * 60;
            int x = (int) (p.getX() + Math.cos(a) * d), z = (int) (p.getZ() + Math.sin(a) * d);
            int y = ow.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
            net.minecraft.world.entity.LightningBolt b = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(ow);
            if (b == null) continue;
            b.moveTo(x + 0.5, y, z + 0.5);
            b.setVisualOnly(true);
            ow.addFreshEntity(b);
        }
    }

    // ---------------- presagios: por la mañana del día de la horda ----------------

    private static final String[] OMENS = {
            "Sientes que hoy será una noche terrible...",
            "Sientes una presencia maligna observándote...",
            "El viento trae gruñidos desde muy lejos...",
            "Los animales están inquietos. Algo se acerca...",
            "La tierra tiembla bajo tus pies...",
            "Un escalofrío te recorre la espalda...",
            "Esta noche la luna tendrá sed de sangre...",
            "Hoy los muertos no descansarán...",
            "Oyes pasos arrastrándose bajo tierra...",
            "El cielo tiene un color extraño hoy...",
    };
    private static final String[] APOC_OMENS = {
            "Sientes que esta noche no habrá amanecer...",
            "El cielo se oscurece... el fin está cerca.",
            "Un rugido antiguo despierta bajo la tierra...",
            "Los muertos se agolpan en el horizonte. Esta noche no terminará nunca...",
            "Todo lo que vive siente que hoy llega el fin...",
    };

    /** Mensaje en rojo con un sonido discreto y aterrador por la mañana del día en que habrá horda. */
    private static void omens(long t, HordaConfig c) {
        if (!c.activar || data.active) return;
        long d = Math.floorDiv(t, 24000L), tod = Math.floorMod(t, 24000L);
        if (data.omenDay == d || tod < 1000 || tod > 4000) return;
        Plan pl = planFor(d, c);
        if (pl == null || pl.startTick() <= tod) return;
        data.omenDay = d;
        data.setDirty();
        String[] pool = pl.kind() == 2 ? APOC_OMENS : OMENS;
        String msg = pool[RNG.nextInt(pool.length)];
        for (ServerPlayer p : ow.getServer().getPlayerList().getPlayers()) {
            p.sendSystemMessage(Component.literal(msg).withStyle(st -> st.withColor(0xD81E1E).withItalic(true)));
            sound(p, pl.kind() == 2 ? "minecraft:ambient.basalt_deltas.mood" : "minecraft:ambient.cave", 0.45f, 0.6f);
        }
    }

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
        if (waiting) txt += "  ·  Esperando jugadores en supervivencia";
        else if (paused) txt += "  ·  ¡LÍMITE! Mátalos para que siga";
        else if (!barExtra.isEmpty()) txt += "  ·  " + barExtra;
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
