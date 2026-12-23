package com.hordesunleashed;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lee config/hordesunleashed.toml (claves cortas). */
public final class HordaConfig {
    public static final Logger LOG = LogUtils.getLogger();
    public static volatile HordaConfig C = defaults();

    // [horda]
    public boolean activar = true;
    /** fin por defecto 23000 = el sol se asoma por el horizonte */
    public int cadaDias = 10, primerDia = 10, inicioTick = 18000, finTick = 23000;
    public boolean dormir = false;
    /** nombre de la horda (preset) cargada como actual; solo informativo */
    public String cargada = "";
    /** [orquesta] on: true = línea de tiempo de hordas, false = una única horda (la cargada) */
    public boolean orquesta = false;
    /** solo en hordas orquestadas guardadas: la horda base (oleada 1) */
    /** orquesta apocalipsis: no termina hasta acabar todas sus hordas, maxspawn x2 y tormenta constante */
    public boolean mega = false;
    /** inicio/fin propios de una orquesta (tick del día; -1 = los globales). Fin = mañana siguiente. */
    public int orqInicio = -1, orqFin = -1;
    /** [apocalipsis]: orquesta apocalipsis aplicada ("" = ninguna) y cada cuántos días llega */
    public String apocNombre = "";
    public int apocCada = 50, apocPrimer = 50;
    /** apocalipsis: 1 minuto antes avisa y al empezar teletransporta a todos al grupo de jugadores más grande */
    public boolean apocReunir = true;
    /** canción del apocalipsis (manda sobre las de las raids y suena en bucle) */
    public String apocCancion = "";
    /** lo aplicado en "Evento activo" es una raid suelta (no una horda) */
    public boolean cargadaRaid;
    // [oleadas]
    public int intervalo = 600, mobsInicio = 20, mobsFinal = 50, maxSpawn = 160;
    public double distancia = 75;
    // [bloques]
    public boolean romper = true;
    public int bloquesPorTick = 4;
    public final Set<String> irrompibles = new LinkedHashSet<>();
    private Set<net.minecraft.world.level.block.Block> solidos;

    /** ¿La horda no puede romper este bloque? (la lista se pasa a bloques una sola vez) */
    public boolean irrompible(net.minecraft.world.level.block.Block b) {
        if (solidos == null) {
            Set<net.minecraft.world.level.block.Block> s = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (String id : irrompibles) {
                var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
                if (rl != null) net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(rl).ifPresent(s::add);
            }
            solidos = s;
        }
        return solidos.contains(b);
    }
    // ambiente global: solo el oscurecimiento de la bossbar y cuánto tarda el fundido de colores
    public boolean oscurecer = true;

    // [avisos]
    public String tituloAviso = "¡HORDA EN CAMINO!", tituloVictoria = "¡HORDA SUPERADA!", tituloBossbar = "HORDA";
    public int colorTitulo = 0xFF0000, avisoSegundos = 10;
    public List<String> sonidoInicio = List.of("minecraft:event.raid.horn", "minecraft:entity.wither.spawn");
    public String sonidoOleada = "minecraft:event.raid.horn",
            sonidoVictoria = "minecraft:ui.toast.challenge_complete";
    public float volumen = 1f;
    // [raid_ambiente]: ambiente de ESTA raid, en el cliente (luna, cielo, niebla, agua, vegetación y partículas)
    public boolean ambienteRaid = true;
    public int lunaRaid = 0xFF2A1A, cieloRaid = 0x8B0000, nieblaRaid = 0x5A0000;
    public String particulasRaid = "minecraft:crimson_spore";
    /** estrellas: color base (cada estrella toma un tono distinto alrededor de él) */
    public int estrellasRaid = 0xFF4A3A;
    /** canción de esta raid (archivo .ogg subido por el operador; "" = ninguna) */
    public String musica = "";
    /** solo en hordas guardadas (apocalipsis): su canción, que manda sobre todas y suena en bucle */
    public String apocMusica = "";
    /** los mobs usan las habilidades de clic derecho de sus armas de mods */
    public boolean habilidades = false;
    /** [oleadas] equipo_azar: armas y armaduras al azar (de todos los mods) con encantamientos al azar */
    public boolean equipoAzar;
    // mobs
    public final List<MobCfg> mobs = new ArrayList<>();
    // [orquesta]: etapas de la línea de tiempo (oleada desde la que se usa cada preset)
    public final List<Stage> etapas = new ArrayList<>();

