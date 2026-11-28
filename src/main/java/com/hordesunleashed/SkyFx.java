package com.hordesunleashed;

import io.netty.buffer.Unpooled;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Cielo / niebla / agua / plantas rojos SOLO para el cliente:
 * se generan biomas "fase" en un datapack y se envían biomas falsos a cada jugador.
 * El mundo real (spawns, nieve, cultivos) no cambia.
 */
public final class SkyFx {
    /** 0 = templado, 1 = frío (nieva), 2 = seco (sin lluvia). */
    private static final int[][] BASE = {
            // cielo, niebla, agua, niebla agua, pasto, hojas
            {0x78A7FF, 0xC0D8FF, 0x3F76E4, 0x050533, 0x91BD59, 0x77AB2F},
            {0x7FA1FF, 0xC0D8FF, 0x3D57D6, 0x050533, 0x80B497, 0x60A17B},
            {0x6EB1FF, 0xC0D8FF, 0x3F76E4, 0x050533, 0xBFB755, 0xAEA42A},
    };
    private static final String[] CLIMA = {
            "\"has_precipitation\":true,\"temperature\":0.8,\"downfall\":0.4",
            "\"has_precipitation\":true,\"temperature\":0.0,\"downfall\":0.5",
            "\"has_precipitation\":false,\"temperature\":2.0,\"downfall\":0.0",
    };

    private static int steps;                 // pasos fijados al arrancar (los biomas ya están generados)
    private static int phase, target;
    private static long nextStep;
    private static boolean ok;
    /** fake[juego][paso][variante]: juego 0 = horda normal (rojo suave), 1 = apocalipsis (rojo oscuro y tétrico) */
    private static Holder<Biome>[][][] fake;
    private static int set, wantSet;
    private static final String[] PREFIX = {"f", "a"};
    private static IdMap<Holder<Biome>> ids;
    private static final Map<Holder<Biome>, Integer> VARIANT = new IdentityHashMap<>();
    private static final Map<Long, byte[]> CACHE = new HashMap<>();

    private SkyFx() {}

    private static Path packDir() { return FMLPaths.GAMEDIR.get().resolve(HordaMod.ID + "_pack"); }

    // ---------------- datapack generado ----------------

    public static void writePack() {
        HordaConfig c = HordaConfig.C;
        steps = c.pasos;
        Path dir = packDir();
        Path biomes = dir.resolve("data/" + HordaMod.ID + "/worldgen/biome");
        try {
            if (Files.exists(biomes)) try (Stream<Path> old = Files.list(biomes)) {
                for (Path p : (Iterable<Path>) old::iterator) Files.deleteIfExists(p);
            }
            Files.createDirectories(biomes);
            Files.writeString(dir.resolve("pack.mcmeta"),
                    "{\"pack\":{\"pack_format\":48,\"description\":\"Hordes Unleashed - ambiente rojo (generado)\"}}",
                    StandardCharsets.UTF_8);
            for (int st = 0; st < 2; st++)
                for (int k = 1; k <= steps; k++)
                    for (int v = 0; v < 3; v++)
                        Files.writeString(biomes.resolve(PREFIX[st] + k + "_" + v + ".json"), biomeJson(c, k, v, st == 1), StandardCharsets.UTF_8);
        } catch (IOException e) {
            HordaConfig.LOG.error("[Hordes Unleashed] No se pudo generar el datapack de ambiente: {}", e.toString());
        }
    }

    /** Color de un canal: horda normal = mezcla suave con el original; apocalipsis = más oscuro. */
    private static int tone(int base, int col, boolean apoc) { return apoc ? scale(col, 0.55) : lerp(base, col, 0.55); }

    private static int scale(int c, double f) {
        return ((int) (((c >> 16) & 255) * f) << 16) | ((int) (((c >> 8) & 255) * f) << 8) | (int) ((c & 255) * f);
    }

    private static String biomeJson(HordaConfig c, int k, int v, boolean apoc) {
        double t = (double) k / steps;
        int[] b = BASE[v];
        int waterFogEnd = ((c.agua >> 1) & 0x7F7F7F);
        StringBuilder sb = new StringBuilder("{").append(CLIMA[v]).append(",\"effects\":{")
                .append("\"sky_color\":").append(lerp(b[0], tone(b[0], c.cielo, apoc), t))
                .append(",\"fog_color\":").append(lerp(b[1], tone(b[1], c.niebla, apoc), t))
                .append(",\"water_color\":").append(lerp(b[2], tone(b[2], c.agua, apoc), t))
                .append(",\"water_fog_color\":").append(lerp(b[3], tone(b[3], waterFogEnd, apoc), t))
                .append(",\"grass_color\":").append(lerp(b[4], tone(b[4], c.plantas, apoc), t))
                .append(",\"foliage_color\":").append(lerp(b[5], tone(b[5], c.plantas, apoc), t))
                .append(",\"mood_sound\":{\"sound\":\"minecraft:ambient.cave\",\"tick_delay\":6000,\"block_search_extent\":8,\"offset\":2.0}");
        if (c.particulas != null && !c.particulas.isBlank())
            sb.append(",\"particle\":{\"options\":{\"type\":\"").append(c.particulas.trim())
                    .append("\"},\"probability\":").append(String.format(java.util.Locale.ROOT, "%.4f", (apoc ? 0.035 : 0.006) * t)).append("}");
        sb.append("},\"spawners\":{},\"spawn_costs\":{},\"carvers\":{},\"features\":[]}");
        return sb.toString();
    }

