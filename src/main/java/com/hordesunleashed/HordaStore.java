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
        String norm = "orch".equals(kind) ? HordaConfig.orchToml(c.etapas, c.mega, c.orqInicio, c.orqFin) : c.toToml();
        Files.createDirectories(dir(kind));
        Files.writeString(dir(kind).resolve(n + ".toml"), norm, StandardCharsets.UTF_8);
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
                        HordaConfig.orchToml(o.etapas, o.mega, o.orqInicio, o.orqFin), StandardCharsets.UTF_8);
            }
        }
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
        cur.orquesta = false;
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
        to.descanso = from.descanso;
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
    }

    public static void deletePreset(String name) throws IOException { deletePreset("", name); }

    public static void deletePreset(String kind, String name) throws IOException {
        String n = clean(name);
        if (!n.isEmpty()) Files.deleteIfExists(dir(kind).resolve(n + ".toml"));
    }

    /** Valida, guarda en hordesunleashed.toml y aplica (también a la horda activa si hay servidor). */
    public static void apply(String toml) throws IOException {
        HordaConfig c = HordaConfig.parse(toml);
        HordaConfig.saveAndApply(c);
        HordeEquip.resetWarnings();
        HordeManager.onConfigChanged();
    }
}
