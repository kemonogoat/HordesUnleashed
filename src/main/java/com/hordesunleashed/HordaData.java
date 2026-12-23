package com.hordesunleashed;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Estado persistente: horda activa + registro de bloques/entidades a regenerar. */
public final class HordaData extends SavedData {
    public boolean active, apoc;
    public long startAbs, endAbs, nextAbs;
    public int wavesDone, totalWaves, hordeNumber;
    public long lastHordeDay = Long.MIN_VALUE, warnedDay = Long.MIN_VALUE, omenDay = Long.MIN_VALUE;

    /** posición -> estado original (el primero registrado gana). */
    public final LinkedHashMap<Long, Snap> blocks = new LinkedHashMap<>();
    /** entidades decorativas retiradas (cuadros, marcos, soportes de armadura). */
    public final List<CompoundTag> entities = new ArrayList<>();

    /** gone = lo quitó la horda: si al terminar hay algo en su sitio, lo puso un jugador. */
    public record Snap(BlockState state, @Nullable CompoundTag be, boolean gone) {}

    public static HordaData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(HordaData::new, HordaData::load, null), "horda");
    }

    public static HordaData load(CompoundTag t, HolderLookup.Provider reg) {
        HordaData d = new HordaData();
        d.active = t.getBoolean("active");
        d.apoc = t.getBoolean("apoc");
        d.startAbs = t.getLong("start");
        d.endAbs = t.getLong("end");
        d.nextAbs = t.getLong("next");
        d.wavesDone = t.getInt("waves");
        d.totalWaves = t.getInt("total");
        d.hordeNumber = t.getInt("number");
        if (t.contains("lastDay")) d.lastHordeDay = t.getLong("lastDay");
        if (t.contains("warnDay")) d.warnedDay = t.getLong("warnDay");
        if (t.contains("omenDay")) d.omenDay = t.getLong("omenDay");
        var blockLookup = reg.lookupOrThrow(Registries.BLOCK);
        for (Tag x : t.getList("blocks", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) x;
            BlockState s = NbtUtils.readBlockState(blockLookup, c.getCompound("s"));
            d.blocks.put(c.getLong("p"), new Snap(s, c.contains("be") ? c.getCompound("be") : null, c.getBoolean("g")));
        }
        for (Tag x : t.getList("ents", Tag.TAG_COMPOUND)) d.entities.add((CompoundTag) x);
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider reg) {
        t.putBoolean("active", active);
        t.putBoolean("apoc", apoc);
        t.putLong("start", startAbs);
        t.putLong("end", endAbs);
        t.putLong("next", nextAbs);
        t.putInt("waves", wavesDone);
        t.putInt("total", totalWaves);
        t.putInt("number", hordeNumber);
        t.putLong("lastDay", lastHordeDay);
        t.putLong("warnDay", warnedDay);
        t.putLong("omenDay", omenDay);
        ListTag bl = new ListTag();
        for (Map.Entry<Long, Snap> e : blocks.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("p", e.getKey());
            c.put("s", NbtUtils.writeBlockState(e.getValue().state()));
            if (e.getValue().be() != null) c.put("be", e.getValue().be());
            if (e.getValue().gone()) c.putBoolean("g", true);
            bl.add(c);
        }
        t.put("blocks", bl);
        ListTag el = new ListTag();
        el.addAll(entities);
        t.put("ents", el);
        return t;
    }

    public boolean logged(BlockPos pos) { return blocks.containsKey(pos.asLong()); }
}