    private static int lerp(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    public static void onAddPacks(AddPackFindersEvent ev) {
        if (ev.getPackType() != PackType.SERVER_DATA) return;
        Path dir = packDir();
        if (!Files.exists(dir.resolve("pack.mcmeta"))) return;
        PackLocationInfo info = new PackLocationInfo(HordaMod.ID + "_ambiente", Component.literal("Hordes Unleashed: ambiente"),
                PackSource.BUILT_IN, Optional.empty());
        Pack pack = Pack.readMetaAndCreate(info, new PathPackResources.PathResourcesSupplier(dir),
                PackType.SERVER_DATA, new PackSelectionConfig(true, Pack.Position.TOP, false));
        if (pack != null) ev.addRepositorySource(consumer -> consumer.accept(pack));
    }

    // ---------------- runtime ----------------

    @SuppressWarnings("unchecked")
    public static void init(MinecraftServer s) {
        Registry<Biome> reg = s.registryAccess().registryOrThrow(Registries.BIOME);
        ids = reg.asHolderIdMap();
        fake = new Holder[2][steps + 1][3];
        ok = true;
        for (int st = 0; st < 2; st++)
            for (int k = 1; k <= steps; k++)
                for (int v = 0; v < 3; v++) {
                    var h = reg.getHolder(ResourceKey.create(Registries.BIOME,
                            ResourceLocation.fromNamespaceAndPath(HordaMod.ID, PREFIX[st] + k + "_" + v)));
                    if (h.isEmpty()) ok = false; else fake[st][k][v] = h.get();
                }
        set = wantSet = 0;
        if (!ok) HordaConfig.LOG.warn("[Hordes Unleashed] Biomas de ambiente no cargados: el cielo rojo queda desactivado.");
        phase = 0;
        target = 0;
        VARIANT.clear();
        CACHE.clear();
    }

    public static void tick(ServerLevel l, boolean wanted) { tick(l, wanted, false); }

    /** apoc = usar el rojo oscuro del apocalipsis. Si cambia el juego de colores, primero se aclara y luego se tiñe. */
    public static void tick(ServerLevel l, boolean wanted, boolean apoc) {
        if (!ok) return;
        wantSet = apoc ? 1 : 0;
        if (phase == 0) set = wantSet;
        target = wanted && set == wantSet ? steps : 0;
        if (phase == target || l.getGameTime() < nextStep) return;
        phase += phase < target ? 1 : -1;
        nextStep = l.getGameTime() + Math.max(1, HordaConfig.C.transicion / steps);
        CACHE.clear();
        for (ServerPlayer p : l.players()) sendAll(l, p);
    }

    /** Chunk nuevo enviado durante la horda -> mandarlo ya en rojo. */
    public static void onChunkSent(ServerPlayer p, LevelChunk ch, ServerLevel l) {
        if (!ok || phase == 0 || l != HordeManager.ow) return;
        p.connection.send(new ClientboundChunksBiomesPacket(List.of(data(ch))));
    }

    private static void sendAll(ServerLevel l, ServerPlayer p) {
        List<ClientboundChunksBiomesPacket.ChunkBiomeData> batch = new ArrayList<>();
        p.getChunkTrackingView().forEach(cp -> {
            LevelChunk ch = l.getChunkSource().getChunkNow(cp.x, cp.z);
            if (ch == null) return;
            batch.add(data(ch));
            if (batch.size() >= 32) {
                p.connection.send(new ClientboundChunksBiomesPacket(List.copyOf(batch)));
                batch.clear();
            }
        });
        if (!batch.isEmpty()) p.connection.send(new ClientboundChunksBiomesPacket(List.copyOf(batch)));
    }

    private static ClientboundChunksBiomesPacket.ChunkBiomeData data(LevelChunk ch) {
        byte[] bytes = CACHE.computeIfAbsent(ch.getPos().toLong(), k -> encode(ch, phase));
        return new ClientboundChunksBiomesPacket.ChunkBiomeData(ch.getPos(), bytes);
    }

    private static byte[] encode(LevelChunk ch, int ph) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        for (LevelChunkSection sec : ch.getSections()) {
            PalettedContainerRO<Holder<Biome>> src = sec.getBiomes();
            PalettedContainer<Holder<Biome>> out =
                    new PalettedContainer<>(ids, map(src.get(0, 0, 0), ph), PalettedContainer.Strategy.SECTION_BIOMES);
            for (int x = 0; x < 4; x++)
                for (int y = 0; y < 4; y++)
                    for (int z = 0; z < 4; z++)
                        out.getAndSet(x, y, z, map(src.get(x, y, z), ph));
            out.write(buf);
        }
        byte[] arr = new byte[buf.readableBytes()];
        buf.readBytes(arr);
        buf.release();
        return arr;
    }

    private static Holder<Biome> map(Holder<Biome> real, int ph) {
        if (ph <= 0) return real;
        return fake[set][ph][VARIANT.computeIfAbsent(real, SkyFx::variant)];
    }

    private static int variant(Holder<Biome> h) {
        Biome b = h.value();
        if (!b.hasPrecipitation()) return 2;
        return b.getBaseTemperature() < 0.15f ? 1 : 0;
    }
}
