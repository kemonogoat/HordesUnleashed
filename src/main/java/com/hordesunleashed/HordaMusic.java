package com.hordesunleashed;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Música de las raids y del apocalipsis, subida por el operador desde el editor (archivos .ogg).
 * El servidor guarda las canciones en config/hordesunleashed_music y se las manda a los clientes con el mod
 * en segundo plano, por trozos y sin avisar a nadie; el cliente las guarda en caché por su huella (sha1).
 */
public final class HordaMusic {
    public static final int MAX_BYTES = 30 * 1024 * 1024, UP_CHUNK = 30000, DOWN_CHUNK = 48 * 1024;

    private record Song(String name, String sha1, long size, long mtime, Path path) {}

    private static final Map<String, Song> CACHE = new HashMap<>();
    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<UUID, ArrayDeque<Down>> DOWNLOADS = new HashMap<>();

    private static final class Upload {
        final String name;
        final int total;
        int next;
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Upload(String name, int total) { this.name = name; this.total = total; }
    }

    private static final class Down {
        final String sha1;
        final byte[] data;
        int idx;
        Down(String sha1, byte[] data) { this.sha1 = sha1; this.data = data; }
        int total() { return Math.max(1, (data.length + DOWN_CHUNK - 1) / DOWN_CHUNK); }
    }

    private HordaMusic() {}

    public static Path dir() { return FMLPaths.CONFIGDIR.get().resolve("hordesunleashed_music"); }

