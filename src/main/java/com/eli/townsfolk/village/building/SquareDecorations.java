package com.eli.townsfolk.village.building;

import com.eli.townsfolk.block.FestivalDecorationBlock;
import com.eli.townsfolk.block.FestivalDecorationBlock.Kind;
import com.eli.townsfolk.block.FestivalDecorationBlock.Theme;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** A freestanding string of lights and ground ornaments confined to the event site. */
public final class SquareDecorations {
    private SquareDecorations() {}

    // Keep the day with each saved block. Another event may begin before an old chunk reloads.
    private static String key(long day) {
        return ModBlocks.FESTIVAL_DECORATION.getId() + "#" + day;
    }

    public static boolean clean(ServerLevel level, Village village, long activeDay) {
        boolean changed = false;
        if (village.decorDay != -1 && village.decorDay != activeDay) {
            village.decorDay = -1;
            changed = true;
        }
        if (village.decorPos.isEmpty()) return changed;
        String keep = activeDay == -1 ? "" : key(activeDay);
        for (int i = village.decorPos.size() - 1; i >= 0; i--) {
            if (village.decorBlock.get(i).equals(keep)) continue;
            BlockPos pos = BlockPos.of(village.decorPos.get(i));
            if (!LoadedChunks.contains(level, pos)) continue;
            // Do not touch the player's replacement, including a banner at a legacy location.
            if (level.getBlockState(pos).is(ModBlocks.FESTIVAL_DECORATION.get()))
                level.removeBlock(pos, false);
            village.decorPos.remove(i);
            village.decorBlock.remove(i);
            changed = true;
        }
        return changed;
    }

    public static void decorate(
            ServerLevel level, Village village, Market.Site site, Theme theme, long day) {
        if (theme == Theme.ALL_SOULS) {
            // Candle path, with an empty lane down the middle. No bright overhead lights.
            for (int z = -4; z <= 4; z += 2) {
                for (int x : new int[] {-1, 1}) {
                    prop(level, village, site, site.center().offset(x, 0, z), theme, day);
                }
            }
            return;
        }

        for (int radius : new int[] {4, 3, 2, 1}) {
            if (garland(level, village, site, radius, theme, day)) break;
        }
        int remaining =
                switch (theme) {
                    case NEW_YEAR -> 1;
                    case MARKET, CHRISTMAS -> 2;
                    default -> 4;
                };
        for (int radius : new int[] {3, 2, 4, 1}) {
            for (int x : new int[] {-radius, radius}) {
                for (int z : new int[] {radius, -radius}) {
                    if (prop(level, village, site, site.center().offset(x, 0, z), theme, day)
                            && --remaining == 0) return;
                }
            }
        }
    }

    private static boolean prop(
            ServerLevel level,
            Village village,
            Market.Site site,
            BlockPos column,
            Theme theme,
            long day) {
        var pos = Market.ground(level, site, column);
        return pos != null
                && accessible(level, village, site, pos)
                && place(level, village, pos, Kind.PROP, theme, Direction.SOUTH, day);
    }

    private static boolean accessible(
            ServerLevel level, Village village, Market.Site site, BlockPos pos) {
        if (site.square() != null && site.square().stallSpots.contains(pos)) return false;
        for (Long stall : village.stalls) if (BlockPos.of(stall).distSqr(pos) <= 1) return false;
        return Market.clearSite(level, village, pos);
    }

    private static boolean garland(
            ServerLevel level,
            Village village,
            Market.Site site,
            int radius,
            Theme theme,
            long day) {
        for (Direction front : Direction.Plane.HORIZONTAL) {
            Direction along = front.getClockWise();
            BlockPos midpoint = site.center().relative(front.getOpposite(), radius);
            BlockPos start =
                    Market.ground(level, site, midpoint.relative(along.getOpposite(), radius));
            if (start == null || !accessible(level, village, site, start)) continue;
            BlockPos end = start.relative(along, radius * 2);
            if (!site.contains(end) || !accessible(level, village, site, end)) continue;
            if (level.isOutsideBuildHeight(start.above(2))) continue;
            boolean clear = true;
            for (int j = 0; j <= 2 * radius; j++) {
                BlockPos base = start.relative(along, j);
                if (!site.contains(base)
                        || !LoadedChunks.contains(level, base)
                        || !level.getBlockState(base.above(2)).isAir()) {
                    clear = false;
                    break;
                }
            }
            if (!clear) continue;
            for (BlockPos post : new BlockPos[] {start, end}) {
                place(level, village, post, Kind.POST, theme, front, day);
                place(level, village, post.above(), Kind.BANNER, theme, front, day);
                place(
                        level,
                        village,
                        post.above(2),
                        Kind.FINIAL,
                        theme,
                        post.equals(start) ? front : front.getOpposite(),
                        day);
            }
            for (int j = 1; j < 2 * radius; j++) {
                place(
                        level,
                        village,
                        start.above(2).relative(along, j),
                        Kind.GARLAND,
                        theme,
                        front,
                        day);
            }
            return true;
        }
        return false;
    }

    private static boolean place(
            ServerLevel level,
            Village village,
            BlockPos pos,
            Kind kind,
            Theme theme,
            Direction front,
            long day) {
        var state =
                ModBlocks.FESTIVAL_DECORATION
                        .get()
                        .defaultBlockState()
                        .setValue(FestivalDecorationBlock.KIND, kind)
                        .setValue(FestivalDecorationBlock.THEME, theme)
                        .setValue(FestivalDecorationBlock.FACING, front);
        if (!level.getBlockState(pos).isAir() || !level.setBlockAndUpdate(pos, state)) return false;
        level.scheduleTick(pos, state.getBlock(), Market.OWNER_CHECK);
        village.decorPos.add(pos.asLong());
        village.decorBlock.add(key(day));
        return true;
    }
}
