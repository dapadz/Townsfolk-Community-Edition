package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.block.GraveBedBlock;
import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.LedgerReport;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Render the actual twelve-place automatic plan and all six styles in the UI fixture world. */
public final class ChurchyardPreview {
    private ChurchyardPreview() {}

    public static final UUID TOWN = new UUID(776, 43);
    public static String report;
    public static Building yard;
    private static List<GravePlan.Plot> layout;

    public static void setUp(ServerPlayer player) {
        var level = player.serverLevel();
        level.setDayTime(2500);
        level.setWeatherParameters(12000, 0, false, false);
        var center = new BlockPos(-28, -60, -8);
        var frame = center.west(8);
        var lawn =
                new Building(
                        BuildingType.GRAVEYARD,
                        frame,
                        frame,
                        Direction.WEST,
                        BoundingBox.fromCorners(center.offset(-9, -1, -5), center.offset(8, 3, 4)),
                        true);
        for (int x = -12; x < 12; x++)
            for (int z = -8; z < 8; z++) {
                BlockPos p = center.offset(x, 0, z);
                level.getChunkAt(p);
                for (int i = 14; i >= 0; i--)
                    level.setBlock(p.above(i), Blocks.AIR.defaultBlockState(), 2);
                boolean path = z == 0 || z == -1;
                var floor =
                        path
                                ? (Math.floorMod(x + z, 4) == 1 ? Blocks.ANDESITE : Blocks.GRAVEL)
                                : Blocks.GRASS_BLOCK;
                level.setBlock(p.below(2), Blocks.DIRT.defaultBlockState(), 2);
                level.setBlock(p.below(), floor.defaultBlockState(), 2);
                if (Math.abs(2 * x + 1) == 19 && !path && Math.abs(2 * z + 1) < 11
                        || Math.abs(2 * z + 1) == 11 && Math.abs(2 * x + 1) <= 19) {
                    if (Math.abs(2 * x + 1) == 19 && Math.abs(2 * z + 1) == 3) {
                        level.setBlock(p, Blocks.STONE_BRICKS.defaultBlockState(), 3);
                        level.setBlock(p.above(), Blocks.LANTERN.defaultBlockState(), 3);
                    } else
                        level.setBlock(
                                p,
                                Blocks.OAK_LEAVES
                                        .defaultBlockState()
                                        .setValue(LeavesBlock.PERSISTENT, true),
                                3);
                }
            }
        var trees =
                level.registryAccess()
                        .registryOrThrow(
                                net.minecraft.core.registries.Registries.CONFIGURED_FEATURE);
        var pine =
                trees.getHolderOrThrow(net.minecraft.data.worldgen.features.TreeFeatures.SPRUCE)
                        .value();
        var random = net.minecraft.util.RandomSource.create(767);
        for (int x : new int[] {-11, -6, 0, 6, 11})
            for (int z : new int[] {-8, 7}) {
                var p = center.offset(x, 0, z);
                if (level.getBlockState(p).isAir())
                    pine.place(level, level.getChunkSource().getGenerator(), random, p);
            }
        for (int z : new int[] {-6, -1, 4}) {
            var p = center.offset(14, 0, z);
            if (level.getBlockState(p).isAir())
                pine.place(level, level.getChunkSource().getGenerator(), random, p);
        }
        for (var animal :
                level.getEntitiesOfClass(
                        net.minecraft.world.entity.animal.Animal.class,
                        new net.minecraft.world.phys.AABB(center).inflate(24, 4, 15))) {
            animal.teleportTo(
                    -58 + animal.getRandom().nextInt(4), -60, -14 + animal.getRandom().nextInt(12));
        }
        for (var lantern :
                level.getEntitiesOfClass(
                        net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(center).inflate(13, 4, 9)))
            if (lantern.getItem().is(net.minecraft.world.item.Items.LANTERN)) lantern.discard();
        var plots = GravePlan.free(level, lawn, List.of(), 1, 12);
        yard = lawn;
        layout = plots;
        if (plots.size() != 12) throw new AssertionError("Missing plots on the preview lawn");
        int i = 0;
        for (var plot : plots) {
            int style = (i / 2 + i % 2 * 3) % 6;
            level.setBlockAndUpdate(
                    plot.head(),
                    ModBlocks.GRAVESTONE
                            .get()
                            .defaultBlockState()
                            .setValue(GravestoneBlock.FACING, plot.facing())
                            .setValue(GravestoneBlock.STYLE, style));
            level.setBlockAndUpdate(
                    plot.foot(),
                    ModBlocks.GRAVE_BED
                            .get()
                            .defaultBlockState()
                            .setValue(GraveBedBlock.FACING, plot.facing())
                            .setValue(GraveBedBlock.CARE, i % 3 == 0 ? 2 : 1));
            if (level.getBlockEntity(plot.head()) instanceof GravestoneEntity stone) {
                var name =
                        List.of(
                                        "Матвей",
                                        "Анна",
                                        "Савва",
                                        "Варвара",
                                        "Юрий",
                                        "Мария",
                                        "Глеб",
                                        "Лидия",
                                        "Семён",
                                        "Арина",
                                        "Григорий",
                                        "Софья")
                                .get(i);
                stone.inscribe(name, Component.empty(), 90, 72);
                stone.link(
                        new java.util.UUID(776, 17),
                        new java.util.UUID(777, i),
                        i % 2 == 0 ? "farmer" : "baker");
            }
            i++;
        }
        player.setGameMode(GameType.SPECTATOR);
        player.teleportTo(level, -27, -50.5, -4.25, 165, 71);
    }

