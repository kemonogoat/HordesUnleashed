package com.hordesunleashed;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Red del editor de hordas. Todo es OPCIONAL: un cliente sin el mod entra igual al servidor, y un cliente con el mod
 * puede entrar a un servidor sin él (el GUI avisa). Solo operadores (nivel 2) pueden leer y cambiar la config.
 * Los datos van como NBT comprimido (el toml puede ser largo).
 */
public final class HordaNet {
    private HordaNet() {}

    private static ResourceLocation id(String p) { return ResourceLocation.fromNamespaceAndPath(HordaMod.ID, p); }

    /** C2S: abrir el editor (pide la config actual y los presets). */
    public record Open() implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.unit(new Open());
        @Override public Type<Open> type() { return TYPE; }
    }

    /** S2C: ambiente de la raid que manda ahora (luna, cielo y niebla) para los clientes que tienen el mod. */
    public record Sky(boolean on, boolean apoc, int moon, int sky, int fog, int stars, String particle,
                      String song, int fade) implements CustomPacketPayload {
        public static final Type<Sky> TYPE = new Type<>(id("sky"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Sky> CODEC = StreamCodec.of((buf, s) -> {
            buf.writeBoolean(s.on()); buf.writeBoolean(s.apoc());
            buf.writeInt(s.moon()); buf.writeInt(s.sky()); buf.writeInt(s.fog());
            buf.writeInt(s.stars()); buf.writeUtf(s.particle(), 256); buf.writeUtf(s.song(), 64); buf.writeVarInt(s.fade());
        }, buf -> new Sky(buf.readBoolean(), buf.readBoolean(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readInt(), buf.readUtf(256), buf.readUtf(64), buf.readVarInt()));
        @Override public Type<Sky> type() { return TYPE; }
    }

    /** S2C: huellas (sha1) de las canciones que pueden sonar; el cliente pide las que no tenga. */
    public record MusicList(java.util.List<String> sha1) implements CustomPacketPayload {
        public static final Type<MusicList> TYPE = new Type<>(id("music_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MusicList> CODEC = StreamCodec.of(
                (buf, m) -> buf.writeCollection(m.sha1(), (b, s) -> b.writeUtf(s, 64)),
                buf -> new MusicList(buf.readList(b -> b.readUtf(64))));
        @Override public Type<MusicList> type() { return TYPE; }
    }

    /** C2S: el cliente pide una canción que no tiene. */
    public record MusicReq(String sha1) implements CustomPacketPayload {
        public static final Type<MusicReq> TYPE = new Type<>(id("music_req"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MusicReq> CODEC = StreamCodec.of(
                (buf, m) -> buf.writeUtf(m.sha1(), 64), buf -> new MusicReq(buf.readUtf(64)));
        @Override public Type<MusicReq> type() { return TYPE; }
    }

    /** S2C: trozo de una canción. */
    public record MusicChunk(String sha1, int idx, int total, byte[] data) implements CustomPacketPayload {
        public static final Type<MusicChunk> TYPE = new Type<>(id("music_chunk"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MusicChunk> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeUtf(m.sha1(), 64); buf.writeVarInt(m.idx()); buf.writeVarInt(m.total()); buf.writeByteArray(m.data());
        }, buf -> new MusicChunk(buf.readUtf(64), buf.readVarInt(), buf.readVarInt(), buf.readByteArray(HordaMusic.DOWN_CHUNK + 16)));
        @Override public Type<MusicChunk> type() { return TYPE; }
    }

    /** C2S: trozo de una canción que sube un operador. */
    public record MusicUp(String name, int idx, int total, byte[] data) implements CustomPacketPayload {
        public static final Type<MusicUp> TYPE = new Type<>(id("music_up"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MusicUp> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeUtf(m.name(), 128); buf.writeVarInt(m.idx()); buf.writeVarInt(m.total()); buf.writeByteArray(m.data());
        }, buf -> new MusicUp(buf.readUtf(128), buf.readVarInt(), buf.readVarInt(), buf.readByteArray(HordaMusic.UP_CHUNK + 16)));
        @Override public Type<MusicUp> type() { return TYPE; }
    }

    /** S2C: aquí va a aparecer un mob (el suelo brilla 1,5 s y se apaga). */
    public record SpawnMark(double x, double y, double z, boolean apoc) implements CustomPacketPayload {
        public static final Type<SpawnMark> TYPE = new Type<>(id("spawn_mark"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SpawnMark> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeDouble(m.x()); buf.writeDouble(m.y()); buf.writeDouble(m.z()); buf.writeBoolean(m.apoc());
        }, buf -> new SpawnMark(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean()));
        @Override public Type<SpawnMark> type() { return TYPE; }
    }

    /** Envía el ambiente solo a quien tiene el mod (los demás ven el cielo rojo por biomas). */
    public static void sendSky(ServerPlayer p, Sky s) {
        if (p.connection.hasChannel(Sky.TYPE)) PacketDistributor.sendToPlayer(p, s);
    }

    /** C2S: acción (apply / preset_save / preset_delete) con nbt comprimido {action, name, toml}. */
    public record Action(byte[] blob) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(id("action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC =
                StreamCodec.composite(ByteBufCodecs.byteArray(1 << 21), Action::blob, Action::new);
        @Override public Type<Action> type() { return TYPE; }
    }

    /** S2C: estado del editor: {allowed, msg, ok, toml, presets:{nombre:toml}}. */
    public record Data(byte[] blob) implements CustomPacketPayload {
        public static final Type<Data> TYPE = new Type<>(id("data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC =
                StreamCodec.composite(ByteBufCodecs.byteArray(1 << 22), Data::blob, Data::new);
        @Override public Type<Data> type() { return TYPE; }
    }

    public static byte[] pack(CompoundTag t) {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            NbtIo.writeCompressed(t, o);
            return o.toByteArray();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    public static CompoundTag unpack(byte[] b) {
        try {
            return NbtIo.readCompressed(new ByteArrayInputStream(b), NbtAccounter.create(1 << 24));
        } catch (IOException e) {
            return new CompoundTag();
        }
    }

    /** Estado completo (lo usa el servidor y el modo sin mundo). msg = clave de traducción (hordesunleashed.msg.*) + args. */
    public static CompoundTag state(boolean allowed, boolean ok, String msg, String... args) {
        CompoundTag t = new CompoundTag();
        t.putBoolean("allowed", allowed);
        t.putBoolean("ok", ok);
        t.putString("msg", msg == null ? "" : msg);
        net.minecraft.nbt.ListTag al = new net.minecraft.nbt.ListTag();
        for (String a : args) al.add(net.minecraft.nbt.StringTag.valueOf(a == null ? "" : a));
        t.put("args", al);
        if (allowed) {
            try { HordaStore.validate(); } catch (Exception ignored) {}
            t.putString("toml", HordaStore.current());
            CompoundTag ps = new CompoundTag();
            for (Map.Entry<String, String> e : HordaStore.presets().entrySet()) ps.putString(e.getKey(), e.getValue());
            t.put("presets", ps);
            CompoundTag os = new CompoundTag();
            for (Map.Entry<String, String> e : HordaStore.presets("orch").entrySet()) os.putString(e.getKey(), e.getValue());
            t.put("orchs", os);
            CompoundTag songs = new CompoundTag();
            for (Map.Entry<String, String> e : HordaMusic.songs().entrySet()) songs.putString(e.getKey(), e.getValue());
            t.put("songs", songs);
        }
        return t;
    }

    /** Ejecuta una acción del editor. Devuelve el estado nuevo (con mensaje). */
    public static CompoundTag run(CompoundTag a) {
        String action = a.getString("action");
        String kind = a.getString("kind");
        try {
            switch (action) {
                case "apply" -> {
                    HordaStore.apply(a.getString("toml"));
                    return state(true, true, "applied");
                }
                case "preset_save" -> {
                    String n = HordaStore.savePreset(kind, a.getString("name"), a.getString("toml"));
                    return state(true, true, "preset_saved", n);
                }
                case "preset_delete" -> {
                    HordaStore.deletePreset(kind, a.getString("name"));
                    return state(true, true, "preset_deleted", a.getString("name"));
                }
                case "preset_rename" -> {
                    String n = HordaStore.renamePreset(kind, a.getString("name"), a.getString("to"));
                    return state(true, true, "preset_renamed", a.getString("name"), n);
                }
                case "preset_apply" -> {
                    if ("orch".equals(kind) && HordaStore.loadOrch(a.getString("name")))
                        return state(true, true, "apoc_applied", a.getString("name"));
                    if (!"orch".equals(kind)) HordaStore.loadPreset(a.getString("name"));
                    return state(true, true, "preset_applied", a.getString("name"));
                }
                default -> { return state(true, true, ""); }
            }
        } catch (Exception e) {
            return state(true, false, "error", String.valueOf(e.getMessage()));
        }
    }

    static void register(RegisterPayloadHandlersEvent e) {
        var r = e.registrar("1").optional();
        r.playToServer(Open.TYPE, Open.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            boolean op = sp.hasPermissions(2);
            PacketDistributor.sendToPlayer(sp, new Data(pack(state(op, op,
                    op ? "" : "only_ops"))));
        }));
        r.playToServer(Action.TYPE, Action.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!sp.hasPermissions(2)) {
                PacketDistributor.sendToPlayer(sp, new Data(pack(state(false, false, "only_ops"))));
                return;
            }
            CompoundTag res = run(unpack(p.blob()));
            HordaConfig.LOG.info("[Hordes Unleashed] {} usó el editor: {}", sp.getGameProfile().getName(), res.getString("msg"));
            PacketDistributor.sendToPlayer(sp, new Data(pack(res)));
            HordaMusic.announceAll(sp.getServer());   // en silencio: los demás bajan las canciones nuevas en segundo plano
            HordeManager.syncSky(false);
        }));
        r.playToClient(MusicList.TYPE, MusicList.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.ClientMusic.onList(p.sha1())));
        r.playToClient(MusicChunk.TYPE, MusicChunk.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.ClientMusic.onChunk(p)));
        r.playToClient(SpawnMark.TYPE, SpawnMark.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.SpawnGlow.add(p)));
        r.playToServer(MusicReq.TYPE, MusicReq.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) HordaMusic.request(sp, p.sha1());
        }));
        r.playToServer(MusicUp.TYPE, MusicUp.CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !sp.hasPermissions(2)) return;
            try {
                String done = HordaMusic.receive(sp, p.name(), p.idx(), p.total(), p.data());
                if (done != null) {
                    PacketDistributor.sendToPlayer(sp, new Data(pack(state(true, true, "song_uploaded", done))));
                    HordaMusic.announceAll(sp.getServer());
                }
            } catch (Exception ex) {
                PacketDistributor.sendToPlayer(sp, new Data(pack(state(true, false, "error", String.valueOf(ex.getMessage())))));
            }
        }));
        r.playToClient(Sky.TYPE, Sky.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.ClientSky.set(p)));
        r.playToClient(Data.TYPE, Data.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.ClientHooks.onData(unpack(p.blob()))));
    }
}
