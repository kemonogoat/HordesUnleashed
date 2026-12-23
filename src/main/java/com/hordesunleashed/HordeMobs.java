package com.hordesunleashed;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Spawn y la IA de la horda, todo en el servidor y escalonado cada 10 ticks. */
public final class HordeMobs {
    public static final String TAG = "horda_mob";
    private static final String RANGED = "horda_ranged", OWNER = "horda_owner", WAVE = "horda_wave", SKILLS = "horda_skills";

    static final Set<Mob> ALIVE = new HashSet<>();
    /** mobs con un arma de TACZ en la mano (disparan cada tick que pueden) */
    private static final Set<Mob> GUNNERS = new HashSet<>();
    private static final Map<Integer, State> STATE = new HashMap<>();

    public static final class State {
        long nextSwap, nextLeap, nextPath;
        boolean sees;   // tirador de TACZ: ¿ve a su objetivo? (se mira cada 4 ticks)
        public long nextShot, nextSkill;
        Vec3 lastPos;
        BlockPos digPos;
        int digProgress;
    }

    private HordeMobs() {}

    public static boolean isHorde(@Nullable Entity e) {
        return e != null && e.getPersistentData().getBoolean(TAG);
    }

    public static void track(Mob m) { ALIVE.add(m); }

    public static void untrack(Mob m) {
        ALIVE.remove(m);
        GUNNERS.remove(m);
        STATE.remove(m.getId());
    }

    public static int alive() { return ALIVE.size(); }

    /** Jugador al que le tocó este mob (para repartir el maxspawn entre jugadores). */
    @Nullable
    public static java.util.UUID owner(Mob m) {
        CompoundTag pd = m.getPersistentData();
        return pd.hasUUID(OWNER) ? pd.getUUID(OWNER) : null;
    }

    public static void clear() {
        ALIVE.clear();
        GUNNERS.clear();
        STATE.clear();
    }

    // ===================== SPAWN =====================

    /** Crea el mob de la horda en "pos" (ya elegida y anunciada con las partículas de almas). */
    public static boolean spawnAt(ServerLevel l, HordaConfig.MobCfg cfg, LivingEntity target, Vec3 pos, RandomSource r,
                                  java.util.UUID owner, int wave, boolean skills, boolean gear) {
        Optional<EntityType<?>> type = EntityType.byString(cfg.entidad.trim());
        if (type.isEmpty()) { HordeEquip.warn("entidad " + cfg.entidad); return false; }
        Entity e = type.get().create(l);
        if (e == null) return false;
        e.moveTo(pos.x, pos.y, pos.z, r.nextFloat() * 360f, 0f);
        if (!l.noCollision(e)) { e.discard(); return false; }

        e.getPersistentData().putBoolean(TAG, true);
        e.getPersistentData().putUUID(OWNER, owner);
        e.getPersistentData().putInt(WAVE, wave);
        if (skills) e.getPersistentData().putBoolean(SKILLS, true);
        // ScorchedGuns da armas al azar a los mobs que aparecen: los de la horda ya traen su equipo.
        // Si les pones un arma suya en la mano, igual la disparan (ScorchedGuns lo detecta al equiparla).
        e.getPersistentData().putBoolean("scguns:GunnerChecked", true);
        if (e instanceof Mob m) {
            m.finalizeSpawn(l, l.getCurrentDifficultyAt(m.blockPosition()), MobSpawnType.EVENT, null);
            HordeEquip.equip(l, m, cfg);
            if (gear) HordeEquip.randomGear(l, m, r);
            m.setPersistenceRequired();
            m.setCanPickUpLoot(false);
            if (m instanceof Zombie z) z.setCanBreakDoors(false);   // las puertas se rompen con el sistema propio
            AttributeInstance follow = m.getAttribute(Attributes.FOLLOW_RANGE);
            if (follow != null && follow.getBaseValue() < 100) follow.setBaseValue(100);
            enrage(m, target);
        }
        if (e instanceof LivingEntity le) HordeEquip.effects(le, cfg);
        if (e instanceof LivingEntity le && HordeManager.apocNow()) apocBuff(le);
        return l.addFreshEntity(e);
    }

    private static final net.minecraft.resources.ResourceLocation APOC_HP =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("hordesunleashed", "apocalypse_health");