    /**
     * Elemento de la línea de tiempo de una horda: la raid "preset" desde su oleada "from" hasta su oleada "to"
     * (0 = hasta su última), o un descanso (rest > 0 ticks) que retrasa la raid siguiente.
     */
    public static final class Stage {
        public int from, to, rest;
        public String preset;
        public Stage(int from, int to, String preset) { this.from = Math.max(1, from); this.to = Math.max(0, to); this.preset = preset; }
        public static Stage rest(int ticks) { Stage s = new Stage(1, 0, ""); s.rest = Math.max(20, ticks); return s; }
        public boolean isRest() { return rest > 0; }
        public Stage copy() { Stage s = new Stage(from, to, preset); s.rest = rest; return s; }
        public String text() { return isRest() ? "descanso:" + rest : from + "-" + to + ":" + preset; }
    }

    /** Duración de la horda en ticks y oleadas de ESTA horda con esa duración (redondeado). */
    public int oleadasEn(int duracionTicks) { return Math.max(1, Math.round(duracionTicks / (float) Math.max(1, intervalo))); }


    public static final class MobCfg {
        public String entidad = "minecraft:zombie";
        public List<String> armadura = new ArrayList<>();   // casco, pechera, pantalón, botas: "" = vacío, "*" = el normal del mob
        public String arma, izq;          // null = equipo normal, "" = vacío
        public List<String> efectos = new ArrayList<>();
        public final List<Ench> encant = new ArrayList<>();   // encantamientos de ESTE mob (100 %, piezas compatibles)
        public Double peso;               // null = promedio de los demás
        public double evolucion;
    }

    /** nivel 0 = nivel maximo del encantamiento */
    public record Ench(String id, int nivel) {}

    /** Duración en ticks: de inicio_tick a fin_tick (si fin <= inicio, el fin es del día siguiente). */
    public int duracion() { return span(inicioTick, finTick); }

    public int oleadas() { return oleadasEn(duracion()); }

    /** Mobs de la oleada "local" (1..) de esta raid si tiene "total" oleadas: crece de mobs_inicio a mobs_final. */
    public int mobsOleada(int local, int total) {
        double f = total <= 1 ? 1.0 : Math.min(1.0, (double) (local - 1) / (total - 1));
        return (int) Math.round(mobsInicio + (mobsFinal - mobsInicio) * f);
    }

    /** Mobs que salen en toda la raid (de la oleada "from" a la "to"; to <= 0 = hasta la última). */
    public int mobsTotales(int duracionTicks, int from, int to) {
        int total = oleadasEn(duracionTicks), last = to > 0 ? to : total, n = 0;
        for (int w = Math.max(1, from); w <= last; w++) n += mobsOleada(w, total);
        return n;
    }

    public static Path path() { return FMLPaths.CONFIGDIR.get().resolve("hordesunleashed.toml"); }

    private static HordaConfig defaults() {
        HordaConfig c = new HordaConfig();
        MobCfg z = new MobCfg();
        z.armadura = List.of("minecraft:iron_helmet", "minecraft:iron_chestplate", "minecraft:iron_leggings", "minecraft:iron_boots");
        z.arma = "minecraft:iron_sword";
        z.izq = "minecraft:shield";
        z.efectos = List.of("minecraft:regeneration I");
        z.peso = 100.0;
        c.mobs.add(z);
        return c;
    }

    /** Fecha del archivo la ultima vez que se leyo/escribio (para recargar solo si alguien lo edita). */

    /** Acepta "[mob]" repetido (formato simple) ademas de "[[mob]]" (TOML estandar). */
    static String preprocess(String text) {
        return text.replaceAll("(?m)^(\\s*)\\[\\s*mob\\s*\\](\\s*(#.*)?)$", "$1[[mob]]$2");
    }

    /** Lee un TOML completo (archivo, preset o importado). Lanza excepción si no es válido. */
    public static HordaConfig parse(String text) {
        Config root = new TomlParser().parse(preprocess(text));
        HordaConfig c = new HordaConfig();
        c.read(root);
        return c;
    }

