package com.eli.townsfolk.village;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.EmblemItem;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.FarmPlots;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Maps vanilla villagers to Townsfolk professions and queues conversion work on the server. */
public final class VillageConverter {
    private static final int SEARCH = 40;
    private static final Map<ResourceKey<Level>, LinkedHashSet<Long>> PENDING = new HashMap<>();
    private static final Map<ResourceKey<Level>, Set<Long>> DONE = new HashMap<>();
    private static final Profession[] COMMON =
            new Profession[] {
                Profession.FARMER,
                Profession.FARMER,
                Profession.FARMER,
                Profession.FARMER,
                Profession.LUMBERJACK,
                Profession.LUMBERJACK,
                Profession.LUMBERJACK,
                Profession.MINER,
                Profession.MINER,
                Profession.GUARD,
                Profession.GUARD,
                Profession.FISHERMAN,
                Profession.CHEF,
                Profession.BUTCHER,
                Profession.SHEPHERD,
                Profession.TAVERN_KEEPER,
                Profession.BARD,
                Profession.TEACHER,
                Profession.BLACKSMITH,
                Profession.SCHOLAR
            };

    private VillageConverter() {}

    public static Profession map(VillagerProfession villagerProfession, RandomSource random) {
        if (villagerProfession == VillagerProfession.FARMER) {
            return Profession.FARMER;
        } else if (villagerProfession == VillagerProfession.FISHERMAN) {
            return Profession.FISHERMAN;
        } else if (villagerProfession == VillagerProfession.SHEPHERD) {
            return Profession.SHEPHERD;
        } else if (villagerProfession == VillagerProfession.BUTCHER) {
            return Profession.BUTCHER;
        } else if (villagerProfession == VillagerProfession.LEATHERWORKER) {
            return Profession.BUTCHER;
        } else if (villagerProfession == VillagerProfession.ARMORER) {
            return Profession.BLACKSMITH;
        } else if (villagerProfession == VillagerProfession.WEAPONSMITH) {
            return Profession.BLACKSMITH;
        } else if (villagerProfession == VillagerProfession.TOOLSMITH) {
            return Profession.BLACKSMITH;
        } else if (villagerProfession == VillagerProfession.MASON) {
            return Profession.MINER;
        } else if (villagerProfession == VillagerProfession.LIBRARIAN) {
            return Profession.SCHOLAR;
        } else if (villagerProfession == VillagerProfession.CARTOGRAPHER) {
            return Profession.TEACHER;
        } else if (villagerProfession == VillagerProfession.CLERIC) {
            return Profession.TEACHER;
        } else if (villagerProfession == VillagerProfession.FLETCHER) {
            return Profession.LUMBERJACK;
        } else {
            return villagerProfession == VillagerProfession.NITWIT
                    ? Profession.UNEMPLOYED
                    : randomCommon(random);
        }
    }

    public static Profession randomCommon(RandomSource random) {
        return COMMON[random.nextInt(COMMON.length)];
    }

    public static boolean convert(ServerLevel level, Villager villager) {
        if (villager.hasCustomName()) {
            return false;
        }

        TownsfolkEntity resident = ModEntities.TOWNSFOLK.get().create(level);
        if (resident == null) {
            return false;
        }

        resident.moveTo(
                villager.getX(),
                villager.getY(),
                villager.getZ(),
                villager.getYRot(),
                villager.getXRot());
        resident.finalizeSpawn(
                level,
                level.getCurrentDifficultyAt(villager.blockPosition()),
                MobSpawnType.CONVERSION,
                null);
        RandomSource random = level.getRandom();
        if (villager.isBaby()) {
            resident.setProfession(Profession.CHILD);
        } else {
            resident.setProfession(map(villager.getVillagerData().getProfession(), random));
            int count = Math.max(1, villager.getVillagerData().getLevel());

            for (int index = 1; index < count; index++) {
                resident.addXp(TownsfolkEntity.xpForLevel(index));
            }
        }

        level.addFreshEntity(resident);
        queue(level, villager.blockPosition());
        return true;
    }

