package com.hordesunleashed.client;

import com.hordesunleashed.HordaMusic;
import com.hordesunleashed.HordaNet;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SelectMusicEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Música de las raids en el cliente: descarga en segundo plano (sin avisar) las canciones que manda el servidor,
 * las guarda en caché por su huella y suena la que toca en la categoría "Música" (respeta el volumen de cada jugador).
 * Mientras suena se calla la música normal de Minecraft. Cambios entre canciones con fundido.
 */
public final class ClientMusic {
    private static final Map<String, ByteArrayOutputStream> PARTS = new HashMap<>();
    private static final Set<String> ASKED = new HashSet<>();
    /** huella de la canción que debería sonar ("" = ninguna) y si va en bucle */
    private static String wanted = "";
    private static boolean wantLoop;
    private static Song playing;
    /** subidas del operador: trozos pendientes de mandar */
    private static final ArrayDeque<HordaNet.MusicUp> UPLOAD = new ArrayDeque<>();

    private ClientMusic() {}

    static Path dir() { return Minecraft.getInstance().gameDirectory.toPath().resolve("hordesunleashed_cache"); }

    private static Path file(String sha1) { return dir().resolve(sha1.replaceAll("[^0-9a-f]", "") + ".ogg"); }

    private static boolean has(String sha1) { return !sha1.isEmpty() && Files.isRegularFile(file(sha1)); }

    // ------------------------------------------------------------ descarga

    public static void onList(List<String> sha1s) {
        for (String h : sha1s) {
            if (has(h) || !ASKED.add(h)) continue;
            PacketDistributor.sendToServer(new HordaNet.MusicReq(h));
        }
    }

    public static void onChunk(HordaNet.MusicChunk c) {
        ByteArrayOutputStream b = c.idx() == 0 ? new ByteArrayOutputStream() : PARTS.get(c.sha1());
        if (b == null) return;
        b.writeBytes(c.data());
        PARTS.put(c.sha1(), b);
        if (c.idx() + 1 < c.total()) return;
        PARTS.remove(c.sha1());
        byte[] all = b.toByteArray();
        if (!HordaMusic.sha1(all).equals(c.sha1())) { ASKED.remove(c.sha1()); return; }
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(dir());
                Path tmp = dir().resolve(c.sha1() + ".part");
                Files.write(tmp, all);
                Files.move(tmp, file(c.sha1()), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {}
        });
    }

    // ------------------------------------------------------------ qué suena

    /** Del ambiente que manda el servidor: canción que toca ahora ("" = ninguna). */
    public static void set(String sha1, boolean loop) {
        wanted = sha1 == null ? "" : sha1;
        wantLoop = loop;
        if (!wanted.isEmpty() && !has(wanted) && ASKED.add(wanted)) PacketDistributor.sendToServer(new HordaNet.MusicReq(wanted));
    }

    public static boolean active() { return playing != null && !playing.isStopped(); }

    public static void onTick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 6 && !UPLOAD.isEmpty() && mc.getConnection() != null; i++) PacketDistributor.sendToServer(UPLOAD.poll());
        if (mc.level == null) { stop(); return; }
        if (playing != null) playing.started++;
        if (playing != null && (playing.isStopped() || !mc.getSoundManager().isActive(playing)) && playing.started > 40) {
            playing = null;   // terminó (las de raid suenan una vez; la del apocalipsis en bucle)
        }
        if (playing != null && !playing.sha1.equals(wanted)) playing.fadeOut = true;   // cambia la canción: se funde
        if (playing == null && !wanted.isEmpty() && has(wanted) && !wanted.equals(finished)) {
            playing = new Song(wanted, wantLoop);
            mc.getMusicManager().stopPlaying();
            mc.getSoundManager().play(playing);
        }
        if (playing != null) finished = wantLoop ? "" : playing.sha1;
        if (wanted.isEmpty()) finished = "";
    }

    /** la canción de una raid suena una vez: no se repite hasta que cambie */
    private static String finished = "";

    /** Mientras suena una canción de la horda, Minecraft no pone su música. */
    public static void onSelectMusic(SelectMusicEvent e) {
        if (active()) e.setMusic(null);
    }

    public static void stop() {
        if (playing != null) Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
        wanted = "";
        finished = "";
    }

    public static void reset() {
        stop();
        PARTS.clear();
        ASKED.clear();
        UPLOAD.clear();
    }

    // ------------------------------------------------------------ subida (operador, desde el editor)

    /** Sube un .ogg al servidor por trozos; el servidor contesta "song_uploaded" con el nombre guardado. */
    public static String upload(Path p, Consumer<String> error) {
        try {
            long size = Files.size(p);
            if (size > HordaMusic.MAX_BYTES) return "too_big";
            byte[] b = Files.readAllBytes(p);
            if (b.length < 4 || b[0] != 'O' || b[1] != 'g' || b[2] != 'g' || b[3] != 'S') return "not_ogg";
            String name = HordaMusic.clean(p.getFileName().toString());
            if (name.isEmpty()) return "bad_name";
            int total = Math.max(1, (b.length + HordaMusic.UP_CHUNK - 1) / HordaMusic.UP_CHUNK);
            List<HordaNet.MusicUp> parts = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                int from = i * HordaMusic.UP_CHUNK, to = Math.min(b.length, from + HordaMusic.UP_CHUNK);
                parts.add(new HordaNet.MusicUp(name, i, total, java.util.Arrays.copyOfRange(b, from, to)));
            }
            Minecraft.getInstance().execute(() -> UPLOAD.addAll(parts));
            return null;
        } catch (IOException e) {
            return "read";
        }
    }

    public static int uploading() { return UPLOAD.size(); }

    // ------------------------------------------------------------ reproducción desde archivo

    private static final class Song extends AbstractTickableSoundInstance {
        final String sha1;
        boolean fadeOut;
        int started;

        Song(String sha1, boolean loop) {
            super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("hordesunleashed", "song/" + sha1)),
                    SoundSource.MUSIC, RandomSource.create());
            this.sha1 = sha1;
            this.looping = loop;
            this.delay = 0;
            this.volume = 0.02f;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
        }

        @Override
        public WeighedSoundEvents resolve(SoundManager m) {
            this.sound = new Sound(getLocation(), ConstantFloat.of(1f), ConstantFloat.of(1f), 1, Sound.Type.FILE, true, false, 16);
            return new WeighedSoundEvents(getLocation(), null);
        }

        @Override public boolean canStartSilent() { return true; }

        @Override
        public CompletableFuture<AudioStream> getStream(SoundBufferLibrary lib, Sound s, boolean loop) {
            Path f = file(sha1);
            return CompletableFuture.supplyAsync(() -> {
                try {
                    InputStream in = Files.newInputStream(f);
                    return loop ? new LoopingAudioStream(JOrbisAudioStream::new, in) : new JOrbisAudioStream(in);
                } catch (IOException e) {
                    throw new java.util.concurrent.CompletionException(e);
                }
            }, Util.nonCriticalIoPool());
        }

        @Override
        public void tick() {
            if (fadeOut) {
                volume -= 1f / 40f;   // 2 s de fundido de salida
                if (volume <= 0f) { volume = 0f; stop(); }
            } else if (volume < 1f) volume = Math.min(1f, volume + 1f / 60f);   // 3 s de entrada
        }
    }
}
