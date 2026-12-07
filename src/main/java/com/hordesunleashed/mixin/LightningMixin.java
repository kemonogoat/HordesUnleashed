package com.hordesunleashed.mixin;

import com.hordesunleashed.client.ClientSky;
import net.minecraft.client.renderer.entity.LightningBoltRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Rayos del apocalipsis: rojo ionizado muy brillante (las capas se suman y el centro queda casi blanco). */
@Mixin(LightningBoltRenderer.class)
public abstract class LightningMixin {
    @ModifyVariable(method = "quad", at = @At("HEAD"), ordinal = 4, argsOnly = true, require = 0)
    private static float hordesunleashed$r(float v) { return ClientSky.redLightning() ? 1.0f : v; }

    @ModifyVariable(method = "quad", at = @At("HEAD"), ordinal = 5, argsOnly = true, require = 0)
    private static float hordesunleashed$g(float v) { return ClientSky.redLightning() ? 0.32f : v; }

    @ModifyVariable(method = "quad", at = @At("HEAD"), ordinal = 6, argsOnly = true, require = 0)
    private static float hordesunleashed$b(float v) { return ClientSky.redLightning() ? 0.40f : v; }
}