    public static void queue(ServerLevel level, BlockPos pos) {
        long time = BlockPos.asLong(pos.getX() >> 5 << 5, 0, pos.getZ() >> 5 << 5);
        Set<Long> set = DONE.computeIfAbsent(level.dimension(), resourceKey -> new HashSet<>());
        if (!set.contains(time)) {
            PENDING.computeIfAbsent(level.dimension(), resourceKey2 -> new LinkedHashSet<>())
                    .add(pos.asLong());
        }
    }

    public static void clear(ServerLevel level) {
        PENDING.remove(level.dimension());
        DONE.remove(level.dimension());
    }

    public static void tick(ServerLevel level) {
        var linkedHashSet = PENDING.get(level.dimension());
        if (linkedHashSet != null && !linkedHashSet.isEmpty()) {
            var iterator = linkedHashSet.iterator();
            long time = iterator.next();
            iterator.remove();
            BlockPos pos = BlockPos.of(time);
            if (LoadedChunks.contains(level, pos)) {
                try {
                    colonise(level, pos);
                } catch (Exception exception) {
                    Townsfolk.LOGGER.error(
                            "Failed to convert generated village near {}", pos, exception);
                }
            }
        }
    }

    private static void colonise(ServerLevel level, BlockPos pos) {
        if (TownsfolkConfig.convertVillages()) {
            long time = BlockPos.asLong(pos.getX() >> 5 << 5, 0, pos.getZ() >> 5 << 5);
            Set<Long> set = DONE.computeIfAbsent(level.dimension(), resourceKey -> new HashSet<>());
            if (set.add(time)) {
                VillageManager manager = VillageManager.get(level);
                if (manager.nearestVillage(pos, 80.0) == null) {
                    BlockPos position = findBell(level, pos);
                    if (position == null) {
                        position = pos;
                    }

                    var posList = findDoors(level, position);
                    if (!posList.isEmpty()) {
                        LinkedHashMap<BlockPos, BuildingType> linkedHashMap = new LinkedHashMap<>();
                        HashMap<BlockPos, Direction> map = new HashMap<>();
                        HashMap<BlockPos, Integer> currentMap = new HashMap<>();

                        for (BlockPos pos2 : posList) {
                            if (!hasEmblemNear(level, pos2)) {
                                Direction direction = outwardOf(level, pos2);
                                VillageConverter.Survey survey2 = survey(level, pos2);
                                BuildingType buildingType = survey2.classify();
                                if (buildingType != null) {
                                    linkedHashMap.put(pos2, buildingType);
                                    map.put(pos2, direction);
                                    currentMap.put(pos2, survey2.containers);
                                }
                            }
                        }

                        if (!linkedHashMap.isEmpty()) {
                            BlockPos pos3 = null;
                            double bestDistance = Double.MAX_VALUE;

                            for (BlockPos pos4 : linkedHashMap.keySet()) {
                                double distanceSquared = pos4.distSqr(position);
                                if (distanceSquared < bestDistance) {
                                    bestDistance = distanceSquared;
                                    pos3 = pos4;
                                }
                            }

                            linkedHashMap.put(pos3, BuildingType.TOWN_HALL);
                            if (!linkedHashMap.containsValue(BuildingType.STORAGE)) {
                                BlockPos pos5 = null;
                                int total = 0;

                                for (var entry : linkedHashMap.entrySet()) {
                                    if (!(entry.getKey()).equals(pos3)) {
                                        int orDefault = currentMap.getOrDefault(entry.getKey(), 0);
                                        if (orDefault > total) {
                                            total = orDefault;
                                            pos5 = entry.getKey();
                                        }
                                    }
                                }

                                if (pos5 == null) {
                                    for (BlockPos pos6 : linkedHashMap.keySet()) {
                                        if (!pos6.equals(pos3)) {
                                            pos5 = pos6;
                                            break;
                                        }
                                    }

                                    if (pos5 != null) {
                                        stockStorage(level, pos5, map.get(pos5));
                                    }
                                }

                                if (pos5 != null) {
                                    linkedHashMap.put(pos5, BuildingType.STORAGE);
                                }
                            }

                            int total2 = 0;
                            if (placeEmblem(level, pos3, map.get(pos3), BuildingType.TOWN_HALL)) {
                                total2++;
                            }

                            for (var entry2 : linkedHashMap.entrySet()) {
                                if (!(entry2.getKey()).equals(pos3)
                                        && placeEmblem(
                                                level,
                                                entry2.getKey(),
                                                map.get(entry2.getKey()),
                                                entry2.getValue())) {
                                    total2++;
                                }
                            }

                            total2 +=
                                    placeOutdoor(
                                            level,
                                            position,
                                            BuildingType.FARM,
                                            VillageConverter::isFarmland);
                            total2 +=
                                    placeOutdoor(
                                            level,
                                            position,
                                            BuildingType.LUMBERYARD,
                                            VillageConverter::isNaturalLog);
                            Townsfolk.LOGGER.info(
                                    "Converted generated village near {} - {} emblem(s) placed",
                                    position,
                                    total2);
                        }
                    }
                }
            }
        }
    }