    /** Copia independiente (para editar en el GUI sin tocar la activa). */
    public HordaConfig copy() { return parse(toToml()); }

    /** Guarda en config/hordesunleashed.toml y la aplica ya (también a la horda activa). */
    public static synchronized void saveAndApply(HordaConfig c) throws java.io.IOException {
        Path p = path();
        Files.createDirectories(p.getParent());
        Files.writeString(p, c.toToml(), StandardCharsets.UTF_8);
        C = c;
    }


    /** Carga (o crea) el archivo. Si hay error, se conserva la config anterior. */
    public static synchronized boolean load() {
        Path p = path();
        try {
            if (!Files.exists(p)) {
                Files.createDirectories(p.getParent());
                try (InputStream in = HordaConfig.class.getResourceAsStream("/hordesunleashed-default.toml")) {
                    if (in != null) Files.writeString(p, parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)).toToml(), StandardCharsets.UTF_8);
                }
            }
            HordaConfig c = parse(Files.readString(p, StandardCharsets.UTF_8));
            C = c;
            LOG.info("[Hordes Unleashed] Config cargada: {} mobs, {} oleadas por horda", c.mobs.size(), c.oleadas());
            return true;
        } catch (Exception e) {
            LOG.error("[Hordes Unleashed] Error leyendo hordesunleashed.toml (se mantiene la config anterior): {}", e.toString());
            return false;
        }
    }

    private void read(Config root) {
        Config h = sec(root, "horda");
        activar = b(h, activar, "on");
        cadaDias = Math.max(1, i(h, cadaDias, "cada"));
        primerDia = Math.max(0, i(h, primerDia, "primer"));
        inicioTick = Math.floorMod(i(h, inicioTick, "inicio"), 24000);
        finTick = Math.floorMod(i(h, finTick, "fin"), 24000);
        dormir = b(h, dormir, "dormir");
        cargada = s(h, cargada, "cargada");
        cargadaRaid = b(h, false, "cargada_raid");

        Config o = sec(root, "oleadas");
        intervalo = Math.max(20, i(o, intervalo, "intervalo"));
        mobsInicio = Math.max(0, i(o, mobsInicio, "mobs_inicio"));
        mobsFinal = Math.max(0, i(o, mobsFinal, "mobs_final"));
        maxSpawn = Math.max(1, i(o, maxSpawn, "maxspawn"));
        distancia = Math.max(16, d(o, distancia, "distancia"));

        // [misc] junta bloques, ambiente y avisos
        Config misc = sec(root, "misc"), bl = misc, a = misc, av = misc;
        romper = b(bl, romper, "romper");
        bloquesPorTick = Math.max(1, i(bl, bloquesPorTick, "por_tick"));
        for (String id : list(bl, "irrompibles")) irrompibles.add(id.trim());

        oscurecer = b(a, oscurecer, "oscurecer");

        tituloAviso = s(av, tituloAviso, "aviso");
        colorTitulo = color(s(av, null, "color"), colorTitulo);
        avisoSegundos = Math.max(0, i(av, avisoSegundos, "segundos"));
        tituloBossbar = s(av, tituloBossbar, "bossbar");
        if (has(av, "snd_inicio")) sonidoInicio = list(av, "snd_inicio");
        sonidoOleada = s(av, sonidoOleada, "snd_oleada");
        tituloVictoria = s(av, tituloVictoria, "victoria");
        sonidoVictoria = s(av, sonidoVictoria, "snd_victoria");
        volumen = (float) d(av, volumen, "volumen");

        Config ra = sec(root, "raid_ambiente");
        ambienteRaid = b(ra, ambienteRaid, "on");
        lunaRaid = color(s(ra, null, "luna"), lunaRaid);
        cieloRaid = color(s(ra, null, "cielo"), cieloRaid);
        nieblaRaid = color(s(ra, null, "niebla"), nieblaRaid);
        particulasRaid = s(ra, particulasRaid, "particulas");
        estrellasRaid = color(s(ra, null, "estrellas"), estrellasRaid);
        musica = s(ra, musica, "musica");
        habilidades = b(o, habilidades, "habilidades");
        equipoAzar = b(o, equipoAzar, "equipo_azar");

        // [orquesta] línea de tiempo: desde la oleada N se usan los mobs del preset P
        Config orq = sec(root, "orquesta");
        orquesta = b(orq, !list(orq, "etapas").isEmpty(), "on");
        mega = b(orq, false, "apocalipsis");
        apocMusica = s(orq, "", "musica");
        orqInicio = i(orq, -1, "inicio");
        orqFin = i(orq, -1, "fin");
        Config ap = sec(root, "apocalipsis");
        apocNombre = s(ap, "", "nombre");
        apocCada = Math.max(1, i(ap, apocCada, "cada"));
        apocPrimer = Math.max(0, i(ap, apocPrimer, "primer"));
        apocReunir = b(ap, apocReunir, "reunir");
        apocCancion = s(ap, "", "musica");
        // "3-5:horda" = de la oleada 3 a la 5 de esa horda (hasta 0 = hasta su última)
        for (String e : list(orq, "etapas")) {
            int k = e.indexOf(':');
            if (k <= 0) continue;
            String range = e.substring(0, k).trim(), name = e.substring(k + 1).trim();
            try {
                if (range.equals("descanso")) { etapas.add(Stage.rest(Integer.parseInt(name))); continue; }
                int d = range.indexOf('-');
                if (d > 0) etapas.add(new Stage(Integer.parseInt(range.substring(0, d).trim()), Integer.parseInt(range.substring(d + 1).trim()), name));
            } catch (NumberFormatException ignored) {}
        }

        Object ms = root.valueMap().get("mob");
        if (ms instanceof List<?> l) {
            for (Object x : l) if (x instanceof Config mc) mobs.add(readMob(mc));
        } else if (ms instanceof Config mc) {
            mobs.add(readMob(mc));
        }
    }

    private static MobCfg readMob(Config c) {
        MobCfg m = new MobCfg();
        m.entidad = s(c, m.entidad, "entidad");
        m.armadura = new ArrayList<>(list(c, "armadura"));
        m.arma = c.valueMap().get("arma") instanceof String x ? x : null;
        m.izq = s(c, null, "izq");
        m.efectos = new ArrayList<>(list(c, "efectos"));
        // encantamientos = "power:II, punch:I"  (o lista ["power:II", "minecraft:punch:I"]); sin namespace = minecraft
        for (String part : list(c, "encantamientos"))
            for (String tok : part.split(","))
                if (!tok.isBlank()) m.encant.add(parseEnch(tok.trim()));
        m.peso = c.valueMap().get("peso") instanceof Number n ? n.doubleValue() : null;
        m.evolucion = d(c, 0, "evo");
        return m;
    }

    // ---------- utilidades ----------
    private static Config sec(Config root, String k) {
        return root.valueMap().get(k) instanceof Config c ? c : Config.inMemory();
    }

    /** Valor de la primera clave que exista. */
    private static Object get(Config c, String... ks) {
        for (String k : ks) if (c.valueMap().containsKey(k)) return c.valueMap().get(k);
        return null;
    }

    private static boolean has(Config c, String... ks) { return get(c, ks) != null; }

    private static int i(Config c, int def, String... ks) {
        return get(c, ks) instanceof Number n ? n.intValue() : def;
    }

    private static double d(Config c, double def, String... ks) {
        return get(c, ks) instanceof Number n ? n.doubleValue() : def;
    }

    private static boolean b(Config c, boolean def, String... ks) {
        return get(c, ks) instanceof Boolean v ? v : def;
    }

    private static String s(Config c, String def, String... ks) {
        return get(c, ks) instanceof String v ? v : def;
    }

    private static List<String> list(Config c, String... ks) {
        Object o = get(c, ks);
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) if (x != null) out.add(x.toString());
        } else if (o instanceof String str && !str.isBlank()) {
            out.add(str);
        }
        return out;
    }

    private static int color(String hex, int def) {
        if (hex == null) return def;
        try {
            return Integer.parseInt(hex.trim().replace("#", ""), 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            LOG.warn("[Hordes Unleashed] Color inválido: {}", hex);
            return def;
        }
    }

    // =================== escritura (GUI, presets, exportar) ===================

    private static String q(String v) {
        return "\"" + (v == null ? "" : v).replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String ql(java.util.Collection<String> l) {
        StringBuilder b = new StringBuilder("[");
        int k = 0;
        for (String v : l) b.append(k++ == 0 ? "" : ", ").append(q(v));
        return b.append("]").toString();
    }

    private static String hex(int c) { return q(String.format(Locale.ROOT, "#%06X", c & 0xFFFFFF)); }

    private static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e9 ? String.valueOf((long) d) : String.valueOf(d);
    }

    public static String toRoman(int n) {
        if (n <= 0) return "";
        int[] v = {100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] r = {"C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length; i++) while (n >= v[i]) { b.append(r[i]); n -= v[i]; }
        return b.toString();
    }

    public static String enchText(List<Ench> l) {
        StringBuilder b = new StringBuilder();
        for (Ench e : l) {
            if (b.length() > 0) b.append(", ");
            b.append(e.id().startsWith("minecraft:") ? e.id().substring(10) : e.id());
            if (e.nivel() > 0) b.append(':').append(toRoman(e.nivel()));
        }
        return b.toString();
    }

    /** Escribe el TOML completo con sus comentarios (mismo formato que el archivo por defecto). */
    /** Archivo interno: se quitan los comentarios (todo se edita desde el juego). */
    private static String clean(String toml) {
        StringBuilder out = new StringBuilder("# Hordes Unleashed - archivo interno. Se edita desde el juego: Mods > Hordes Unleashed > Config.\n");
        for (String line : toml.split("\n")) {
            boolean inStr = false;
            int cut = line.length();
            for (int k = 0; k < line.length(); k++) {
                char ch = line.charAt(k);
                if (ch == '\\' && inStr) { k++; continue; }
                if (ch == '"') inStr = !inStr;
                else if (ch == '#' && !inStr) { cut = k; break; }
            }
            String l = line.substring(0, cut).stripTrailing();
            if (l.isEmpty()) continue;
            if (l.startsWith("[")) out.append('\n');
            out.append(l).append('\n');
        }
        return out.toString();
    }

    public String toToml() {
        StringBuilder o = new StringBuilder();
        o.append("""
                # =====================================================
                #              HORDES UNLEASHED - CONFIGURACIÓN
                #   Se puede editar aquí o en el juego (solo operadores): Mods -> Hordes Unleashed -> Config.
                #   Si editas este archivo con el servidor abierto, se recarga solo (también la horda activa).
                #   1 día completo = 24000 ticks | 20 ticks = 1 segundo
                #   Ticks del día: 0 amanecer · 6000 mediodía · 13000 anochecer · 18000 medianoche
                #   La horda va en TIEMPO DEL SERVIDOR: una sola horda para todos, sus mobs se reparten entre los jugadores.
                #   Los mobs de la horda nunca sueltan nada, solo experiencia. Su equipo lleva Maldición de desaparición.
                #   Todo lo que rompan se regenera idéntico al terminar la horda.
                # =====================================================

                [horda]
                """);
        o.append("on         = ").append(activar).append("\n");
        o.append("cada       = ").append(cadaDias).append("      # cada cuántos días hay horda\n");
        o.append("primer     = ").append(primerDia).append("      # día de la primera horda\n");
        o.append("inicio     = ").append(inicioTick).append("   # tick del día en que empieza (18000 = medianoche)\n");
        o.append("fin        = ").append(finTick).append("       # tick en que termina (23000 = el sol se asoma)\n");
        o.append("dormir     = ").append(dormir).append("   # ¿se puede dormir la noche de horda?\n");
        o.append("cargada    = ").append(q(cargada)).append("   # horda (preset) cargada como actual; solo informativo\n\n");
        if (cargadaRaid) o.append("cargada_raid = true\n");
        o.append("[oleadas]\n# Nº de oleadas = duración de la horda / intervalo\n");
        o.append("intervalo   = ").append(intervalo).append("   # ticks entre oleadas (20 = 1 s · 600 = 30 s · 1200 = 1 min)\n");
        o.append("mobs_inicio = ").append(mobsInicio).append("    # mobs en la primera oleada\n");
        o.append("mobs_final  = ").append(mobsFinal).append("    # mobs en la última (crece de forma lineal)\n");
        o.append("maxspawn    = ").append(maxSpawn).append("   # límite de mobs vivos: al llegar, la siguiente oleada espera a que matéis mobs\n");
        o.append("distancia   = ").append(num(distancia)).append("    # a cuántos bloques del jugador aparecen\n");
        o.append("habilidades = ").append(habilidades).append("   # los mobs usan las habilidades de clic derecho de armas de mods\n");
        o.append("equipo_azar = ").append(equipoAzar).append("   # armas y armaduras al azar (también de mods) con encantamientos al azar\n\n");
        o.append("[misc]   # bloques, ambiente y avisos\n");
        o.append("# ---------------- Bloques ----------------\n");
        o.append("romper   = ").append(romper).append("   # zombis cavan y creepers explotan bloques (se regeneran al final)\n");
        o.append("por_tick = ").append(bloquesPorTick).append("      # máximo de bloques rotos por tick\n");
        o.append("irrompibles = ").append(ql(irrompibles)).append("\n");
        o.append("# ---------------- Ambiente (los colores van en cada raid) ----------------\n");
        o.append("oscurecer  = ").append(oscurecer).append("   # bossbar roja con oscurecimiento y niebla\n");
        o.append("# ---------------- Avisos ----------------\n");
        o.append("aviso        = ").append(q(tituloAviso)).append("\n");
        o.append("color        = ").append(hex(colorTitulo)).append("\n");
        o.append("segundos     = ").append(avisoSegundos).append("\n");
        o.append("bossbar      = ").append(q(tituloBossbar)).append("\n");
        o.append("snd_inicio   = ").append(ql(sonidoInicio)).append("\n");
        o.append("snd_oleada   = ").append(q(sonidoOleada)).append("\n");
        o.append("victoria     = ").append(q(tituloVictoria)).append("\n");
        o.append("snd_victoria = ").append(q(sonidoVictoria)).append("\n");
        o.append("volumen      = ").append(num(volumen)).append("\n\n");
        o.append("[raid_ambiente]   # colores de esta raid para jugadores con el mod\n");
        o.append("on = ").append(ambienteRaid).append("\n");
        o.append("luna = ").append(hex(lunaRaid)).append("\n");
        o.append("cielo = ").append(hex(cieloRaid)).append("\n");
        o.append("niebla = ").append(hex(nieblaRaid)).append("\n");
        o.append("particulas = ").append(q(particulasRaid)).append("\n");
        o.append("estrellas = ").append(hex(estrellasRaid)).append("\n");
        o.append("musica = ").append(q(musica)).append("\n\n");
        o.append("[orquesta]   # horda orquestada aplicada: tramos en orden \"desde-hasta:horda\" (oleadas de esa horda)\n");
        o.append("on = ").append(orquesta).append("\n");
        o.append("inicio = ").append(orqInicio).append("\n");
        o.append("fin = ").append(orqFin).append("\n");
        List<String> et = new ArrayList<>();
        for (Stage st : etapas) et.add(st.text());
        o.append("etapas = ").append(ql(et)).append("\n\n");
        o.append("[apocalipsis]\n");
        o.append("nombre = ").append(q(apocNombre)).append("\n");
        o.append("cada = ").append(apocCada).append("\n");
        o.append("primer = ").append(apocPrimer).append("\n");
        o.append("reunir = ").append(apocReunir).append("\n");
        o.append("musica = ").append(q(apocCancion)).append("   # canción del apocalipsis (.ogg subido desde el juego)\n\n");
        o.append("""
                # =====================================================
                #                       MOBS
                #  Cada bloque [mob] es un tipo de mob. Copia un bloque para añadir más, sin límite.
                #  armadura: casco, pechera, pantalón, botas ("" = vacío, "*" = el equipo normal del mob)
                #  arma / izq (mano izquierda): "" = vacío | si no lo escribes, usa el equipo normal del mob
                #     Los ítems pueden llevar componentes como en /give: "minecraft:bow[enchantments={levels:{'minecraft:power':2}}]"
                #  efectos: "id nivel" en romano (I = nivel 1, II = nivel 2...)
                #  encantamientos: "encantamiento:nivel, otro:nivel" (nivel en romano), siempre, en las piezas compatibles.
                #      Sin "minecraft:" = vanilla; los de mods con su ID:  "power:II, punch:I"  |  "protection:IV, mimod:robo_vida:II"
                #      Sin nivel ("power") = nivel máximo.
                #  peso: qué tanto sale este mob comparado con los demás (se reparte solo, siempre suma 100%)
                #  evo: cuánto sube o baja su peso en cada oleada. Admite NEGATIVOS: 1 = sale cada vez más,
                #       -1 = cada vez menos (nunca baja de 0), 0 = siempre igual.  Sin peso = al azar con los demás.
                # =====================================================
                """);
        for (MobCfg m : mobs) {
            o.append("\n[mob]\n");
            o.append("entidad = ").append(q(m.entidad)).append("\n");
            List<String> arm = new ArrayList<>(m.armadura);
            while (!arm.isEmpty() && "*".equals(arm.get(arm.size() - 1))) arm.remove(arm.size() - 1);
            if (!arm.isEmpty()) o.append("armadura = ").append(ql(arm)).append("\n");
            if (m.arma != null) o.append("arma = ").append(q(m.arma)).append("\n");
            if (m.izq != null) o.append("izq = ").append(q(m.izq)).append("\n");
            if (!m.efectos.isEmpty()) o.append("efectos = ").append(ql(m.efectos)).append("\n");
            if (!m.encant.isEmpty()) o.append("encantamientos = ").append(q(enchText(m.encant))).append("\n");
            if (m.peso != null) o.append("peso = ").append(num(m.peso)).append("\n");
            if (m.evolucion != 0) o.append("evo = ").append(num(m.evolucion)).append("\n");
        }
        return clean(o.toString());
    }

    /** Una horda orquestada guardada: solo la base (oleada 1) y las etapas. */
    /** Ticks que dura algo que empieza a "ini" y acaba a "fin" (si fin <= ini, al día siguiente). */
    public static int span(int ini, int fin) { int d = Math.floorMod(fin - ini, 24000); return d == 0 ? 24000 : d; }

    public static String orchToml(List<Stage> etapas, boolean mega, int inicio, int fin) { return orchToml(etapas, mega, inicio, fin, ""); }

    public static String orchToml(List<Stage> etapas, boolean mega, int inicio, int fin, String musica) {
        StringBuilder o = new StringBuilder("# Horda orquestada de Hordes Unleashed: tramos en orden, \"desde-hasta:horda\"\n");
        o.append("[orquesta]\non = true\napocalipsis = ").append(mega).append("\n");
        o.append("inicio = ").append(inicio).append("\nfin = ").append(fin).append("\n");
        if (musica != null && !musica.isBlank()) o.append("musica = ").append(q(musica)).append("\n");
        List<String> et = new ArrayList<>();
        for (Stage st : etapas) et.add(st.text());
        o.append("etapas = ").append(ql(et)).append("\n");
        return clean(o.toString());
    }

    /** "power:II" | "minecraft:power:II" | "mimod:robo_vida:3" | "power" (= nivel maximo). Tambien acepta "power II". */
    public static Ench parseEnchPublic(String tok) { return parseEnch(tok); }

    static Ench parseEnch(String tok) {
        String id = tok, lvl = "";
        String[] sp = tok.split("\\s+");
        if (sp.length == 2) { id = sp[0]; lvl = sp[1]; }
        else {
            int k = tok.lastIndexOf(':');
            if (k > 0 && tok.substring(k + 1).trim().matches("(?i)[IVXLC]+|\\d+")) {
                id = tok.substring(0, k).trim();
                lvl = tok.substring(k + 1).trim();
            }
        }
        if (!id.contains(":")) id = "minecraft:" + id;
        return new Ench(id.toLowerCase(java.util.Locale.ROOT), roman(lvl));
    }

    /** "IV" -> 4, "3" -> 3, vacío -> 0 (= nivel máximo del encantamiento). */
    public static int roman(Object o) {
        if (o instanceof Number n) return n.intValue();
        if (!(o instanceof String str) || str.isBlank()) return 0;
        String s = str.trim().toUpperCase();
        if (s.chars().allMatch(Character::isDigit)) return Integer.parseInt(s);
        int total = 0, prev = 0;
        for (int k = s.length() - 1; k >= 0; k--) {
            int v = switch (s.charAt(k)) {
                case 'I' -> 1; case 'V' -> 5; case 'X' -> 10; case 'L' -> 50; case 'C' -> 100;
                default -> 0;
            };
            if (v < prev) total -= v; else { total += v; prev = v; }
        }
        return total;
    }
}
