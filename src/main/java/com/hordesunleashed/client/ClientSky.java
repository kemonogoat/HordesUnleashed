package com.hordesunleashed.client;

import com.hordesunleashed.HordaNet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Ambiente de la raid que manda, todo en el cliente y solo en el Overworld:
 *  - luna, cielo y niebla: se funden poco a poco (dura "transición" ticks) y cambian suave de una raid a otra;
 *  - partículas ambientales alrededor del jugador.
 */
public final class ClientSky {
    private static final HordaNet.Sky OFF = new HordaNet.Sky(false, false, 0, 0, 0, 0, "", "", 100);
    private static HordaNet.Sky s = OFF;
    /** 0 = sin horda, 1 = ambiente completo */
    private static float k, kPrev;
    /** color actual (va hacia el objetivo poco a poco al cambiar de raid) y objetivo */
    private static final float[] moon = {1, 1, 1}, sky = {1, 1, 1}, fog = {1, 1, 1};
    private static float[] moonT = moon.clone(), skyT = sky.clone(), fogT = fog.clone();
    private static long lastTick = -1;
    private static ParticleOptions particle;
    private static final RandomSource RNG = RandomSource.create();

    private ClientSky() {}

    public static void set(HordaNet.Sky n) {
        s = n;
        particle = null;
        // música: la del apocalipsis suena en bucle; la de cada raid, una vez
        ClientMusic.set(n.song(), n.apoc());
        if (!n.on()) return;
        if (n.stars() != starColor) { starColor = n.stars(); starsDirty = true; }
        float d = n.apoc() ? 0.55f : 1f;   // apocalipsis: más oscuro
        moonT = rgb(n.moon(), 1f);
        skyT = rgb(n.sky(), d);
        fogT = rgb(n.fog(), d);
        if (k <= 0.001f) { copy(moonT, moon); copy(skyT, sky); copy(fogT, fog); }
        ResourceLocation rl = n.particle().isBlank() ? null : ResourceLocation.tryParse(n.particle().trim());
        if (rl != null && BuiltInRegistries.PARTICLE_TYPE.get(rl) instanceof ParticleOptions po) particle = po;
    }

    private static void copy(float[] a, float[] b) { System.arraycopy(a, 0, b, 0, 3); }

    private static float[] rgb(int c, float m) {
        return new float[]{((c >> 16) & 255) / 255f * m, ((c >> 8) & 255) / 255f * m, (c & 255) / 255f * m};
    }