    private static VillageConverter.Survey survey(ServerLevel level, BlockPos pos) {
        VillageConverter.Survey survey = new VillageConverter.Survey();

        for (BlockPos position :
                BlockPos.betweenClosed(pos.offset(-6, -1, -6), pos.offset(6, 4, 6))) {
            BlockState blockState = level.getBlockState(position);
            if (!blockState.isAir()) {
                if (blockState.getBlock() instanceof BedBlock) {
                    if (blockState.getValue(BedBlock.PART) == BedPart.HEAD) {
                        survey.beds++;
                    }
                } else if (blockState.is(Blocks.CHEST)
                        || blockState.is(Blocks.BARREL)
                        || blockState.is(Blocks.TRAPPED_CHEST)) {
                    survey.containers++;
                } else if (blockState.is(Blocks.BLAST_FURNACE)
                        || blockState.is(Blocks.SMITHING_TABLE)
                        || blockState.is(Blocks.GRINDSTONE)
                        || blockState.is(BlockTags.ANVIL)
                        || blockState.is(Blocks.STONECUTTER)) {
                    survey.stations.add("forge");
                } else if (blockState.is(Blocks.SMOKER)) {
                    survey.stations.add("smoker");
                } else if (blockState.is(Blocks.BREWING_STAND)) {
                    survey.stations.add("brewing");
                } else if (blockState.is(Blocks.LECTERN) || blockState.is(Blocks.BOOKSHELF)) {
                    survey.stations.add("lectern");
                } else if (blockState.is(Blocks.LOOM)) {
                    survey.stations.add("loom");
                } else if (blockState.is(Blocks.CARTOGRAPHY_TABLE)
                        || blockState.is(Blocks.FLETCHING_TABLE)) {
                    survey.stations.add("table");
                } else if (blockState.is(Blocks.FURNACE)
                        || blockState.is(BlockTags.CAMPFIRES)
                        || blockState.is(Blocks.CAULDRON)) {
                    survey.stations.add("furnace");
                } else if (blockState.is(Blocks.COMPOSTER)) {
                    survey.stations.add("composter");
                }
            }
        }

        return survey;
    }

    private static @Nullable BlockPos findBell(ServerLevel level, BlockPos pos) {
        for (BlockPos position :
                BlockPos.betweenClosed(pos.offset(-40, -12, -40), pos.offset(40, 12, 40))) {
            if (level.getBlockState(position).is(Blocks.BELL)) {
                return position.immutable();
            }
        }

        return null;
    }

    private static List<BlockPos> findDoors(ServerLevel level, BlockPos pos) {
        ArrayList<BlockPos> list = new ArrayList<>();

        for (BlockPos position :
                BlockPos.betweenClosed(pos.offset(-40, -12, -40), pos.offset(40, 14, 40))) {
            BlockState blockState = level.getBlockState(position);
            if (blockState.getBlock() instanceof DoorBlock
                    && blockState.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
                list.add(position.immutable());
            }
        }

        return list;
    }

    private static Direction outwardOf(ServerLevel level, BlockPos pos) {
        Direction value = level.getBlockState(pos).getValue(DoorBlock.FACING);
        BlockPos position = pos.relative(value).above();
        BlockPos position2 = pos.relative(value.getOpposite()).above();
        boolean canSeeSky = level.canSeeSky(position);
        boolean canSeeSky2 = level.canSeeSky(position2);
        return canSeeSky2 && !canSeeSky ? value.getOpposite() : value;
    }

