package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.security.WatchOrders.Shift;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Full-life-cycle checks use real street blocks and the same NBT as an existing town. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class SharedRoutesGameTests {
    private SharedRoutesGameTests() {}

    @GameTest(template = "service_test", batch = "watch_routes", skyAccess = true)
    public static void namedPatrolSurvivesReloadWhilePersonalOrdersDetach(GameTestHelper h) {
        var level = h.getLevel();
        var start = new BlockPos(2, 2, 3);
        for (int i = 0; i < 9; i++) {
            h.setBlock(start.east(i).below(), Blocks.STONE);
            for (int y = 0; y < 6; y++) h.setBlock(start.east(i).above(y), Blocks.AIR);
        }
        var a = h.absolutePos(start);
        var town = new Village(UUID.randomUUID(), "Routes", a);
        var routes = town.watch.routes;
        var points = List.of(a, a.east(4), a.east(8));
        int id = routes.publish(level, town, 0, 0, "Северный мост", Shift.DAY, points);
        h.assertTrue(id == 1, "Cannot publish a new route");
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        for (var uuid : List.of(first, second)) {
            var r = new ResidentRecord();
            r.id = uuid;
            r.profession = Profession.GUARD.key();
            town.roster.put(uuid, r);
            h.assertTrue(routes.assign(level, town, uuid, id), "Cannot assign an officer");
            h.assertTrue(town.watch.edit(level, uuid, "watch_wait", 8), "Wait time rejected");
        }
        var tag = town.watch.save();
        town.watch.load(new net.minecraft.nbt.CompoundTag());
        h.assertTrue(routes.assigned(first) == 0, "Old world inherited a route");
        town.watch.load(tag);
        var snapshot = new JsonObject();
        routes.describe(snapshot);
        long version =
                snapshot.getAsJsonArray("patrolRoutes")
                        .get(0)
                        .getAsJsonObject()
                        .get("version")
                        .getAsLong();
        h.assertTrue(
                routes.assigned(first) == id && !routes.delete(id, version),
                "Assigned route could be deleted");
        h.assertTrue(town.watch.edit(level, second, "watch_remove", 1), "Map edit failed");
        h.assertTrue(routes.assigned(second) == 0, "Personal edit still linked to route");
        h.assertTrue(
                routes.publish(level, town, id, version, "Мост", Shift.NIGHT, points.reversed())
                        == id,
                "Shared update failed");
        h.assertTrue(
                routes.publish(level, town, id, version, "Stale", Shift.DAY, points) == 0,
                "Stale update committed");
        var changed = town.watch.orders(first);
        h.assertTrue(
                changed.points().equals(points.reversed())
                        && changed.seconds() == 8
                        && changed.shift() == Shift.NIGHT,
                "Shared revision or personal setup lost");
        h.assertTrue(
                town.watch.orders(second).points().equals(List.of(a, a.east(8))),
                "Personal edit overwritten");
        h.assertTrue(
                routes.assign(level, town, first, 0) && town.watch.orders(first).points().isEmpty(),
                "Automatic mode not restored");
        h.assertTrue(
                !routes.assign(level, town, second, Long.MAX_VALUE), "Invalid route ID accepted");
        h.succeed();
    }
}