    /** Nombre de archivo seguro: letras, números, espacios y -_().; siempre termina en .ogg */
    public static String clean(String name) {
        String n = name == null ? "" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^\\p{L}\\p{N} ._()\\-]", "").trim();
        if (n.toLowerCase().endsWith(".ogg")) n = n.substring(0, n.length() - 4).trim();
        if (n.length() > 60) n = n.substring(0, 60).trim();
        return n.isEmpty() ? "" : n + ".ogg";
    }

    /** Canciones disponibles: nombre -> huella. */
    public static synchronized Map<String, String> songs() {
        Map<String, String> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Path d = dir();
        if (!Files.isDirectory(d)) return out;
        try (Stream<Path> s = Files.list(d)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString();
                if (!n.toLowerCase().endsWith(".ogg")) continue;
                Song song = song(n);
                if (song != null) out.put(n, song.sha1);
            }
        } catch (IOException ignored) {}
        return out;
    }

    private static Song song(String name) {
        if (name == null || name.isBlank()) return null;
        Path p = dir().resolve(clean(name));
        try {
            if (!Files.isRegularFile(p)) return null;
            long size = Files.size(p), mt = Files.getLastModifiedTime(p).toMillis();
            Song c = CACHE.get(name);
            if (c != null && c.size == size && c.mtime == mt) return c;
            byte[] b = Files.readAllBytes(p);
            Song s = new Song(name, sha1(b), size, mt, p);
            CACHE.put(name, s);
            return s;
        } catch (IOException e) {
            return null;
        }
    }

    public static synchronized String sha1Of(String name) {
        Song s = song(name);
        return s == null ? "" : s.sha1;
    }

    public static String sha1(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(b)); }
        catch (Exception e) { return Integer.toHexString(java.util.Arrays.hashCode(b)); }
    }

    // ------------------------------------------------------------ subida (operador)

    /** Trozo de una canción que sube un operador. Devuelve el nombre guardado al terminar, si no null. */
    public static synchronized String receive(ServerPlayer p, String name, int idx, int total, byte[] data) throws IOException {
        if (total <= 0 || (long) total * UP_CHUNK > MAX_BYTES + UP_CHUNK) throw new IOException("canción demasiado grande (máx. 30 MB)");
        Upload u = UPLOADS.get(p.getUUID());
        if (idx == 0 || u == null) {
            String n = clean(name);
            if (n.isEmpty()) throw new IOException("nombre de archivo no válido");
            u = new Upload(n, total);
            UPLOADS.put(p.getUUID(), u);
        }
        if (idx != u.next) { UPLOADS.remove(p.getUUID()); throw new IOException("la subida se cortó, inténtalo de nuevo"); }
        u.buf.write(data);
        u.next++;
        if (u.next < u.total) return null;
        UPLOADS.remove(p.getUUID());
        byte[] all = u.buf.toByteArray();
        if (all.length < 4 || all[0] != 'O' || all[1] != 'g' || all[2] != 'g' || all[3] != 'S')
            throw new IOException("no es un archivo .ogg (Minecraft solo reproduce Ogg Vorbis)");
        Files.createDirectories(dir());
        Path tmp = dir().resolve(u.name + ".part");
        Files.write(tmp, all);
        Files.move(tmp, dir().resolve(u.name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        CACHE.remove(u.name);
        HordaConfig.LOG.info("[Hordes Unleashed] {} subió la canción {} ({} KB)", p.getGameProfile().getName(), u.name, all.length / 1024);
        return u.name;
    }

    // ------------------------------------------------------------ reparto a los clientes

    /** Canciones que pueden sonar con lo aplicado: las de las raids de la horda aplicada y la del apocalipsis. */
    public static synchronized Set<String> needed() {
        Set<String> out = new LinkedHashSet<>();
        HordaConfig c = HordaConfig.C;
        Map<String, String> raids = HordaStore.presets();
        List<HordaConfig.Stage> st = new ArrayList<>(c.orquesta ? c.etapas : List.of());
        HordaConfig ap = HordeManager.apocCfg();
        if (ap != null) {
            st.addAll(ap.etapas);
            String h = sha1Of(c.apocCancion);
            if (!h.isEmpty()) out.add(h);
        }
        for (HordaConfig.Stage s : st) {
            if (s.isRest() || !raids.containsKey(s.preset)) continue;
            try {
                String h = sha1Of(HordaConfig.parse(raids.get(s.preset)).musica);
                if (!h.isEmpty()) out.add(h);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Dice al jugador qué canciones necesita; él pide las que no tenga en caché. */
    public static void announce(ServerPlayer p) {
        if (p.connection.hasChannel(HordaNet.MusicList.TYPE))
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new HordaNet.MusicList(new ArrayList<>(needed())));
    }

    public static void announceAll(MinecraftServer s) {
        if (s == null) return;
        for (ServerPlayer p : s.getPlayerList().getPlayers()) announce(p);
    }

    /** El cliente pide una canción por su huella (solo las que pueden sonar). */
    public static synchronized void request(ServerPlayer p, String sha1) {
        if (!needed().contains(sha1)) return;
        for (Song s : CACHE.values()) {
            if (!s.sha1.equals(sha1)) continue;
            try {
                ArrayDeque<Down> q = DOWNLOADS.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
                for (Down d : q) if (d.sha1.equals(sha1)) return;
                q.add(new Down(sha1, Files.readAllBytes(s.path)));
            } catch (IOException ignored) {}
            return;
        }
    }

    /** Manda 1 trozo por tick a cada jugador que esté descargando (unos 1 MB/s, sin dar lag). */
    public static synchronized void tick(MinecraftServer s) {
        if (DOWNLOADS.isEmpty()) return;
        for (var it = DOWNLOADS.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = s.getPlayerList().getPlayer(e.getKey());
            Down d = e.getValue().peek();
            if (p == null || d == null) { it.remove(); continue; }
            int from = d.idx * DOWN_CHUNK, to = Math.min(d.data.length, from + DOWN_CHUNK);
            byte[] part = java.util.Arrays.copyOfRange(d.data, from, to);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new HordaNet.MusicChunk(d.sha1, d.idx, d.total(), part));
            if (++d.idx >= d.total()) e.getValue().poll();
        }
    }

    public static synchronized void forget(UUID player) {
        UPLOADS.remove(player);
        DOWNLOADS.remove(player);
    }
}