    private static boolean hasEmblemNear(ServerLevel level, BlockPos pos) {
        AABB bounds = new AABB(pos).inflate(3.0);

        for (ItemFrame itemFrame : level.getEntitiesOfClass(ItemFrame.class, bounds)) {
            if (itemFrame.getItem().getItem() instanceof EmblemItem) {
                return true;
            }
        }

        return false;
    }

    private static boolean placeEmblem(
            ServerLevel level,
            BlockPos pos,
            @Nullable Direction direction,
            BuildingType buildingType) {
        if (direction == null) {
            direction = Direction.NORTH;
        }

        Direction counterClockWise = direction.getCounterClockWise();
        Direction clockWise = direction.getClockWise();

        for (BlockPos position :
                List.of(
                        pos.above(2),
                        pos.relative(counterClockWise).above(1),
                        pos.relative(clockWise).above(1),
                        pos.relative(counterClockWise),
                        pos.relative(clockWise),
                        pos.above(3))) {
            if (tryFrame(level, position, direction, buildingType)) {
                return true;
            }
        }

        return false;
    }

    private static boolean tryFrame(
            ServerLevel level, BlockPos pos, Direction direction, BuildingType buildingType) {
        if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
            return false;
        }

        BlockPos position = pos.relative(direction);
        if (!level.getBlockState(position).canBeReplaced()) {
            return false;
        }

        if (!level.getEntitiesOfClass(ItemFrame.class, new AABB(position)).isEmpty()) {
            return false;
        }

        ItemFrame itemFrame = new ItemFrame(level, position, direction);
        if (!itemFrame.survives()) {
            return false;
        }

