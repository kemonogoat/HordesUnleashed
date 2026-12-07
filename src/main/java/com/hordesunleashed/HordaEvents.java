package com.hordesunleashed;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class HordaEvents {

    private static boolean inOverworld(Object level) {
        return HordeManager.ow != null && level == HordeManager.ow;
    }

    @SubscribeEvent
    public void onStarted(ServerStartedEvent e) { HordeManager.init(e.getServer()); }

    @SubscribeEvent
    public void onStopping(ServerStoppingEvent e) { HordeManager.shutdown(); }

    @SubscribeEvent
    public void onTick(ServerTickEvent.Post e) { HordeManager.tick(e.getServer()); }

    /** Al entrar, el cliente con el mod recibe el ambiente actual (luna roja, cielo y niebla de la raid). */
    @SubscribeEvent
    public void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp && HordeManager.ow != null)
            { HordaNet.sendSky(sp, HordeManager.skyNow()); HordaMusic.announce(sp); }
    }

    @SubscribeEvent
    public void onLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) {
        HordaMusic.forget(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent e) { HordaCommands.register(e.getDispatcher()); }

    @SubscribeEvent
    public void onJoin(EntityJoinLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel l)) return;
        Entity en = e.getEntity();
        if (en instanceof Mob m && HordeMobs.isHorde(m)) {
            if (inOverworld(l)) HordeMobs.track(m);
            return;
        }
        // arena/grava que cae o TNT activada desde un bloque registrado: se cancela (se regenera al final)
        if ((en instanceof FallingBlockEntity || en instanceof PrimedTnt) && inOverworld(l)
                && HordeManager.data != null && HordeManager.data.logged(en.blockPosition()))
            e.setCanceled(true);
    }

    @SubscribeEvent
    public void onLeave(EntityLeaveLevelEvent e) {
        if (e.getEntity() instanceof Mob m) HordeMobs.untrack(m);
    }

    /** Nunca sueltan nada: solo experiencia. */
    @SubscribeEvent
    public void onDrops(LivingDropsEvent e) {
        if (HordeMobs.isHorde(e.getEntity())) e.setCanceled(true);
    }

    /** Bloques registrados (antorchas que caen, cactus, etc.) no sueltan ítems: vuelven al final. */
    @SubscribeEvent
    public void onBlockDrops(BlockDropsEvent e) {
        if (BlockRestorer.restoring || !inOverworld(e.getLevel()) || HordeManager.data == null) return;
        if (e.getBreaker() instanceof Player) return;
        if (HordeManager.data.logged(e.getPos())) e.setCanceled(true);
    }

    /** Si un jugador rompe un bloque registrado que sigue intacto, deja de regenerarse (evita duplicar). */
    @SubscribeEvent
    public void onPlayerBreak(BlockEvent.BreakEvent e) {
        if (!inOverworld(e.getLevel()) || HordeManager.data == null) return;
        var snap = HordeManager.data.blocks.get(e.getPos().asLong());
        if (snap != null && snap.state() == e.getState()) {
            HordeManager.data.blocks.remove(e.getPos().asLong());
            HordeManager.data.setDirty();
        }
    }

    @SubscribeEvent
    public void onExplosion(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel l) || !inOverworld(l)) return;
        Explosion ex = e.getExplosion();
        if (!HordeMobs.isHorde(ex.getDirectSourceEntity()) && !HordeMobs.isHorde(ex.getIndirectSourceEntity())) return;
        // nunca dañan decoraciones ni ítems tirados
        e.getAffectedEntities().removeIf(en -> BlockRestorer.isDecor(en) || en instanceof ItemEntity);
        if (!HordeManager.canBreak()) {
            e.getAffectedBlocks().clear();
            return;
        }
        // la lista de irrompibles también protege de explosiones
        e.getAffectedBlocks().removeIf(p -> HordaConfig.C.irrompibles.contains(
                BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).toString()));
        for (var p : e.getAffectedBlocks())
            if (!l.getBlockState(p).isAir()) BlockRestorer.snapshotArea(l, HordeManager.data, p);
    }

    /** Las flechas de la horda no rompen cuadros, marcos ni soportes. */
    @SubscribeEvent
    public void onProjectile(ProjectileImpactEvent e) {
        if (e.getRayTraceResult() instanceof EntityHitResult hit && BlockRestorer.isDecor(hit.getEntity())
                && HordeMobs.isHorde(e.getProjectile().getOwner()))
            e.setCanceled(true);
    }

    /** Las habilidades de armas que usa un mob (jugador falso) no dañan a otros mobs de la horda. */
    @SubscribeEvent
    public void onSkillHit(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) {
        if (com.hordesunleashed.compat.WeaponSkills.isFake(e.getSource().getEntity()) && HordeMobs.isHorde(e.getEntity()))
            e.setCanceled(true);
    }

    /**
     * Golpe cuerpo a cuerpo de un mob de la horda: el arma de su mano aplica sus efectos al golpear (los de mods como
     * Ender Cataclysm, Celestisynth, Mowzie's Mobs... los ponen en hurtEnemy, que la IA de los mobs nunca llama).
     */
    @SubscribeEvent
    public void onMeleeHit(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) {
        if (!(e.getSource().getEntity() instanceof Mob m) || e.getSource().getDirectEntity() != m || !HordeMobs.isHorde(m)) return;
        var w = m.getMainHandItem();
        if (w.isEmpty() || BuiltInRegistries.ITEM.getKey(w.getItem()).getNamespace().equals("minecraft")) return;
        try { w.getItem().hurtEnemy(w, e.getEntity(), m); } catch (Exception ignored) {}   // algunas asumen un jugador
    }

    /** Endermen etc. de la horda no agarran bloques; los creepers solo rompen durante la horda. */
    @SubscribeEvent
    public void onGrief(EntityMobGriefingEvent e) {
        if (HordeMobs.isHorde(e.getEntity()))
            e.setCanGrief(e.getEntity() instanceof Creeper && HordeManager.canBreak());
    }

    @SubscribeEvent
    public void onSleep(CanPlayerSleepEvent e) {
        if (inOverworld(e.getLevel()) && HordeManager.blocksSleep())
            e.setProblem(Player.BedSleepingProblem.NOT_SAFE);
    }
}
