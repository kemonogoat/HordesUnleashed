package com.hordesunleashed.compat;

import com.hordesunleashed.HordeMobs;
import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Armas de mods que la IA de un mob no sabe usar sola (el resto, espadas, hachas, guanteletes, arcos, ya funcionan):
 *  - Armas pesadas de Ender Cataclysm (Laser Gatling, cañones de hombro del Wither y del Vacío): disparan su
 *    proyectil de verdad, con su daño y sus explosiones.
 *  - Cualquier ítem arrojadizo (ProjectileItem): lanzas de coral, hachuelas de Illager Invasion, tridentes en mobs
 *    que no son ahogados, pociones arrojadizas, cargas de fuego, de viento... Se lanzan al jugador cada 2 s.
 * Las de ScorchedGuns las dispara su propio mod y las de TACZ van por TaczCompat.
 * Las habilidades de clic derecho de Celestisynth, Mowzie's Mobs o Bosses of Mass Destruction necesitan un jugador:
 * esas armas se usan cuerpo a cuerpo con todo su daño (y sus efectos al golpear, ver HordaEvents).
 */
public final class ModWeapons {
    private record Heavy(String projectile, int every, float speed, double range, String sound) {}

    private static final Map<String, Heavy> HEAVY = Map.of(
            "cataclysm:laser_gatling", new Heavy("cataclysm:laser_beam", 3, 2.4f, 28, "cataclysm:laser_gatling"),
            "cataclysm:wither_assault_shoulder_weapon", new Heavy("cataclysm:wither_howitzer", 70, 1.1f, 36, "minecraft:entity.wither.shoot"),
            "cataclysm:void_assault_shoulder_weapon", new Heavy("cataclysm:void_howitzer", 70, 1.1f, 36, "minecraft:entity.wither.shoot"));

    private static final Map<String, Optional<Constructor<?>>> CTORS = new HashMap<>();

    private ModWeapons() {}

    /** true = el arma la maneja esto (no hace falta la flecha genérica). */
    public static boolean use(ServerLevel l, Mob m, ItemStack w, LivingEntity tgt, double dist, long now, HordeMobs.State st) {
        if (w.isEmpty()) return false;
        Heavy h = HEAVY.get(BuiltInRegistries.ITEM.getKey(w.getItem()).toString());
        if (h != null) {
            if (dist > 3 && dist < h.range && now >= st.nextShot && m.hasLineOfSight(tgt)) {
                m.getNavigation().stop();
                m.getLookControl().setLookAt(tgt, 30f, 30f);
                if (fireHeavy(l, m, tgt, h)) st.nextShot = now + h.every;
                else st.nextShot = now + 100;
            }
            return true;
        }
        if (w.getItem() instanceof ProjectileItem pi) {
            if (m instanceof Drowned && w.getItem() instanceof TridentItem) return true;   // los ahogados ya lo lanzan solos
            if (dist >= 4 && dist <= 24 && now >= st.nextShot && m.hasLineOfSight(tgt)) {
                try {
                    Projectile pr = pi.asProjectile(l, m.getEyePosition(), w.copyWithCount(1), Direction.NORTH);
                    pr.setOwner(m);
                    if (pr instanceof AbstractArrow a) a.pickup = AbstractArrow.Pickup.DISALLOWED;   // no se puede recoger
                    aim(pr, m, tgt, 1.5f, 4f);
                    l.addFreshEntity(pr);
                    m.swing(InteractionHand.MAIN_HAND, true);
                    l.playSound(null, m.blockPosition(), SoundEvents.TRIDENT_THROW.value(), SoundSource.HOSTILE, 0.8f, 1f);
                } catch (Exception ignored) {}
                st.nextShot = now + 40;
            }
            return true;
        }
        return false;
    }

    private static void aim(Projectile pr, Mob m, LivingEntity tgt, float speed, float spread) {
        Vec3 eye = m.getEyePosition();
        pr.setPos(eye.x, eye.y - 0.1, eye.z);
        double dx = tgt.getX() - eye.x, dz = tgt.getZ() - eye.z, dy = tgt.getY(0.5) - eye.y;
        pr.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.12, dz, speed, spread);
    }

    private static boolean fireHeavy(ServerLevel l, Mob m, LivingEntity tgt, Heavy h) {
        Optional<EntityType<?>> type = EntityType.byString(h.projectile);
        if (type.isEmpty()) return false;
        Entity e = null;
        Vec3 dir = tgt.getEyePosition().subtract(m.getEyePosition()).normalize();
        try {
            Constructor<?> c = CTORS.computeIfAbsent(h.projectile, k -> {
                Entity probe = type.get().create(l);   // solo para conocer su clase (no se añade al mundo)
                return probe == null ? Optional.empty() : find(probe.getClass());
            }).orElse(null);
            if (c != null && c.getParameterCount() == 3) e = (Entity) c.newInstance(type.get(), l, m);   // (tipo, mundo, dueño)
            else if (c != null) e = (Entity) c.newInstance(m, dir, l, 5f);                              // láser: (dueño, dirección, mundo, daño)
            else e = type.get().create(l);
        } catch (Exception ex) {
            e = type.get().create(l);
        }
        if (!(e instanceof Projectile pr)) return false;
        pr.setOwner(m);
        aim(pr, m, tgt, h.speed, 1.5f);
        l.addFreshEntity(pr);
        m.swing(InteractionHand.MAIN_HAND, true);
        var snd = BuiltInRegistries.SOUND_EVENT.getOptional(net.minecraft.resources.ResourceLocation.tryParse(h.sound));
        snd.ifPresent(s -> l.playSound(null, m.blockPosition(), s, SoundSource.HOSTILE, 1f, 1f));
        return true;
    }

    private static Optional<Constructor<?>> find(Class<?> cls) {
        for (Constructor<?> c : cls.getConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 3 && p[0] == EntityType.class && p[1] == Level.class && p[2] == LivingEntity.class) return Optional.of(c);
        }
        for (Constructor<?> c : cls.getConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 4 && p[0] == LivingEntity.class && p[1] == Vec3.class && p[2] == Level.class && p[3] == float.class) return Optional.of(c);
        }
        return Optional.empty();
    }
}