        ItemStack stack = new ItemStack(ModItems.EMBLEMS.get(buildingType).get());
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, Boolean.TRUE);
        itemFrame.setItem(stack, false);
        itemFrame.setInvulnerable(true);
        level.addFreshEntity(itemFrame);
        return true;
    }

    private static void stockStorage(
            ServerLevel level, BlockPos pos, @Nullable Direction direction) {
        if (direction != null) {
            BlockPos position = pos.relative(direction.getOpposite());
            var posList = interiorFloor(level, position, pos);
            if (!posList.isEmpty()) {
                posList.sort((pos2, pos3) -> Double.compare(pos3.distSqr(pos), pos2.distSqr(pos)));
                int total = 0;

                for (BlockPos pos4 : posList) {
                    if (total >= 3) {
                        break;
                    }

                    if (!(pos4.distSqr(pos) < 4.0)
                            && level.getBlockState(pos4).canBeReplaced()
                            && !level.getBlockState(pos4.below())
                                    .getCollisionShape(level, pos4.below())
                                    .isEmpty()
                            && level.getBlockState(pos4.above()).canBeReplaced()) {
                        level.setBlock(pos4.immutable(), Blocks.CHEST.defaultBlockState(), 3);
                        total++;
                    }
                }
            }
        }
    }

    private static List<BlockPos> interiorFloor(
            ServerLevel level, BlockPos pos, BlockPos position) {
        ArrayList<BlockPos> list = new ArrayList<>();
        HashSet<BlockPos> set = new HashSet<>();
        ArrayDeque<BlockPos> arrayDeque = new ArrayDeque<>();
        arrayDeque.add(pos.immutable());
        set.add(pos.immutable());

        while (!arrayDeque.isEmpty() && set.size() < 400) {
            BlockPos pos2 = arrayDeque.poll();
            if (Math.abs(pos2.getX() - position.getX()) > 12
                    || Math.abs(pos2.getZ() - position.getZ()) > 12
                    || Math.abs(pos2.getY() - position.getY()) > 4) {
                return List.of();
            }

            if (level.getBlockState(pos2).canBeReplaced()
                    && !level.getBlockState(pos2.below())
                            .getCollisionShape(level, pos2.below())
                            .isEmpty()) {
                list.add(pos2);
            }

            for (Direction direction : Direction.values()) {
                BlockPos position2 = pos2.relative(direction).immutable();
                if (set.add(position2)) {
                    BlockState blockState = level.getBlockState(position2);
                    if (!(blockState.getBlock() instanceof DoorBlock)
                            && (blockState.canBeReplaced()
                                    || blockState.getCollisionShape(level, position2).isEmpty())) {
                        arrayDeque.add(position2);
                    }
                }
            }
        }

        return list;
    }

    private static boolean isFarmland(ServerLevel level, BlockPos pos) {
        return FarmPlots.soil(level.getBlockState(pos));
    }

    private static boolean isNaturalLog(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(BlockTags.LOGS)
                && level.getBlockState(pos.below()).is(BlockTags.DIRT);
    }

    private static int placeOutdoor(
            ServerLevel level,
            BlockPos pos,
            BuildingType buildingType,
            VillageConverter.BlockTest blockTest) {
        BlockPos position = null;
        int total = 0;

        for (byte value = -40; value <= 40; value += 8) {
            for (byte input = -40; input <= 40; input += 8) {
                BlockPos position2 = pos.offset(value, 0, input);
                int total2 = 0;
                BlockPos pos2 = null;

                for (BlockPos pos3 :
                        BlockPos.betweenClosed(
                                position2.offset(-4, -6, -4), position2.offset(4, 6, 4))) {
                    if (blockTest.test(level, pos3)) {
                        total2++;
                        if (pos2 == null) {
                            pos2 = pos3.immutable();
                        }
                    }
                }

                if (total2 > total) {
                    total = total2;
                    position = pos2;
                }
            }
        }

        if (position == null || total < 6) {
            return 0;
        }

        if (hasEmblemNear(level, position)) {
            return 0;
        }

        for (Direction direction : Plane.HORIZONTAL) {
            for (int index = 1; index <= 4; index++) {
                BlockPos position3 = position.relative(direction, index);
                if (!blockTest.test(level, position3)
                        && !level.getBlockState(position3)
                                .getCollisionShape(level, position3)
                                .isEmpty()) {
                    BlockPos position4 = position3.above();
                    if (level.getBlockState(position4).canBeReplaced()
                            && level.getBlockState(position4.above()).canBeReplaced()) {
                        level.setBlock(position4, Blocks.OAK_LOG.defaultBlockState(), 3);

                        for (Direction direction2 : Plane.HORIZONTAL) {
                            if (tryFrame(level, position4, direction2, buildingType)) {
                                return 1;
                            }
                        }

                        level.setBlock(position4, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }

        return 0;
    }

    public static boolean shouldConvert(Entity entity) {
        if (!TownsfolkConfig.convertVillagers()) {
            return false;
        } else if (entity.getType() != EntityType.VILLAGER) {
            return false;
        } else if (!(entity instanceof Villager villager)) {
            return false;
        } else if (villager.hasCustomName()) {
            return false;
        } else {
            return villager.isBaby()
                    ? false
                    : !TownsfolkConfig.protectTraded()
                            || villager.getVillagerXp() <= 0
                                    && villager.getVillagerData().getLevel() <= 1;
        }
    }

    private interface BlockTest {
        boolean test(ServerLevel level, BlockPos pos);
    }

    private static class Survey {
        int beds;
        int containers;
        final Set<String> stations = new HashSet<>();

        @Nullable BuildingType classify() {
            if (this.stations.contains("forge")) {
                return BuildingType.FORGE;
            } else if (this.stations.contains("smoker")) {
                return BuildingType.BUTCHERY;
            } else if (this.stations.contains("brewing")) {
                return BuildingType.TAVERN;
            } else if (this.stations.contains("lectern")) {
                return BuildingType.LIBRARY;
            } else if (this.stations.contains("loom")) {
                return BuildingType.TAILOR_SHOP;
            } else if (this.stations.contains("table")) {
                return BuildingType.SCHOOL;
            } else if (this.stations.contains("furnace")) {
                return BuildingType.KITCHEN;
            } else if (this.stations.contains("composter")) {
                return BuildingType.FARM;
            } else if (this.containers >= 2 && this.beds == 0) {
                return BuildingType.STORAGE;
            } else if (this.beds >= 4) {
                return BuildingType.HOUSE_LARGE;
            } else if (this.beds >= 2) {
                return BuildingType.HOUSE_MEDIUM;
            } else if (this.beds == 1) {
                return BuildingType.HOUSE_SMALL;
            } else {
                return this.containers >= 1 ? BuildingType.STORAGE : null;
            }
        }
    }
}
