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
            t.putString("toml", HordaStore.current());
            CompoundTag ps = new CompoundTag();
            for (Map.Entry<String, String> e : HordaStore.presets().entrySet()) ps.putString(e.getKey(), e.getValue());
            t.put("presets", ps);
            CompoundTag os = new CompoundTag();
            for (Map.Entry<String, String> e : HordaStore.presets("orch").entrySet()) os.putString(e.getKey(), e.getValue());
            t.put("orchs", os);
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
        }));
        r.playToClient(Data.TYPE, Data.CODEC, (p, ctx) -> ctx.enqueueWork(() -> com.hordesunleashed.client.ClientHooks.onData(unpack(p.blob()))));
    }
}