    /** Apocalipsis: todos los mobs con Resistencia I, Velocidad I y el doble de vida. */
    static void apocBuff(LivingEntity le) {
        le.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE, -1, 0, true, false));
        le.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, -1, 0, true, false));
        AttributeInstance hp = le.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null && !hp.hasModifier(APOC_HP)) {
            hp.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(APOC_HP, 1.0,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            le.setHealth(le.getMaxHealth());
        }
    }

    /** Todos los mobs de la horda van enfurecidos contra el jugador (también los neutrales: endermen, piglins, lobos...). */
    static void enrage(Mob m, LivingEntity target) {
        m.setTarget(target);
        m.setAggressive(true);
        if (m instanceof net.minecraft.world.entity.NeutralMob nm) {
            nm.setPersistentAngerTarget(target.getUUID());
            nm.setRemainingPersistentAngerTime(Integer.MAX_VALUE / 2);
        }
    }

    /** Punto en la superficie, repartido alrededor del jugador a la distancia de la horda. */
    @Nullable
    static Vec3 findPos(ServerLevel l, Player p, double dist, RandomSource r) {
        // los mobs solo se mueven en los chunks que el servidor simula: con "distancia de simulación" baja
        // (p. ej. 5 chunks) aparecer a 75 bloques los dejaría congelados, así que se acerca la distancia
        int sim = l.getServer().getPlayerList().getSimulationDistance();
        double maxD = Math.max(16, (sim - 2) * 16 - 4);
        dist = Math.min(dist, maxD);
        for (int a = 0; a < 16; a++) {
            double d = Math.max(12, dist - (a / 4) * 10.0) * (0.85 + r.nextDouble() * 0.15);
            double ang = r.nextDouble() * Math.PI * 2;
            int x = Mth.floor(p.getX() + Math.cos(ang) * d);
            int z = Mth.floor(p.getZ() + Math.sin(ang) * d);
            BlockPos probe = new BlockPos(x, p.getBlockY(), z);
            if (!l.isPositionEntityTicking(probe) || !l.getWorldBorder().isWithinBounds(probe)) continue;
            int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y <= l.getMinBuildHeight()) continue;
            BlockPos pos = new BlockPos(x, y, z);
            if (l.getFluidState(pos.below()).is(Fluids.LAVA) || l.getFluidState(pos.below()).is(Fluids.FLOWING_LAVA)) continue;
            return Vec3.atBottomCenterOf(pos);
        }
        return null;
    }

    /** Elige un mob según peso + evolución (normalizado, siempre suma 100%). */
    @Nullable
    public static HordaConfig.MobCfg pick(List<HordaConfig.MobCfg> ms, int wave, RandomSource r) {
        if (ms.isEmpty()) return null;
        double avg = ms.stream().filter(m -> m.peso != null).mapToDouble(m -> m.peso).average().orElse(1.0);
        double[] w = new double[ms.size()];
        double sum = 0;
        for (int i = 0; i < ms.size(); i++) {
            HordaConfig.MobCfg m = ms.get(i);
            double base = m.peso != null ? m.peso : avg;
            w[i] = Math.max(0, base + m.evolucion * wave);
            sum += w[i];
        }
        if (sum <= 0) return ms.get(r.nextInt(ms.size()));
        double x = r.nextDouble() * sum;
        for (int i = 0; i < w.length; i++) {
            x -= w[i];
            if (x <= 0) return ms.get(i);
        }
        return ms.get(ms.size() - 1);
    }

    // ===================== IA =====================

    public static void tick(ServerLevel l, long tick) {
        if (ALIVE.isEmpty()) return;
        for (Mob m : GUNNERS) {   // TACZ: disparan cuando ven al jugador (el arma marca la cadencia)
            LivingEntity t = m.getTarget();
            State st = STATE.get(m.getId());
            if (st == null || !m.isAlive() || t == null || !t.isAlive() || m.distanceToSqr(t) >= 64 * 64) continue;
            if ((m.getId() + tick) % 4 == 0) st.sees = m.hasLineOfSight(t);
            if (st.sees) com.hordesunleashed.compat.TaczCompat.fire(m, t);
        }
        if (tick % 20 == 0) glowLast();
        List<Mob> list = new ArrayList<>(ALIVE);
        for (Mob m : list) {
            if (m.isRemoved() || !m.isAlive()) { untrack(m); continue; }
            if (m.level() != l) continue;
            if ((m.getId() + tick) % 10 != 0) continue;     // cada mob piensa 1 vez cada 10 ticks
            step(l, m);
        }
    }

    private static void step(ServerLevel l, Mob m) {
        State st = STATE.computeIfAbsent(m.getId(), k -> new State());
        long now = l.getGameTime();

        LivingEntity tgt = m.getTarget();
        if (tgt == null || !tgt.isAlive() || (tgt instanceof Player p && (p.isSpectator() || p.isCreative()))) {
            Player np = l.getNearestPlayer(m.getX(), m.getY(), m.getZ(), 256, EntitySelector.NO_CREATIVE_OR_SPECTATOR);
            tgt = np;
        }
        if (tgt == null) { resetDig(l, m, st); return; }
        enrage(m, tgt);   // se reafirma cada 10 ticks: nunca se calman ni cambian de objetivo a otro mob

        double dist = m.distanceTo(tgt);
        // buscar camino es lo más caro de la horda: de lejos basta con acercarse, así que cada búsqueda (también las de la
        // IA vanilla) explora menos cuanto más lejos está; y si no hay camino no se insiste cada vez
        m.getNavigation().setMaxVisitedNodesMultiplier(dist > 48 ? 0.2f : dist > 24 ? 0.35f : 1f);
        if (dist > 3 && now >= st.nextPath && (m.getNavigation().isDone() || dist > 24)) {
            boolean ok = m.getNavigation().moveTo(tgt, 1.0);
            st.nextPath = now + (ok ? dist > 24 ? 40 : 10 : 30);
        }

        guns(l, m, st, tgt, dist, now);
        if (m.getPersistentData().getBoolean(SKILLS)) com.hordesunleashed.compat.WeaponSkills.tryUse(l, m, tgt, dist, now, st);
        if (m instanceof AbstractSkeleton || m instanceof Piglin) weaponSwap(l, m, st, dist, now);
        if ((m instanceof Spider || m instanceof AbstractSkeleton) && dist >= 4 && dist <= 12) leap(l, m, st, tgt, now);
        if (m instanceof Zombie) dig(l, m, st, tgt, dist);
    }

    /**
     * Armas de mods: TACZ (se apunta y dispara, ver TaczCompat) y armas a distancia que la IA vanilla no sabe usar
     * (p. ej. el arco maldito de Ender Cataclysm): disparan flechas normales cada 1,5 s.
     * Las de ScorchedGuns ya las dispara su propio mod. Las cuerpo a cuerpo (espadas, guanteletes...) se usan solas.
     */
    private static void guns(ServerLevel l, Mob m, State st, LivingEntity tgt, double dist, long now) {
        if (com.hordesunleashed.compat.TaczCompat.holdsGun(m)) {
            if (GUNNERS.add(m)) com.hordesunleashed.compat.TaczCompat.prepare(m);
            if (dist < 16 && m.hasLineOfSight(tgt)) m.getNavigation().stop();   // se queda quieto y dispara
            return;
        }
        GUNNERS.remove(m);
        ItemStack w = m.getMainHandItem();
        if (com.hordesunleashed.compat.ModWeapons.use(l, m, w, tgt, dist, now, st)) return;   // armas pesadas y arrojadizas
        if (!(w.getItem() instanceof ProjectileWeaponItem)) return;
        boolean vanilla = (m instanceof AbstractSkeleton && w.getItem() instanceof net.minecraft.world.item.BowItem)
                || (m instanceof net.minecraft.world.entity.monster.CrossbowAttackMob && w.getItem() instanceof net.minecraft.world.item.CrossbowItem);
        if (vanilla || now < st.nextShot || dist > 32 || !m.hasLineOfSight(tgt)) return;
        net.minecraft.world.entity.projectile.Arrow a = new net.minecraft.world.entity.projectile.Arrow(l, m, new ItemStack(Items.ARROW), w.copy());
        a.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.DISALLOWED;
        double dx = tgt.getX() - m.getX(), dz = tgt.getZ() - m.getZ(), dy = tgt.getY(0.33) - a.getY();
        a.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.6f, 6f);
        l.addFreshEntity(a);
        m.swing(InteractionHand.MAIN_HAND, true);
        l.playSound(null, m.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.HOSTILE, 1f, 1f);
        st.nextShot = now + 30;
    }

    /** En cada oleada, cuando le quedan 5 mobs o menos (y ya salieron todos), esos brillan para no perderlos de vista. */
    private static void glowLast() {
        Map<Integer, Integer> left = new HashMap<>();
        for (Mob m : ALIVE) left.merge(m.getPersistentData().getInt(WAVE), 1, Integer::sum);
        Map<Integer, Boolean> want = new HashMap<>();
        for (var e : left.entrySet()) want.put(e.getKey(), e.getValue() <= 5 && HordeManager.queuedFor(e.getKey()) == 0);
        for (Mob m : ALIVE) {
            boolean w = want.getOrDefault(m.getPersistentData().getInt(WAVE), false);
            if (m.hasGlowingTag() != w) m.setGlowingTag(w);
        }
    }

    /** Esqueletos y piglins: arco/ballesta de lejos, cuerpo a cuerpo de cerca. */
    private static void weaponSwap(ServerLevel l, Mob m, State st, double dist, long now) {
        if (now < st.nextSwap) return;
        ItemStack main = m.getMainHandItem();
        CompoundTag pd = m.getPersistentData();
        boolean ranged = main.getItem() instanceof ProjectileWeaponItem;
        if (ranged && dist < 4.0) {
            pd.put(RANGED, main.save(l.registryAccess()));
            ItemStack melee = m instanceof Piglin ? HordeEquip.vanish(l, new ItemStack(Items.GOLDEN_SWORD)) : ItemStack.EMPTY;
            m.setItemSlot(EquipmentSlot.MAINHAND, melee);
        } else if (!ranged && pd.contains(RANGED) && dist > 7.0) {
            ItemStack back = ItemStack.parseOptional(l.registryAccess(), pd.getCompound(RANGED));
            pd.remove(RANGED);
            m.setItemSlot(EquipmentSlot.MAINHAND, back);
        } else {
            return;
        }
        m.setDropChance(EquipmentSlot.MAINHAND, 0f);
        m.swing(InteractionHand.MAIN_HAND, true);
        l.playSound(null, m.blockPosition(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.HOSTILE, 0.5f, 1f);
        st.nextSwap = now + 60;
    }

    /** Arañas y esqueletos saltan hacia el jugador. */
    private static void leap(ServerLevel l, Mob m, State st, LivingEntity tgt, long now) {
        if (now < st.nextLeap || !m.onGround() || m.getRandom().nextFloat() > 0.3f || !m.hasLineOfSight(tgt)) return;
        Vec3 dir = new Vec3(tgt.getX() - m.getX(), 0, tgt.getZ() - m.getZ()).normalize().scale(0.9);
        m.setDeltaMovement(dir.x, 0.5, dir.z);
        m.hurtMarked = true;   // sincroniza la velocidad con los clientes
        l.sendParticles(ParticleTypes.CLOUD, m.getX(), m.getY(), m.getZ(), 6, 0.3, 0.1, 0.3, 0.02);
        l.playSound(null, m.blockPosition(), SoundEvents.GOAT_LONG_JUMP, SoundSource.HOSTILE, 1f, 1f);
        st.nextLeap = now + 80;
    }

    /** Zombis atascados cavan hacia el jugador, con animación de grietas. */
    private static void dig(ServerLevel l, Mob m, State st, LivingEntity tgt, double dist) {
        Vec3 pos = m.position();
        boolean stuck = st.lastPos != null && pos.distanceToSqr(st.lastPos) < 0.0625 && dist > 2.0;
        st.lastPos = pos;
        if (!stuck || !HordeManager.canBreak()) { resetDig(l, m, st); return; }

        BlockPos target = chooseBlock(l, m, tgt);
        if (target == null) { resetDig(l, m, st); return; }
        if (!target.equals(st.digPos)) {
            resetDig(l, m, st);
            st.digPos = target;
        }
        BlockState s = l.getBlockState(target);
        int req = Math.max(10, (int) (s.getDestroySpeed(l, target) * 45));
        st.digProgress += 10;
        m.swing(InteractionHand.MAIN_HAND, true);
        m.getLookControl().setLookAt(Vec3.atCenterOf(target));
        if (st.digProgress >= req) {
            if (HordeManager.breakBudget <= 0) return;
            HordeManager.breakBudget--;
            l.destroyBlockProgress(m.getId(), target, -1);
            BlockRestorer.breakBlock(l, HordeManager.data, target, m);
            st.digPos = null;
            st.digProgress = 0;
        } else {
            l.destroyBlockProgress(m.getId(), target, Math.min(9, st.digProgress * 10 / req));
        }
    }

    private static void resetDig(ServerLevel l, Mob m, State st) {
        if (st.digPos != null) l.destroyBlockProgress(m.getId(), st.digPos, -1);
        st.digPos = null;
        st.digProgress = 0;
    }

    public static void stopAllDigging(ServerLevel l) {
        for (Mob m : ALIVE) {
            State st = STATE.get(m.getId());
            if (st != null) resetDig(l, m, st);
        }
    }

    @Nullable
    private static BlockPos chooseBlock(ServerLevel l, Mob m, LivingEntity tgt) {
        Vec3 d = tgt.position().subtract(m.position());
        Direction dir = Direction.getNearest((float) d.x, 0f, (float) d.z);
        BlockPos b = m.blockPosition();
        BlockPos f = b.relative(dir);
        List<BlockPos> c;
        if (d.y > 1.5) c = List.of(b.above(2), f.above(2), f.above(), f);
        else if (d.y < -1.5) c = List.of(f, f.below(), b.below());
        else c = List.of(f.above(), f);
        for (BlockPos p : c) if (breakable(l, p)) return p;
        return null;
    }

    public static boolean breakable(ServerLevel l, BlockPos p) {
        BlockState s = l.getBlockState(p);
        if (s.isAir() || s.getCollisionShape(l, p).isEmpty()) return false;
        if (s.getDestroySpeed(l, p) < 0) return false;             // bedrock, barreras, portales...
        if (!l.getWorldBorder().isWithinBounds(p)) return false;
        return !HordaConfig.C.irrompible(s.getBlock());
    }
}