    private static boolean overworld() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.dimension() == Level.OVERWORLD;
    }

    /** Un paso por tick del cliente. */
    private static void step() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { k = kPrev = 0; return; }
        long t = mc.level.getGameTime();
        if (t == lastTick) return;
        lastTick = t;
        kPrev = k;
        float d = 1f / Math.max(1, s.fade());
        k = s.on() ? Math.min(1f, k + d) : Math.max(0f, k - d);
        approach(moon, moonT, d);
        approach(sky, skyT, d);
        approach(fog, fogT, d);
    }

    private static void approach(float[] c, float[] t, float d) {
        for (int i = 0; i < 3; i++) c[i] += Math.max(-d, Math.min(d, t[i] - c[i]));
    }

    public static float amount(float pt) {
        step();
        return overworld() ? kPrev + (k - kPrev) * pt : 0f;
    }

    /** Color de la luna (multiplica a su textura). */
    public static float[] moon(float pt) {
        float a = amount(pt);
        return new float[]{1 + (moon[0] - 1) * a, 1 + (moon[1] - 1) * a, 1 + (moon[2] - 1) * a};
    }

    /** Tiñe un color vanilla hacia el de la raid conservando su brillo (de noche sigue oscuro). */
    private static Vec3 tint(Vec3 v, float[] t, float a) {
        if (a <= 0.001f) return v;
        double lum = (v.x + v.y + v.z) / 3, tl = Math.max(0.05, (t[0] + t[1] + t[2]) / 3);
        double m = Math.min(3, lum / tl * 1.6);
        return v.lerp(new Vec3(t[0] * m, t[1] * m, t[2] * m), a);
    }

    public static Vec3 sky(Vec3 v, float pt) { return tint(v, sky, amount(pt)); }

    public static void onFog(ViewportEvent.ComputeFogColor e) {
        float a = amount((float) e.getPartialTick());
        if (a <= 0.001f) return;
        Vec3 v = tint(new Vec3(e.getRed(), e.getGreen(), e.getBlue()), fog, a);
        e.setRed((float) v.x);
        e.setGreen((float) v.y);
        e.setBlue((float) v.z);
    }

    /** Partículas ambientales alrededor del jugador (más densas en el apocalipsis). */
    public static void onTick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        step();
        if (particle == null || k < 0.3f || !overworld() || mc.player == null) return;
        int n = (int) ((s.apoc() ? 14 : 6) * k);
        BlockPos c = mc.player.blockPosition();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            p.set(c.getX() + RNG.nextInt(41) - 20, c.getY() + RNG.nextInt(21) - 8, c.getZ() + RNG.nextInt(41) - 20);
            if (!mc.level.getBlockState(p).isAir()) continue;
            mc.level.addParticle(particle, p.getX() + RNG.nextDouble(), p.getY() + RNG.nextDouble(), p.getZ() + RNG.nextDouble(), 0, 0, 0);
        }
    }

    /** Rayos rojo-blanco ionizados: durante la tormenta del apocalipsis. */
    public static boolean redLightning() { return s.on() && s.apoc() && k > 0.3f && overworld(); }

    // ---------------- estrellas: cada una con un tono de rojo distinto alrededor del color de la raid

    private static int starColor = 0xFF4A3A;
    private static boolean starsDirty = true;
    private static com.mojang.blaze3d.vertex.VertexBuffer starBuf;

    /** cuánto se ven las estrellas rojas (0 = las normales) */
    public static float starAmount(float pt) { return amount(pt); }

    /** Mismas posiciones que las estrellas de Minecraft (misma semilla), con color por estrella. */
    public static com.mojang.blaze3d.vertex.VertexBuffer stars() {
        if (starBuf != null && !starsDirty) return starBuf;
        starsDirty = false;
        if (starBuf == null) starBuf = new com.mojang.blaze3d.vertex.VertexBuffer(com.mojang.blaze3d.vertex.VertexBuffer.Usage.STATIC);
        float[] hsv = java.awt.Color.RGBtoHSB((starColor >> 16) & 255, (starColor >> 8) & 255, starColor & 255, null);
        RandomSource r = RandomSource.create(10842L), tone = RandomSource.create(4471L);
        com.mojang.blaze3d.vertex.BufferBuilder b = com.mojang.blaze3d.vertex.Tesselator.getInstance().begin(
                com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
        for (int j = 0; j < 1500; j++) {
            float f1 = r.nextFloat() * 2f - 1f, f2 = r.nextFloat() * 2f - 1f, f3 = r.nextFloat() * 2f - 1f;
            float f4 = 0.15f + r.nextFloat() * 0.1f, f5 = net.minecraft.util.Mth.lengthSquared(f1, f2, f3);
            if (f5 <= 0.010000001f || f5 >= 1f) continue;
            org.joml.Vector3f v = new org.joml.Vector3f(f1, f2, f3).normalize(100f);
            float f6 = (float) (r.nextDouble() * Math.PI * 2);
            org.joml.Quaternionf q = new org.joml.Quaternionf().rotateTo(new org.joml.Vector3f(0, 0, -1), v).rotateZ(f6);
            // tono: carmesí, escarlata, naranja rojizo, rosa pálido... alrededor del color elegido
            float h = hsv[0] + (tone.nextFloat() - 0.5f) * 0.12f, sat = Math.min(1f, hsv[1] * (0.45f + tone.nextFloat() * 0.7f));
            float val = Math.min(1f, 0.65f + tone.nextFloat() * 0.45f);
            int c = java.awt.Color.HSBtoRGB(h - (float) Math.floor(h), sat, val);
            float cr = ((c >> 16) & 255) / 255f, cg = ((c >> 8) & 255) / 255f, cb = (c & 255) / 255f;
            b.addVertex(new org.joml.Vector3f(v).add(new org.joml.Vector3f(f4, -f4, 0).rotate(q))).setColor(cr, cg, cb, 1f);
            b.addVertex(new org.joml.Vector3f(v).add(new org.joml.Vector3f(f4, f4, 0).rotate(q))).setColor(cr, cg, cb, 1f);
            b.addVertex(new org.joml.Vector3f(v).add(new org.joml.Vector3f(-f4, f4, 0).rotate(q))).setColor(cr, cg, cb, 1f);
            b.addVertex(new org.joml.Vector3f(v).add(new org.joml.Vector3f(-f4, -f4, 0).rotate(q))).setColor(cr, cg, cb, 1f);
        }
        starBuf.bind();
        starBuf.upload(b.buildOrThrow());
        com.mojang.blaze3d.vertex.VertexBuffer.unbind();
        return starBuf;
    }

    public static void reset() {
        ClientMusic.reset();
        SpawnGlow.clear();
        s = OFF;
        k = kPrev = 0;
        particle = null;
    }
}
