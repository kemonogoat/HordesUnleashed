package com.hordesunleashed.mixin;

import com.hordesunleashed.client.ClientSky;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Estrellas teñidas de rojos distintos durante la raid: se funden de las normales a las de color. */
@Mixin(LevelRenderer.class)
public abstract class StarsMixin {
    @Redirect(method = "renderSky(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V",
                    ordinal = 1), require = 0)
    private void hordesunleashed$stars(VertexBuffer vanilla, Matrix4f pose, Matrix4f proj, ShaderInstance sh) {
        float k = ClientSky.starAmount(0f);
        if (k <= 0.001f) { vanilla.drawWithShader(pose, proj, sh); return; }
        float[] c = RenderSystem.getShaderColor();
        float r = c[0], g = c[1], b = c[2], a = c[3];
        if (k < 0.999f) {
            RenderSystem.setShaderColor(r * (1 - k), g * (1 - k), b * (1 - k), a * (1 - k));
            vanilla.drawWithShader(pose, proj, sh);
        }
        VertexBuffer mine = ClientSky.stars();
        RenderSystem.setShaderColor(r * k, g * k, b * k, a * k);
        mine.bind();
        mine.drawWithShader(pose, proj, GameRenderer.getPositionColorShader());
        vanilla.bind();
        RenderSystem.setShaderColor(r, g, b, a);
    }
}
