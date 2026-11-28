package com.hordesunleashed.compat;

import com.hordesunleashed.HordaConfig;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * TACZ (Timeless and Classics Zero): trae la API para que cualquier criatura dispare sus armas (IGunOperator) pero
 * no la inteligencia que la use. Aquí se la damos a los mobs de la horda: sacan el arma, apuntan al jugador y disparan
 * con la cadencia del arma, con munición infinita. Todo por reflexión: si TACZ no está instalado, no hace nada.
 */
public final class TaczCompat {
    private static Boolean ok;
    private static Method holdGun, getIGun, curAmmo, setAmmo, fromLiving, initialData, draw, shoot;

    private TaczCompat() {}

    private static boolean ok() {
        if (ok != null) return ok;
        ok = false;
        if (!ModList.get().isLoaded("tacz")) return false;
        try {
            Class<?> iGun = Class.forName("com.tacz.guns.api.item.IGun");
            holdGun = iGun.getMethod("mainhandHoldGun", LivingEntity.class);
            getIGun = iGun.getMethod("getIGunOrNull", ItemStack.class);
            curAmmo = iGun.getMethod("getCurrentAmmoCount", ItemStack.class);
            setAmmo = iGun.getMethod("setCurrentAmmoCount", ItemStack.class, int.class);
            Class<?> op = Class.forName("com.tacz.guns.api.entity.IGunOperator");
            fromLiving = op.getMethod("fromLivingEntity", LivingEntity.class);
            initialData = op.getMethod("initialData");
            draw = op.getMethod("draw", Supplier.class);
            shoot = op.getMethod("shoot", Supplier.class, Supplier.class);
            ok = true;
            HordaConfig.LOG.info("[Hordes Unleashed] TACZ detectado: los mobs de la horda usarán sus armas");
        } catch (Throwable t) {
            HordaConfig.LOG.warn("[Hordes Unleashed] TACZ instalado pero su API cambió, sus armas no se usarán: {}", t.toString());
        }
        return ok;
    }

    /** ¿Lleva un arma de TACZ en la mano derecha? */
    public static boolean holdsGun(LivingEntity e) {
        if (!ok()) return false;
        try { return (boolean) holdGun.invoke(null, e); } catch (Throwable t) { return false; }
    }

    /** Prepara al mob como tirador y saca el arma (una vez). */
    public static void prepare(Mob m) {
        try {
            Object op = fromLiving.invoke(null, m);
            initialData.invoke(op);
            draw.invoke(op, (Supplier<ItemStack>) m::getMainHandItem);
        } catch (Throwable ignored) {}
    }

    /** Apunta al objetivo y dispara (la propia arma limita la cadencia). Munición infinita. */
    public static void fire(Mob m, LivingEntity tgt) {
        try {
            ItemStack st = m.getMainHandItem();
            Object g = getIGun.invoke(null, st);
            if (g != null && (int) curAmmo.invoke(g, st) <= 0) setAmmo.invoke(g, st, 999);
            double dx = tgt.getX() - m.getX(), dy = tgt.getEyeY() - m.getEyeY(), dz = tgt.getZ() - m.getZ();
            float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
            float pitch = (float) -(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
            m.setYRot(yaw);
            m.setYHeadRot(yaw);
            m.setXRot(pitch);
            shoot.invoke(fromLiving.invoke(null, m), (Supplier<Float>) () -> pitch, (Supplier<Float>) () -> yaw);
        } catch (Throwable ignored) {}
    }
}
