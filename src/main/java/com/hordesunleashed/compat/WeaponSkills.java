package com.hordesunleashed.compat;

import com.hordesunleashed.HordaConfig;
import com.hordesunleashed.HordeMobs;
import com.mojang.authlib.GameProfile;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Habilidades de clic derecho de armas de mods (Celestisynth, Mowzie's Mobs, Bosses of Mass Destruction, Cataclysm...)
 * usadas por los mobs de la horda. Esas habilidades están hechas para un jugador, así que se usa un jugador falso
 * puesto en el lugar del mob, mirando a su objetivo, con una copia del arma: se "pulsa" clic derecho y, si el arma
 * se carga, se suelta como si se hubiera cargado 1 segundo. Si la habilidad empuja o teletransporta al jugador falso,
 * el mob se mueve igual. Lo que la habilidad haga a otros mobs de la horda se cancela (HordaEvents).
 * Es lo mejor que se puede hacer sin código de cada mod: las habilidades que dependen de animaciones o del tick del
 * jugador (algunas de Celestisynth) pueden no hacer nada. Un arma que falla se apunta y no se vuelve a intentar.
 */
public final class WeaponSkills {
    public static final GameProfile PROFILE = new GameProfile(UUID.fromString("6f1e1d3a-8b2c-4c55-9a0e-4b0a7d1e5a11"), "[Horda]");
    private static final Set<Item> BROKEN = new HashSet<>();

    private WeaponSkills() {}

    public static boolean isFake(Entity e) {
        return e instanceof FakePlayer fp && PROFILE.getId().equals(fp.getGameProfile().getId());
    }

    public static void tryUse(ServerLevel l, Mob m, LivingEntity tgt, double dist, long now, HordeMobs.State st) {
        ItemStack w = m.getMainHandItem();
        if (w.isEmpty() || now < st.nextSkill || dist > 18 || dist < 2) return;
        Item it = w.getItem();
        if (BROKEN.contains(it) || it instanceof ProjectileWeaponItem) return;   // los arcos ya disparan solos
        if (BuiltInRegistries.ITEM.getKey(it).getNamespace().equals("minecraft")) return;
        if (!m.hasLineOfSight(tgt)) return;
        st.nextSkill = now + 80 + m.getRandom().nextInt(80);   // cada 4-8 s
        FakePlayer fp = FakePlayerFactory.get(l, PROFILE);
        try {
            Vec3 eye = m.getEyePosition(), aim = tgt.getEyePosition().subtract(eye);
            float yaw = (float) (Mth.atan2(aim.z, aim.x) * (180 / Math.PI)) - 90f;
            float pitch = (float) -(Mth.atan2(aim.y, Math.sqrt(aim.x * aim.x + aim.z * aim.z)) * (180 / Math.PI));
            fp.moveTo(m.getX(), m.getY(), m.getZ(), yaw, pitch);
            fp.setYHeadRot(yaw);
            fp.setDeltaMovement(Vec3.ZERO);
            fp.setOnGround(true);
            fp.getCooldowns().removeCooldown(it);
            ItemStack copy = w.copy();
            fp.setItemInHand(InteractionHand.MAIN_HAND, copy);
            Vec3 before = fp.position();
            copy.use(l, fp, InteractionHand.MAIN_HAND);
            if (fp.isUsingItem()) {   // arma que se carga: se suelta como si se hubiera cargado 1 s
                int dur = copy.getUseDuration(fp);
                copy.releaseUsing(l, fp, Math.max(0, dur - 20));
                fp.stopUsingItem();
            }
            m.swing(InteractionHand.MAIN_HAND, true);
            // si la habilidad mueve al usuario (embestida, salto, teletransporte), el mob se mueve igual
            Vec3 dv = fp.getDeltaMovement();
            if (dv.lengthSqr() > 0.01) { m.setDeltaMovement(dv); m.hurtMarked = true; }
            if (fp.position().distanceToSqr(before) > 1.0) m.teleportTo(fp.getX(), fp.getY(), fp.getZ());
        } catch (Throwable ex) {
            BROKEN.add(it);
            HordaConfig.LOG.warn("[Hordes Unleashed] La habilidad de {} no funciona en mobs: {}", BuiltInRegistries.ITEM.getKey(it), ex.toString());
        } finally {
            fp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            fp.getInventory().clearContent();
        }
    }
}
