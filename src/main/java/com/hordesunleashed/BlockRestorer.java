package com.hordesunleashed;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Registra todo lo que la horda destruye y lo devuelve idéntico al terminar. */
public final class BlockRestorer {
    /** true mientras se regenera (para no cancelar los drops de bloques del jugador). */
    public static boolean restoring = false;

    private BlockRestorer() {}

    public static boolean isDecor(Entity e) {
        return e instanceof HangingEntity || e instanceof ArmorStand;
    }

    /** Guarda el estado original de una posición (solo la primera vez, o si no ha cambiado aún). */
    public static void snapshot(ServerLevel l, HordaData d, BlockPos pos) {
        BlockState s = l.getBlockState(pos);
        long k = pos.asLong();
        HordaData.Snap old = d.blocks.get(k);
        if (old != null && old.state() != s) return;   // ya fue modificado: conservar el original
        if (old == null && s.isAir()) return;
        BlockEntity be = l.getBlockEntity(pos);
        CompoundTag tag = be != null ? be.saveWithFullMetadata(l.registryAccess()) : null;
        d.blocks.put(k, new HordaData.Snap(s, tag));
        d.setDirty();
    }

    /** Registra la posición, sus vecinos, la columna de encima y retira decoraciones cercanas. */
    public static void snapshotArea(ServerLevel l, HordaData d, BlockPos pos) {
        snapshot(l, d, pos);
        for (Direction dir : Direction.values()) snapshot(l, d, pos.relative(dir));
        for (int i = 2; i <= 12; i++) {        // arena, cactus, caña, etc. que caen o se rompen en cadena
            BlockPos q = pos.above(i);
            if (l.getBlockState(q).isAir()) break;
            snapshot(l, d, q);
        }
        for (Entity e : l.getEntities((Entity) null, new AABB(pos).inflate(1.1), BlockRestorer::isDecor)) {
            CompoundTag t = new CompoundTag();
            if (e.saveAsPassenger(t)) d.entities.add(t);
            e.discard();
        }
        // vaciar contenedores para que no suelten su contenido (ya está guardado)
        if (l.getBlockEntity(pos) instanceof Clearable c) c.clearContent();
        d.setDirty();
    }

    public static void breakBlock(ServerLevel l, HordaData d, BlockPos pos, @Nullable Entity breaker) {
        snapshotArea(l, d, pos);
        l.destroyBlock(pos, false, breaker);
    }

    public static void restoreAll(ServerLevel l, HordaData d) {
        if (d.blocks.isEmpty() && d.entities.isEmpty()) return;
        restoring = true;
        int count = 0;
        try {
            List<BlockPos> changed = new ArrayList<>();
            for (Map.Entry<Long, HordaData.Snap> e : d.blocks.entrySet()) {
                BlockPos pos = BlockPos.of(e.getKey());
                BlockState original = e.getValue().state();
                BlockState cur = l.getBlockState(pos);
                if (cur == original) continue;                     // nunca se tocó
                // si el jugador puso un bloque en el hueco, se le devuelve como ítem
                if (!cur.isAir() && !cur.canBeReplaced() && cur.getFluidState().isEmpty())
                    Block.dropResources(cur, l, pos, l.getBlockEntity(pos));
                l.setBlock(pos, original, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                CompoundTag beTag = e.getValue().be();
                if (beTag != null) {
                    BlockEntity be = l.getBlockEntity(pos);
                    if (be != null) {
                        be.loadWithComponents(beTag, l.registryAccess());
                        be.setChanged();
                    }
                }
                changed.add(pos);
                count++;
            }
            // actualizar vecinos (agua, redstone) cuando todo ya está en su sitio
            for (BlockPos pos : changed) l.blockUpdated(pos, l.getBlockState(pos).getBlock());

            for (CompoundTag t : d.entities) {
                Entity e = EntityType.loadEntityRecursive(t, l, x -> x);
                if (e != null && l.getEntity(e.getUUID()) == null) l.addFreshEntity(e);
            }
            HordaConfig.LOG.info("[Hordes Unleashed] Regenerados {} bloques y {} entidades", count, d.entities.size());
        } finally {
            d.blocks.clear();
            d.entities.clear();
            d.setDirty();
            restoring = false;
        }
    }
}
