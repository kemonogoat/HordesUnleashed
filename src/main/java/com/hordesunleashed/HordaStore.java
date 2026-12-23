package com.hordesunleashed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.neoforged.fml.loading.FMLPaths;

/** Archivos: la config activa y los presets (config/hordesunleashed_presets/*.toml). Lo usa el servidor y el GUI sin mundo. */
public final class HordaStore {
    private HordaStore() {}

    public static Path presetDir() { return FMLPaths.CONFIGDIR.get().resolve("hordesunleashed_presets"); }

    /** kind "orch" = hordas orquestadas (subcarpeta orquestas/), cualquier otro = hordas individuales. */
    public static Path dir(String kind) { return "orch".equals(kind) ? presetDir().resolve("orquestas") : presetDir(); }

    public static Path exportDir() { return FMLPaths.CONFIGDIR.get().resolve("hordesunleashed_exports"); }

    /** Nombre de preset seguro para archivo. */
    public static String clean(String name) {
        String n = name == null ? "" : name.trim().replaceAll("[^A-Za-z0-9 _#\\-áéíóúÁÉÍÓÚñÑ]", "").trim();
        return n.length() > 48 ? n.substring(0, 48) : n;
    }

    public static String current() {
        try {
            Path p = HordaConfig.path();
            if (Files.exists(p)) return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException ignored) {}
        return HordaConfig.C.toToml();
    }

    public static Map<String, String> presets() { return presets(""); }

    /** Texto de una sola raid u horda guardada (null si no existe). */
    public static String preset(String kind, String name) {
        Path p = dir(kind).resolve(clean(name) + ".toml");
        try { return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : null; } catch (IOException e) { return null; }
    }