    /**
     * Use actual inscriptions from the lawn shot, a future funeral and the normal ledger action.
     */
    public static void startPreview(ServerPlayer player) {
        var level = player.serverLevel();
        var center = new BlockPos(-28, -60, -8);
        var hall = center.west(12);
        var town = new Village(TOWN, "Греймур", hall);
        town.claim(player.getUUID(), "Fixture owner");
        town.officialsSpawned = true;
        town.lastOfficialCheck = Integer.MAX_VALUE;
        var hallSite =
                new Building(
                        BuildingType.TOWN_HALL,
                        hall,
                        hall,
                        Direction.WEST,
                        new BoundingBox(hall),
                        true);
        hallSite.mark(
                List.of(hallSite.bounds), List.of(new Building.Entrance(hall, Direction.WEST)));
        town.buildings.put(hall.asLong(), hallSite);
        yard.mark(
                List.of(yard.bounds), List.of(new Building.Entrance(yard.doorPos, Direction.WEST)));
        yard.rename("Сосновая роща");
        town.buildings.put(yard.framePos.asLong(), yard);
        BuildingZones.refreshOwnership(town);
        var settings = new GraveSettings(1, 12, 0, 2, 2, 0, true, false, 1, GraveSettings.ALL);
        town.parish.commit(level, yard, settings);
        long day = Calendar.day(level);
        for (int i = 0; i < layout.size(); i++) {
            var plot = layout.get(i);
            boolean reserved = i == 4;
            if (i == 3 || i >= 6) {
                level.removeBlock(plot.head(), false);
                continue;
            }
            var stone = (GravestoneEntity) level.getBlockEntity(plot.head());
            var person = ModEntities.TOWNSFOLK.get().create(level);
            person.setUUID(stone.person());
            person.setFolkName(stone.who());
            person.setFemale(i % 2 == 1);
            person.setProfession(i % 2 == 0 ? Profession.FARMER : Profession.CHEF);
            town.historyFamily.deceased(level, person, day, List.of());
            var entry = new Memorial(person.getUUID());
            entry.yard = yard.framePos;
            entry.plot = plot;
            entry.cared = day;
            entry.buried = !reserved;
            entry.pending = reserved;
            entry.service = reserved ? day + 1 : day - 1;
            if (reserved) level.removeBlock(plot.head(), false);
            else stone.link(TOWN, person.getUUID(), person.getProfession().key());
            town.parish.entries.put(person.getUUID(), entry);
        }
        // The vacant fourth position is the new destination of the last existing marker.
        var reservation = town.parish.entries.remove(new UUID(777, 4));
        town.parish.entries.put(reservation.person, reservation);
        VillageSavedData.get(level).villages.put(TOWN, town);
        player.setItemInHand(
                net.minecraft.world.InteractionHand.MAIN_HAND, ModItems.VILLAGE_LEDGER.toStack());
        player.teleportTo(level, -26, -51.5, -2.5, 166, 63);
        report =
                LedgerReport.snapshot(
                                level,
                                town,
                                player,
                                new BookPage(3, BookPage.NONE, yard.framePos.asLong(), false))
                        .toString();
    }

    public static void endPreview(ServerPlayer player) {
        VillageSavedData.get(player.serverLevel()).villages.remove(TOWN);
        player.setItemInHand(
                net.minecraft.world.InteractionHand.MAIN_HAND,
                net.minecraft.world.item.ItemStack.EMPTY);
    }
}
