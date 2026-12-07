package com.hordesunleashed.mixin;

import com.hordesunleashed.client.ClientSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cielo del color de la raid (solo en el mundo de la horda, el Overworld). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "getSkyColor(Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true, require = 0)
    private void hordesunleashed$skyColor(Vec3 pos, float pt, CallbackInfoReturnable<Vec3> cir) {
        if (((ClientLevel) (Object) this).dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        cir.setReturnValue(ClientSky.sky(cir.getReturnValue(), pt));
    }
}