    public static Map<String, String> presets(String kind) {
        Map<String, String> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Path d = dir(kind);
        if (!Files.isDirectory(d)) return out;
        try (Stream<Path> s = Files.list(d)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String f = p.getFileName().toString();
                if (!f.endsWith(".toml")) continue;
                try { out.put(f.substring(0, f.length() - 5), Files.readString(p, StandardCharsets.UTF_8)); }
                catch (IOException ignored) {}
            }
        } catch (IOException ignored) {}
        return out;
    }

    /** Valida (lanza si el toml no sirve) y guarda como preset. */
    public static String savePreset(String name, String toml) throws IOException { return savePreset("", name, toml); }

    public static String savePreset(String kind, String name, String toml) throws IOException {
        String n = clean(name);
        if (n.isEmpty()) throw new IOException("Nombre de preset vacío");
        HordaConfig c = HordaConfig.parse(toml);
        String norm = "orch".equals(kind) ? HordaConfig.orchToml(c.etapas, c.mega, c.orqInicio, c.orqFin, c.apocMusica) : c.toToml();
        Files.createDirectories(dir(kind));
        Files.writeString(dir(kind).resolve(n + ".toml"), norm, StandardCharsets.UTF_8);
        HordeManager.presetsChanged();
        return n;
    }

    /** Carga una horda orquestada: línea de tiempo activa + sus etapas; si tiene base, sus mobs pasan a ser la horda cargada. */
    /** @return true si era un apocalipsis (va a su propio espacio). */
    public static boolean loadOrch(String name) throws IOException {
        String t = presets("orch").get(clean(name));
        if (t == null) throw new IOException(name);
        HordaConfig o = HordaConfig.parse(t);
        HordaConfig cur = HordaConfig.parse(current());
        if (o.mega) {   // apocalipsis: va a su propio espacio, la horda activa no cambia
            cur.apocNombre = clean(name);
            apply(cur.toToml());
            return true;
        }
        cur.orquesta = true;
        cur.cargadaRaid = false;
        cur.etapas.clear();
        cur.etapas.addAll(o.etapas);
        cur.orqInicio = o.orqInicio;
        cur.orqFin = o.orqFin;
        cur.cargada = clean(name);
        apply(cur.toToml());
        return false;
    }

    /** Renombra un preset (no pisa uno que ya exista). Devuelve el nombre final. */
    public static String renamePreset(String from, String to) throws IOException { return renamePreset("", from, to); }

    public static String renamePreset(String kind, String from, String to) throws IOException {
        String a = clean(from), b = clean(to);
        if (a.isEmpty() || b.isEmpty()) throw new IOException("nombre vacío");
        Path src = dir(kind).resolve(a + ".toml"), dst = dir(kind).resolve(b + ".toml");
        if (!Files.exists(src)) throw new IOException(a);
        if (!a.equalsIgnoreCase(b) && Files.exists(dst)) throw new IOException(b + " ya existe");
        Files.move(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        // el nombre nuevo se actualiza donde se usaba: horda activa, apocalipsis y orquestas que la incluyen
        HordaConfig cur = HordaConfig.parse(current());
        boolean changed = false;
        if ("orch".equals(kind)) {
            if (a.equals(cur.apocNombre)) { cur.apocNombre = b; changed = true; }
            if (cur.orquesta && a.equals(cur.cargada)) { cur.cargada = b; changed = true; }
        } else {
            if (!cur.orquesta && a.equals(cur.cargada)) { cur.cargada = b; changed = true; }
            for (HordaConfig.Stage st : cur.etapas) if (a.equals(st.preset)) { st.preset = b; changed = true; }
            for (Map.Entry<String, String> e : presets("orch").entrySet()) {
                HordaConfig o = HordaConfig.parse(e.getValue());
                boolean hit = false;
                for (HordaConfig.Stage st : o.etapas) if (a.equals(st.preset)) { st.preset = b; hit = true; }
                if (hit) Files.writeString(dir("orch").resolve(e.getKey() + ".toml"),
                        HordaConfig.orchToml(o.etapas, o.mega, o.orqInicio, o.orqFin, o.apocMusica), StandardCharsets.UTF_8);
            }
        }
        HordeManager.presetsChanged();
        if (changed) apply(cur.toToml());
        return b;
    }

    /** Carga un preset como horda actual: copia SUS MOBS a hordesunleashed.toml (las opciones globales no cambian). */
    public static void loadPreset(String name) throws IOException {
        String t = presets().get(clean(name));
        if (t == null) throw new IOException(name);
        HordaConfig cur = HordaConfig.parse(current());
        HordaConfig p = HordaConfig.parse(t);
        copyHorde(p, cur);
        // una raid suelta es una línea de tiempo de un solo tramo (todas sus oleadas)
        cur.orquesta = true;
        cur.cargadaRaid = true;
        cur.etapas.clear();
        cur.etapas.add(new HordaConfig.Stage(1, 0, clean(name)));
        cur.orqInicio = cur.orqFin = -1;
        cur.cargada = clean(name);
        apply(cur.toToml());
    }

    /** Copia los mobs y las opciones propias de una horda (oleadas, maxspawn, avisos...). Las globales no se tocan. */
    public static void copyHorde(HordaConfig from, HordaConfig to) {
        to.mobs.clear();
        to.mobs.addAll(from.mobs);
        to.intervalo = from.intervalo;
        to.mobsInicio = from.mobsInicio;
        to.mobsFinal = from.mobsFinal;
        to.maxSpawn = from.maxSpawn;
        to.distancia = from.distancia;
        to.romper = from.romper;
        to.oscurecer = from.oscurecer;
        to.tituloAviso = from.tituloAviso;
        to.colorTitulo = from.colorTitulo;
        to.avisoSegundos = from.avisoSegundos;
        to.tituloBossbar = from.tituloBossbar;
        to.sonidoInicio = new java.util.ArrayList<>(from.sonidoInicio);
        to.sonidoOleada = from.sonidoOleada;
        to.tituloVictoria = from.tituloVictoria;
        to.sonidoVictoria = from.sonidoVictoria;
        to.volumen = from.volumen;
        to.ambienteRaid = from.ambienteRaid;
        to.lunaRaid = from.lunaRaid;
        to.cieloRaid = from.cieloRaid;
        to.nieblaRaid = from.nieblaRaid;
        to.particulasRaid = from.particulasRaid;
        to.habilidades = from.habilidades;
        to.equipoAzar = from.equipoAzar;
        to.estrellasRaid = from.estrellasRaid;
        to.musica = from.musica;
    }

    public static void deletePreset(String name) throws IOException { deletePreset("", name); }

    public static void deletePreset(String kind, String name) throws IOException {
        String n = clean(name);
        if (n.isEmpty()) return;
        Files.deleteIfExists(dir(kind).resolve(n + ".toml"));
        HordeManager.presetsChanged();
        // si era la horda aplicada (o el apocalipsis), deja de estarlo
        HordaConfig cur = HordaConfig.parse(current());
        boolean ch = false;
        if ("orch".equals(kind) && cur.orquesta && n.equals(cur.cargada)) {
            cur.orquesta = false;
            cur.etapas.clear();
            cur.orqInicio = cur.orqFin = -1;
            cur.cargada = "";
            ch = true;
        }
        if ("orch".equals(kind) && n.equals(cur.apocNombre)) { cur.apocNombre = ""; ch = true; }
        if (!"orch".equals(kind) && !cur.orquesta && n.equals(cur.cargada)) { cur.cargada = ""; ch = true; }
        if (ch) apply(cur.toToml());
        validate();
    }

    /**
     * Lo aplicado tiene que existir: si la horda aplicada o el apocalipsis ya no están (borrados a mano o con una
     * versión vieja), dejan de estar aplicados; las raids borradas se quitan de la horda aplicada y, si no le queda
     * ninguna, la horda deja de estar aplicada.
     */
    public static void validate() throws IOException {
        ensureDefaults();   // antes de leer la lista: si no, en una instalación nueva la horda de ejemplo "no existe" y se desaplica
        HordaConfig cur = HordaConfig.parse(current());
        Map<String, String> orchs = presets("orch"), raids = presets();
        boolean ch = false;
        if (cur.orquesta && !(cur.cargadaRaid ? raids : orchs).containsKey(cur.cargada)) { cur.orquesta = false; cur.etapas.clear(); ch = true; }
        if (cur.orquesta && cur.etapas.removeIf(st -> !st.isRest() && !raids.containsKey(st.preset))) ch = true;
        if (cur.orquesta && cur.etapas.stream().allMatch(HordaConfig.Stage::isRest)) { cur.orquesta = false; cur.etapas.clear(); ch = true; }
        if (!cur.orquesta && (!cur.cargada.isEmpty() || cur.cargadaRaid)) { cur.cargada = ""; cur.cargadaRaid = false; cur.orqInicio = cur.orqFin = -1; ch = true; }
        if (!cur.apocNombre.isEmpty() && !orchs.containsKey(cur.apocNombre)) { cur.apocNombre = ""; ch = true; }
        if (ch) apply(cur.toToml());
    }

    /** Raids y horda de ejemplo: se crean una vez (si faltan) la primera vez que arranca esta versión. */
    private static final String[][] DEFAULTS = {
            {"", "los_caidos", "Los Caídos"}, {"", "la_plaga", "La Plaga"}, {"", "asalto_illager", "Asalto Illager"},
            {"orch", "la_noche_roja", "La Noche Roja"}};

    public static void ensureDefaults() {
        // al cambiar los ejemplos se sube el número: se reescriben una vez (solo esos cuatro archivos)
        Path mark = presetDir().resolve(".ejemplos_2");
        if (Files.exists(mark)) return;
        try {
            for (String[] d : DEFAULTS) {
                Path to = dir(d[0]).resolve(d[2] + ".toml");
                try (java.io.InputStream in = HordaStore.class.getResourceAsStream("/defaults/" + d[1] + ".toml")) {
                    if (in == null) continue;
                    Files.createDirectories(dir(d[0]));
                    Files.write(to, in.readAllBytes());
                }
            }
            Files.createDirectories(presetDir());
            Files.writeString(mark, "ejemplos creados\n");
        } catch (IOException e) {
            HordaConfig.LOG.warn("[Hordes Unleashed] No se pudieron crear los ejemplos: {}", e.getMessage());
        }
    }

    /** Valida, guarda en hordesunleashed.toml y aplica (también a la horda activa si hay servidor). */
    public static void apply(String toml) throws IOException {
        HordaConfig c = HordaConfig.parse(toml);
        HordaConfig.saveAndApply(c);
        HordeEquip.resetWarnings();
        HordeManager.onConfigChanged();
    }
}
