package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.block.GraveBedBlock;
import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.village.culture.GraveRenovation.Move;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Synchronous transfer of verified pairs. Restore every touched cell before returning on failure.
 * No archive entry or reservation changes until the entire write succeeds.
 */
final class GraveTransfer {
    private static final int FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record Cell(BlockState state, CompoundTag inscription) {}

    private GraveTransfer() {}

    private static Cell read(ServerLevel level, BlockPos pos) {
        return new Cell(
                level.getBlockState(pos),
                level.getBlockEntity(pos) instanceof GravestoneEntity stone
                        ? stone.saveWithoutMetadata(level.registryAccess())
                        : null);
    }

    private static void set(ServerLevel level, BlockPos p, BlockState state, CompoundTag data) {
        if (level.getBlockState(p) != state && !level.setBlock(p, state, FLAGS))
            throw new IllegalStateException("Cannot place at " + p);
        if (data != null) {
            if (!(level.getBlockEntity(p) instanceof GravestoneEntity stone))
                throw new IllegalStateException("Missing marker at " + p);
            stone.loadWithComponents(data, level.registryAccess());
            stone.setChanged();
            level.sendBlockUpdated(p, state, state, Block.UPDATE_CLIENTS);
        }
        if (level.getBlockState(p) != state)
            throw new IllegalStateException("Unexpected change at " + p);
    }

    private static void clear(ServerLevel level, BlockPos p) {
        set(level, p, Blocks.AIR.defaultBlockState(), null);
    }

    static boolean write(ServerLevel level, List<Move> moves, boolean models) {
        var edits =
                moves.stream()
                        .filter(m -> !m.reserved() && (models ? m.style() != m.next() : m.moves()))
                        .toList();
        var before = new LinkedHashMap<BlockPos, Cell>();
        for (var move : edits) {
            var head = read(level, move.from().head());
            if (head.inscription == null
                    || !head.inscription.hasUUID("Person")
                    || !move.person().equals(head.inscription.getUUID("Person"))) return false;
            before.put(move.from().head(), head);
            if (!models) before.put(move.from().foot(), read(level, move.from().foot()));
        }
        if (!models)
            for (var move : edits)
                for (var p : List.of(move.to().head(), move.to().foot())) {
                    if (before.containsKey(p)) continue;
                    if (!LoadedChunks.contains(level, p)
                            || !level.getBlockState(p).isAir()
                            || level.getBlockEntity(p) != null) return false;
                    before.put(p, read(level, p));
                }
        try {
            if (models) {
                for (var m : edits) {
                    var p = m.from().head();
                    set(
                            level,
                            p,
                            before.get(p).state.setValue(GravestoneBlock.STYLE, m.next()),
                            null);
                }
            } else {
                // Remove beds first. GravestoneBlock normally removes its own bed in onRemove.
                for (var m : edits) clear(level, m.from().foot());
                for (var m : edits) clear(level, m.from().head());
                for (var m : edits) {
                    var plot = m.to();
                    var head = before.get(m.from().head());
                    var foot = before.get(m.from().foot());
                    set(
                            level,
                            plot.head(),
                            head.state.setValue(GravestoneBlock.FACING, plot.facing()),
                            head.inscription);
                    set(
                            level,
                            plot.foot(),
                            foot.state.setValue(GraveBedBlock.FACING, plot.facing()),
                            null);
                }
            }
            return true;
        } catch (RuntimeException error) {
            Townsfolk.LOGGER.warn("Restoring graveyard after interrupted transfer", error);
            restore(level, before, models);
            return false;
        }
    }

    private static void restore(ServerLevel level, Map<BlockPos, Cell> before, boolean models) {
        if (!models)
            for (var block : List.of(ModBlocks.GRAVE_BED.get(), ModBlocks.GRAVESTONE.get()))
                for (var p : before.keySet()) if (level.getBlockState(p).is(block)) clear(level, p);
        before.forEach((p, cell) -> set(level, p, cell.state, cell.inscription));
    }
}
