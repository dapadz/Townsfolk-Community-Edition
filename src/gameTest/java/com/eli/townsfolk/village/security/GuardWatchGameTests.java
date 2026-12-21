package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardKit;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.guard.GuardRetreatGoal;
import com.eli.townsfolk.entity.ai.nav.RoadPathNavigation;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.VillageDebugData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine.GuardShift;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class GuardWatchGameTests {
    private static TownsfolkEntity officer(GameTestHelper h, Village town) {
        VillageSavedData.get(h.getLevel()).villages.put(town.id, town);
        TownsfolkEntity guard = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        BlockPos at = town.townHallFrame;
        guard.setNoAi(true);
        guard.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        guard.setOnGround(true);
        guard.setVillageId(town.id);
        guard.setProfession(Profession.GUARD);
        h.getLevel().addFreshEntity(guard);
        town.residentsCache = java.util.List.of(guard);
        town.noteResident(guard);
        return guard;
    }

    @GameTest(template = "service_test", skyAccess = true, batch = "watch_street")
    public static void patrolDetoursAroundAHouseEvenWhenRoadGoesThroughIt(GameTestHelper h) {
        for (int x = 0; x <= 12; ++x)
            for (int z = 0; z <= 12; ++z) {
                for (int y = 2; y <= 5; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                h.setBlock(
                        new BlockPos(x, 1, z), z == 5 && x > 2 ? Blocks.DIRT_PATH : Blocks.STONE);
            }
        var start = h.absolutePos(new BlockPos(2, 2, 5));
        var end = start.east(8);
        var town = new Village(UUID.randomUUID(), "Street", start);
        var door = start.east(2);
        var home =
                new Building(
                        BuildingType.HOUSE_MEDIUM,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(door.offset(0, -1, -1), door.offset(4, 4, 1)),
                        true);
        town.buildings.put(door.asLong(), home);
        var guard = officer(h, town);
        try {
            var nav = (RoadPathNavigation) guard.getNavigation();
            h.assertTrue(nav.planPatrol(town, door) == null, "Patrol accepted a private entrance");
            var preview = StreetRoute.between(h.getLevel(), town, start, end);
            h.assertTrue(
                    !preview.isEmpty()
                            && preview.getFirst().equals(start)
                            && preview.getLast().equals(end)
                            && preview.stream().noneMatch(home::contains),
                    "The editor did not find the public detour");
            for (int i = 1; i < preview.size(); ++i)
                h.assertTrue(
                        preview.get(i - 1).distManhattan(preview.get(i)) <= 2,
                        "An unverified shortcut appeared in the preview");
            var path = nav.planPatrol(town, end);
            h.assertTrue(path != null && path.canReach(), "Guard did not find the public detour");
            for (int i = 0; i < path.getNodeCount(); i++)
                h.assertTrue(
                        !home.contains(path.getNode(i).asBlockPos()),
                        "Patrol crossed a private room");
            h.assertTrue(
                    !town.watch.edit(
                            h.getLevel(), guard.getUUID(), "watch_add", start.east(1000).asLong()),
                    "Remote route point was accepted");
            h.assertTrue(
                    town.watch.edit(h.getLevel(), guard.getUUID(), "watch_add", end.asLong()),
                    "Street point refused");
            var goal = new GuardPatrolGoal(guard);
            goal.start();
            goal.tick();
            var debug = VillageDebugData.snapshot(h.getLevel(), town, VillageDebugData.PATROLS);
            var rows = debug.getList("patrols", Tag.TAG_COMPOUND);
            h.assertTrue(
                    rows.size() == 1 && rows.getCompound(0).getLongArray("points").length == 1,
                    "Debug layer lost the patrol plan");
            h.assertTrue(
                    guard.activeRoute() != null && guard.activeRoute().getTarget().equals(end),
                    "Debug read changed the guard's destination");
            goal.stop();
            h.assertTrue(
                    town.watch.trace(guard.getUUID()) == null, "Stale patrol after interruption");
        } finally {
            guard.discard();
            VillageSavedData.get(h.getLevel()).villages.remove(town.id);
        }
        h.succeed();
    }

    private static BlockPos ringRoad(GameTestHelper h) {
        for (int x = 0; x <= 12; ++x)
            for (int z = 0; z <= 12; ++z) {
                for (int y = 2; y <= 6; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                boolean paved = Math.max(Math.abs(x - 6), Math.abs(z - 6)) == 4;
                h.setBlock(new BlockPos(x, 1, z), paved ? Blocks.COBBLESTONE : Blocks.STONE);
            }
        return h.absolutePos(new BlockPos(2, 2, 6));
    }

    /** A large catalogue of homes does not turn the beat into a door-to-door inspection. */
    @GameTest(template = "service_test", skyAccess = true, batch = "watch_ring")
    public static void eightyHomesStillProduceAShortStreetBeat(GameTestHelper h) {
        BlockPos at = ringRoad(h);
        var town = new Village(UUID.randomUUID(), "Ring", at);
        for (int i = 0; i < 80; i++) {
            BlockPos door = at.offset(18 + i % 10, 0, i / 10);
            town.buildings.put(
                    door.asLong(),
                    new Building(
                            BuildingType.HOUSE_MEDIUM,
                            door,
                            door,
                            Direction.WEST,
                            new BoundingBox(door),
                            true));
        }
        var beat =
                PatrolBeat.automatic(h.getLevel(), town, UUID.randomUUID(), at, null, null, false);
        h.assertTrue(
                beat.points().size() >= 2 && beat.points().size() <= 8,
                "Invalid automatic beat size " + beat.points());
        for (int i = 0; i < beat.points().size(); i++) {
            BlockPos stop = beat.points().get(i);
            BlockPos next = beat.points().get((i + 1) % beat.points().size());
            h.assertTrue(
                    h.getLevel().getBlockState(stop.below()).is(Blocks.COBBLESTONE),
                    "A connected road was ignored at " + stop);
            h.assertTrue(
                    !StreetRoute.between(h.getLevel(), town, stop, next).isEmpty(),
                    "A planned stop was disconnected");
        }
        h.succeed();
    }

    /** Old orders remain editable, while unusable roof clicks are removed from the live beat. */
    @GameTest(template = "service_test", skyAccess = true, batch = "watch_roofs")
    public static void refuseRoofsAndPreservePersonalOrders(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos at = ringRoad(h), room = at.east(4), roof = room.above(4);
        var town = new Village(UUID.randomUUID(), "Roofs", at);
        var guard = officer(h, town);
        UUID id = guard.getUUID();
        try {
            town.buildings.put(
                    room.asLong(),
                    new Building(
                            BuildingType.HOUSE_MEDIUM,
                            room,
                            room,
                            Direction.WEST,
                            BoundingBox.fromCorners(room, room.above(2)),
                            true));
            town.invalidateCaches();
            h.setBlock(new BlockPos(6, 5, 6), Blocks.STONE_BRICKS);
            h.setBlock(new BlockPos(7, 5, 6), Blocks.STONE_BRICKS);
            h.assertTrue(
                    !StreetRoute.walkable(level, town, room.east())
                            && !StreetRoute.walkable(level, town, roof.east())
                            && town.watch.street(level, room.east()) == null,
                    "An unmarked room or its unsupported roof counted as a street");
            h.assertTrue(
                    town.watch.street(level, roof) == null
                            && StreetRoute.between(level, town, at, roof).isEmpty(),
                    "A roof above the marked room was accepted");
            h.assertTrue(
                    town.watch.replaceRoute(
                            level, id, List.of(at.north(3), at.south(3)), WatchOrders.Shift.ALL),
                    "Public street rejected");
            WatchOrders previous = town.watch.orders(id);
            h.assertTrue(
                    !town.watch.replaceRoute(level, id, List.of(at, roof), WatchOrders.Shift.NIGHT)
                            && town.watch.orders(id).equals(previous),
                    "A failed edit partially replaced orders");
            var legacy = town.watch.save();
            legacy.getList("orders", Tag.TAG_COMPOUND)
                    .getCompound(0)
                    .putLongArray("points", new long[] {roof.asLong(), at.north(3).asLong()});
            town.watch.load(legacy);
            var goal = new GuardPatrolGoal(guard);
            goal.start();
            var trace = town.watch.trace(id);
            h.assertTrue(
                    trace != null
                            && trace.anchors().equals(List.of(at.north(3)))
                            && roof.equals(trace.skipped())
                            && town.watch.orders(id).points().size() == 2,
                    "Old orders were lost or an unsafe point was retained");
            goal.tick();
            var debug = VillageDebugData.snapshot(level, town, VillageDebugData.PATROLS);
            var row = debug.getList("patrols", Tag.TAG_COMPOUND).getCompound(0);
            h.assertTrue(
                    row.getInt("total") == 2
                            && row.getInt("index") == 2
                            && row.getInt("failedIndex") == 1
                            && row.getInt("blocked") == 1
                            && row.getLongArray("points")[0] == roof.asLong()
                            && row.getLong("goal") == at.north(3).asLong(),
                    "Skipping an unsafe stop changed the original waypoint numbers");
            goal.stop();
        } finally {
            guard.discard();
            VillageSavedData.get(level).villages.remove(town.id);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", skyAccess = true, batch = "watch_deployment")
    public static void distributePostsByShiftAndPreserveStandingOrders(GameTestHelper h) {
        var level = h.getLevel();
        var at = ringRoad(h);
        var town = new Village(UUID.randomUUID(), "Watch", at);
        var guards = new java.util.ArrayList<TownsfolkEntity>();
        try {
            for (int i = 0; i < 6; i++) {
                var guard = officer(h, town);
                guard.setNoAi(false);
                guards.add(guard);
            }
            town.residentsCache = guards;
            for (var post : List.of(at.east(8).north(3), at.east(8).south(3)))
                town.buildings.put(
                        post.asLong(),
                        new Building(
                                BuildingType.GUARD_POST,
                                post,
                                post,
                                Direction.WEST,
                                new BoundingBox(post),
                                true));
            town.invalidateCaches();
            long day = Calendar.day(level);
            var morning =
                    guards.stream()
                            .filter(g -> town.guardShift(g.getUUID(), day) == GuardShift.DAY)
                            .toList();
            var guard = morning.getFirst();
            var id = guard.getUUID();
            var stops = List.of(at.north(3), at.south(3));
            int named =
                    town.watch.routes.publish(
                            level, town, 0, 0, "North", WatchOrders.Shift.NIGHT, stops);
            h.assertTrue(
                    named > 0 && town.watch.routes.assign(level, town, id, named),
                    "Cannot assign route");
            var preview = new JsonObject();
            town.watch.describe(level, preview);
            h.assertTrue(
                    preview.getAsJsonArray("watchDeployment").size() == 6
                            && town.watch.assignment(level, id) == null,
                    "Preview changed guard orders");
            town.watch.distribute(true);
            var first = town.watch.assignment(level, id);
            var other = town.watch.assignment(level, morning.getLast().getUUID());
            h.assertTrue(
                    first != null
                            && other != null
                            && first.duty() == WatchDeployment.Duty.POST
                            && other.duty() == WatchDeployment.Duty.POST
                            && !first.center().equals(other.center()),
                    "Two guards on the same watch claimed the same post");
            var goal = new GuardPatrolGoal(guard);
            goal.start();
            h.assertTrue(
                    first.center().equals(guard.getPost()), "Patrol ignored the previewed post");
            goal.stop();
            h.assertTrue(
                    town.watch.edit(level, id, "watch_shift", WatchOrders.Shift.ALL.ordinal()),
                    "Cannot update the personal order");
            town.watch.load(town.watch.save());
            var personal = town.watch.assignment(level, id);
            h.assertTrue(
                    personal != null
                            && personal.duty() == WatchDeployment.Duty.MANUAL
                            && town.watch.routes.assigned(id) == named
                            && town.watch.orders(id).points().equals(stops),
                    "Reload lost the town setting or replaced a named patrol");
            guard.setNoAi(true);
            town.week.invalidate();
            town.watch.distribute(true);
            h.assertTrue(
                    town.watch.assignment(level, id) == null, "An absent guard still claimed duty");
            town.watch.distribute(false);
            h.assertTrue(
                    town.watch.assignment(level, morning.getLast().getUUID()) == null
                            && town.watch.orders(id).points().equals(stops),
                    "Disabling auto assignments removed a manual order");
        } finally {
            guards.forEach(TownsfolkEntity::discard);
            VillageSavedData.get(level).villages.remove(town.id);
        }
        h.succeed();
    }

    /** A newly registered room invalidates an already running walk before the next movement. */
    @GameTest(template = "service_test", skyAccess = true, batch = "watch_recheck")
    public static void stopBeforeEnteringANewlyRegisteredRoom(GameTestHelper h) {
        BlockPos at = ringRoad(h);
        var town = new Village(UUID.randomUUID(), "Recheck", at);
        var guard = officer(h, town);
        try {
            var nav = (RoadPathNavigation) guard.getNavigation();
            var path = nav.planPatrol(town, at.north(4));
            h.assertTrue(path != null && nav.followPatrol(town, path, .62), "Street walk failed");
            while (!path.isDone() && path.getNextNodePos().equals(at)) path.advance();
            h.assertTrue(!path.isDone(), "No street nodes to test");
            BlockPos entering = path.getNextNodePos();
            town.buildings.put(
                    entering.asLong(),
                    new Building(
                            BuildingType.HOUSE_MEDIUM,
                            entering,
                            entering,
                            Direction.WEST,
                            new BoundingBox(entering),
                            true));
            town.invalidateCaches();
            nav.tick();
            h.assertTrue(nav.isDone(), "A stale walk continued through a newly registered house");
        } finally {
            guard.discard();
            VillageSavedData.get(h.getLevel()).villages.remove(town.id);
        }
        h.succeed();
    }

    @GameTest(template = "service_test", batch = "watch_combat")
    public static void archerSwitchesWeaponsWithoutDuplicationAndWithdraws(GameTestHelper h) {
        var at = h.absolutePos(new BlockPos(4, 2, 4));
        var town = new Village(UUID.randomUUID(), "Guard", at);
        var guard = officer(h, town);
        var enemy = EntityType.ZOMBIE.create(h.getLevel());
        enemy.setNoAi(true);
        enemy.moveTo(guard.getX() + 2, guard.getY(), guard.getZ(), 0, 0);
        h.getLevel().addFreshEntity(enemy);
        try {
            h.assertTrue(
                    town.watch.edit(
                            h.getLevel(),
                            guard.getUUID(),
                            "watch_role",
                            WatchOrders.Role.ARCHER.ordinal()),
                    "Could not assign an archer");
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            guard.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.IRON_SWORD));
            guard.addToInventory(new ItemStack(Items.ARROW, 16));
            h.assertTrue(
                    GuardKit.canShoot(guard) && !GuardKit.useBow(guard, enemy),
                    "Archer did not prefer a sword up close");
            GuardKit.ready(guard, false);
            h.assertTrue(
                    guard.getMainHandItem().is(Items.IRON_SWORD)
                            && guard.getOffhandItem().is(Items.BOW),
                    "Lost the bow");
            h.assertTrue(
                    !GuardKit.needsDelivery(guard, new ItemStack(Items.BOW))
                            && !GuardKit.needsDelivery(guard, new ItemStack(Items.IRON_SWORD)),
                    "A swap caused a duplicate order");
            GuardKit.ready(guard, true);
            h.assertTrue(
                    guard.getMainHandItem().is(Items.BOW)
                            && guard.getOffhandItem().is(Items.IRON_SWORD),
                    "Lost the sword");
            town.watch.edit(
                    h.getLevel(), guard.getUUID(), "watch_role", WatchOrders.Role.SWORD.ordinal());
            h.assertTrue(
                    !GuardKit.needsDelivery(guard, new ItemStack(Items.IRON_SWORD))
                            && GuardKit.needsDelivery(guard, new ItemStack(Items.SHIELD)),
                    "A swordsman ignored the previous reserve sword");
            GuardKit.prepareForSupply(guard);
            h.assertTrue(
                    guard.getMainHandItem().is(Items.IRON_SWORD)
                            && guard.getOffhandItem().is(Items.BOW),
                    "Changing roles failed to reuse the reserve sword");
            town.watch.edit(
                    h.getLevel(), guard.getUUID(), "watch_role", WatchOrders.Role.ARCHER.ordinal());
            GuardKit.prepareForSupply(guard);
            guard.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            GuardKit.ready(guard, false);
            h.assertTrue(
                    guard.getMainHandItem().is(Items.IRON_SWORD)
                            && guard.getOffhandItem().isEmpty()
                            && GuardKit.needsDelivery(guard, new ItemStack(Items.BOW))
                            && !GuardKit.needsDelivery(guard, new ItemStack(Items.IRON_SWORD)),
                    "Bow breakage lost the reserve weapon");
            town.watch.alarm(guard, enemy);
            h.assertTrue(
                    town.watch.currentAlarm(h.getLevel(), at) == enemy,
                    "Other defenders cannot find the threat");
            guard.setTarget(enemy);
            guard.setHealth(guard.getMaxHealth() * .39F);
            var retreat = new GuardRetreatGoal(guard);
            h.assertTrue(retreat.canUse(), "Officer did not break off");
            retreat.start();
            guard.setHealth(guard.getMaxHealth() * .79F);
            h.assertTrue(
                    guard.getTarget() == null && retreat.canContinueToUse(),
                    "Officer rejoined combat while wounded");
            guard.setHealth(guard.getMaxHealth() * .81F);
            h.assertTrue(!retreat.canContinueToUse(), "Healthy officer remained in retreat");
            retreat.stop();
            enemy.discard();
            h.assertTrue(
                    town.watch.currentAlarm(h.getLevel(), at) == null,
                    "An unloaded target remained active");
        } finally {
            enemy.discard();
            guard.discard();
            VillageSavedData.get(h.getLevel()).villages.remove(town.id);
        }
        h.succeed();
    }

    /** Exercise both goal selectors and real damage in a roofed yard, safe from sunlight. */
    @GameTest(template = "service_test", batch = "watch_duel", timeoutTicks = 220)
    public static void equippedGuardDefendsAgainstAnAttackingZombie(GameTestHelper h) {
        for (int x = 1; x <= 11; x++)
            for (int z = 1; z <= 11; z++) {
                boolean edge = x == 1 || x == 11 || z == 1 || z == 11;
                for (int y = 1; y <= 5; y++) {
                    h.setBlock(
                            new BlockPos(x, y, z),
                            edge || y == 1 || y == 5 ? Blocks.STONE : Blocks.AIR);
                }
            }
        var level = h.getLevel();
        var hall = h.absolutePos(new BlockPos(4, 2, 6));
        var town = new Village(UUID.randomUUID(), "Duel", hall);
        town.officialsSpawned = true;
        town.lastOfficialCheck = Integer.MAX_VALUE;
        town.lastSocialDay = Calendar.day(level);
        town.buildings.put(
                hall.asLong(),
                new Building(
                        BuildingType.TOWN_HALL,
                        hall,
                        hall,
                        Direction.WEST,
                        new BoundingBox(hall),
                        true));
        var guard = officer(h, town);
        guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        guard.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        var enemy = EntityType.ZOMBIE.create(level);
        enemy.moveTo(guard.getX() + 4, guard.getY(), guard.getZ(), 90, 0);
        enemy.setPersistenceRequired();
        level.addFreshEntity(enemy);
        enemy.setTarget(guard);
        guard.setNoAi(false);
        h.runAfterDelay(
                180,
                () -> {
                    try {
                        h.assertTrue(
                                guard.isAlive() && !enemy.isAlive(),
                                "The watch failed to stop a zombie. Guard HP "
                                        + guard.getHealth()
                                        + ", enemy HP "
                                        + enemy.getHealth()
                                        + ", task "
                                        + guard.getWorkStatus().getString());
                        h.assertTrue(
                                guard.getMainHandItem().is(Items.IRON_SWORD)
                                        && guard.getMainHandItem().getDamageValue() > 0,
                                "The zombie died without a sword strike");
                    } finally {
                        enemy.discard();
                        guard.discard();
                        VillageSavedData.get(level).villages.remove(town.id);
                    }
                    h.succeed();
                });
    }
}
