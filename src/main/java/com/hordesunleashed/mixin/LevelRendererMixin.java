package com.hordesunleashed.mixin;

import com.hordesunleashed.client.ClientSky;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Luna roja durante la horda: justo después de poner la textura de la luna se cambia el color con el que se dibuja. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "renderSky(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V",
                    ordinal = 1, shift = At.Shift.AFTER), require = 0)
    private void hordesunleashed$redMoon(Matrix4f a, Matrix4f b, float pt, Camera cam, boolean fog, Runnable r, CallbackInfo ci) {
        if (ClientSky.amount(pt) <= 0.001f) return;
        float[] cur = RenderSystem.getShaderColor(), c = ClientSky.moon(pt);
        RenderSystem.setShaderColor(c[0], c[1], c[2], cur[3]);
    }
}
