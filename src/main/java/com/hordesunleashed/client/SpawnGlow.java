package com.hordesunleashed.client;

import com.hordesunleashed.HordaNet;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Aviso de aparición: el suelo donde va a salir un mob brilla 1 s (círculo de luz con una columna tenue que sube)
 * y se apaga con un fundido de medio segundo, justo cuando sale el mob.
 */
public final class SpawnGlow {
    private record Mark(Vec3 pos, boolean apoc, long born) {}

    private static final List<Mark> MARKS = new ArrayList<>();
    private static final float LIT = 20f, FADE = 10f, SEG = 20;

    private SpawnGlow() {}

    public static void add(HordaNet.SpawnMark m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        MARKS.add(new Mark(new Vec3(m.x(), m.y(), m.z()), m.apoc(), mc.level.getGameTime()));
    }

    public static void clear() { MARKS.clear(); }

    public static void onRender(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || MARKS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { MARKS.clear(); return; }
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = mc.level.getGameTime() + pt;
        Vec3 cam = e.getCamera().getPosition();
        MultiBufferSource.BufferSource src = mc.renderBuffers().bufferSource();
        VertexConsumer vc = src.getBuffer(RenderType.lightning());
        PoseStack ps = e.getPoseStack() == null ? new PoseStack() : e.getPoseStack();
        Matrix4f m = ps.last().pose();
        MARKS.removeIf(k -> now - k.born > LIT + FADE + 2);
        for (Mark k : MARKS) {
            float age = (float) (now - k.born);
            float a = age < 4 ? age / 4f : age < LIT ? 1f : Math.max(0f, 1f - (age - LIT) / FADE);
            if (a <= 0f) continue;
            float pulse = 0.85f + 0.15f * (float) Math.sin(age * 0.6f);
            float r = k.apoc ? 1f : 0.35f, g = k.apoc ? 0.25f : 0.85f, b = k.apoc ? 0.2f : 1f;
            float x = (float) (k.pos.x - cam.x), y = (float) (k.pos.y - cam.y) + 0.03f, z = (float) (k.pos.z - cam.z);
            float r0 = 0.45f * pulse, r1 = 1.1f * pulse, al = 0.9f * a;
            for (int i = 0; i < SEG; i++) {
                double t0 = i / SEG * Math.PI * 2, t1 = (i + 1) / SEG * Math.PI * 2;
                float c0 = (float) Math.cos(t0), s0 = (float) Math.sin(t0), c1 = (float) Math.cos(t1), s1 = (float) Math.sin(t1);
                // centro brillante (casi blanco) -> anillo de color
                quad(vc, m, x, y, z, 0, 0, 0, 0, c1 * r0, s1 * r0, c0 * r0, s0 * r0,
                        mixW(r, 0.6f), mixW(g, 0.6f), mixW(b, 0.6f), al, r, g, b, al);
                // anillo que se desvanece hacia fuera
                quad(vc, m, x, y, z, c0 * r0, s0 * r0, c1 * r0, s1 * r0, c1 * r1, s1 * r1, c0 * r1, s0 * r1,
                        r, g, b, al, r, g, b, 0f);
                // columna de luz tenue que sube (las dos caras)
                float h = 1.6f * a, cr = 0.35f * pulse, ca = 0.35f * a;
                wall(vc, m, x, y, z, c0 * cr, s0 * cr, c1 * cr, s1 * cr, h, r, g, b, ca);
                wall(vc, m, x, y, z, c1 * cr, s1 * cr, c0 * cr, s0 * cr, h, r, g, b, ca);
            }
        }
        src.endBatch(RenderType.lightning());
    }

    private static float mixW(float c, float t) { return c + (1f - c) * t; }

    /** cuadrilátero en el suelo; los dos primeros vértices con un color y los dos últimos con otro */
    private static void quad(VertexConsumer vc, Matrix4f m, float x, float y, float z,
                             float ax, float az, float bx, float bz, float cx, float cz, float dx, float dz,
                             float r0, float g0, float b0, float a0, float r1, float g1, float b1, float a1) {
        vc.addVertex(m, x + ax, y, z + az).setColor(r0, g0, b0, a0);
        vc.addVertex(m, x + bx, y, z + bz).setColor(r0, g0, b0, a0);
        vc.addVertex(m, x + cx, y, z + cz).setColor(r1, g1, b1, a1);
        vc.addVertex(m, x + dx, y, z + dz).setColor(r1, g1, b1, a1);
        // y al revés, para que se vea sea cual sea el sentido de los vértices
        vc.addVertex(m, x + dx, y, z + dz).setColor(r1, g1, b1, a1);
        vc.addVertex(m, x + cx, y, z + cz).setColor(r1, g1, b1, a1);
        vc.addVertex(m, x + bx, y, z + bz).setColor(r0, g0, b0, a0);
        vc.addVertex(m, x + ax, y, z + az).setColor(r0, g0, b0, a0);
    }

    private static void wall(VertexConsumer vc, Matrix4f m, float x, float y, float z,
                             float ax, float az, float bx, float bz, float h, float r, float g, float b, float a) {
        vc.addVertex(m, x + ax, y, z + az).setColor(r, g, b, a);
        vc.addVertex(m, x + bx, y, z + bz).setColor(r, g, b, a);
        vc.addVertex(m, x + bx, y + h, z + bz).setColor(r, g, b, 0f);
        vc.addVertex(m, x + ax, y + h, z + az).setColor(r, g, b, 0f);
    }
}
