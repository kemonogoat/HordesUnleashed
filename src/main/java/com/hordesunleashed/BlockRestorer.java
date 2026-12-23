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
        if (old != null && (old.gone() || old.state() != s)) return;   // ya fue modificado: conservar el original
        if (old == null && s.isAir()) return;
        BlockEntity be = l.getBlockEntity(pos);
        CompoundTag tag = be != null ? be.saveWithFullMetadata(l.registryAccess()) : null;
        d.blocks.put(k, new HordaData.Snap(s, tag, false));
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
        d.setDirty();
    }

    /**
     * Antes de quitar un bloque ya registrado: se marca como roto y se vacía para que no suelte su contenido. Siempre justo
     * antes de quitarlo: si se vaciara y siguiera ahí, el siguiente registro guardaría el cofre vacío.
     */
    private static void markGone(ServerLevel l, HordaData d, BlockPos pos) {
        d.blocks.computeIfPresent(pos.asLong(), (k, s) -> new HordaData.Snap(s.state(), s.be(), true));
        if (l.getBlockEntity(pos) instanceof Clearable c) c.clearContent();
        d.setDirty();
    }

    /** Explosión de la horda: registra todos los bloques y luego los quita sin soltar ítems (se regeneran al final). */
    public static void explode(ServerLevel l, HordaData d, java.util.List<BlockPos> hit) {
        java.util.List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : hit) if (!l.getBlockState(p).isAir()) out.add(p);
        for (BlockPos p : out) snapshotArea(l, d, p);
        for (BlockPos p : out) {
            if (l.getBlockState(p).isAir()) continue;   // cayó con otro
            markGone(l, d, p);
            l.removeBlock(p, false);
        }
    }

    public static void breakBlock(ServerLevel l, HordaData d, BlockPos pos, @Nullable Entity breaker) {
        snapshotArea(l, d, pos);
        markGone(l, d, pos);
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
                boolean gone = e.getValue().gone(), same = cur.getBlock() == original.getBlock();
                if (cur == original && !gone) continue;            // nunca se tocó
                if (same && !gone) {   // sigue siendo el mismo bloque, solo cambió de estado (p. ej. medio cofre doble): conserva lo suyo
                    l.setBlock(pos, original, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    changed.add(pos);
                    continue;
                }
                // si el jugador puso un bloque en el hueco, se le devuelve como ítem (con lo que tuviera dentro)
                // (la hierba que se seca o se extiende sola entre bloques de tierra no la puso nadie)
                boolean soil = !gone && cur.is(net.minecraft.tags.BlockTags.DIRT) && original.is(net.minecraft.tags.BlockTags.DIRT);
                if (!soil && !cur.isAir() && !cur.canBeReplaced() && cur.getFluidState().isEmpty())
                    { Block.dropResources(cur, l, pos, l.getBlockEntity(pos)); l.removeBlock(pos, false); }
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
