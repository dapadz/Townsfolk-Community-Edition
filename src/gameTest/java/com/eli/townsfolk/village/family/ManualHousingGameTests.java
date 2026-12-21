package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.family.FamilyHousingGameTests.Scene;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ManualHousingGameTests {
    private static Building second(Scene s, BuildingType type, int count) {
        var door = s.h.absolutePos(new BlockPos(9, 2, 5));
        var site =
                new Building(
                        type,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(
                                s.h.absolutePos(new BlockPos(8, 1, 4)),
                                s.h.absolutePos(new BlockPos(11, 5, 10))),
                        true);
        for (int i = 0; i < count; i++) {
            s.bed(8 + i);
            site.beds.add(s.home.beds.removeLast());
        }
        s.v.buildings.put(door.asLong(), site);
        s.v.invalidateCaches();
        return site;
    }

    @GameTest(template = "service_test", batch = "manual_housing")
    public static void grownChildCountsUntilTheyCanMoveOut(GameTestHelper h) {
        var s = new Scene(h, BuildingType.WORKSHOP);
        var master = s.person(Profession.ARTIST, false);
        var spouse = s.person(Profession.UNEMPLOYED, true);
        s.v.farms.assignHire(master.getUUID(), s.home.framePos.asLong());
        for (int x : List.of(3, 5, 7)) s.bed(x);
        master.setHomeBed(s.v.claimBed(master));
        s.v.families.engage(master.getUUID(), spouse.getUUID());
        h.assertTrue(s.review() != null, "Could not reserve workshop");
        s.wedding(master, spouse);
        var adult = s.child(master, spouse);
        var original = adult.getHomeBed();
        adult.setChild(false);
        adult.setProfession(Profession.UNEMPLOYED);
        s.v.noteResident(adult);
        s.v.fixedHomes.add(adult.getUUID());
        var destination = second(s, BuildingType.HOUSE_SMALL, 1);
        s.review();
        var request = Text.json(s.v.families.requests().getFirst()).getAsJsonObject();
        var args = request.getAsJsonArray("with");
        h.assertTrue(
                s.v.homeOf(adult.getUUID()) == s.home
                        && request.get("translate")
                                .getAsString()
                                .equals("village.family.workshop_full")
                        && args.get(4).getAsInt() == 3
                        && args.get(5).getAsInt() == 3
                        && args.get(6).getAsInt() == 1,
                "A fixed grown child was evicted or ignored in the bed count");
        s.v.automaticHousing(adult.getUUID());
        s.review();
        var spare = s.v.families.cradle(h.getLevel(), master, spouse);
        h.assertTrue(
                s.v.homeOf(adult.getUUID()) == destination
                        && destination.beds.contains(adult.getHomeBed())
                        && spare != null
                        && spare.bed().equals(original)
                        && s.v.families.requests().isEmpty(),
                "A secure move did not free the child's bed for the household");
        var cards = s.v.historyFamily.branch(adult.getUUID(), -1).getAsJsonArray("cards");
        var self = cards.get(2).getAsJsonObject();
        h.assertTrue(
                self.get("father").getAsString().equals(master.getStringUUID())
                        && self.get("mother").getAsString().equals(spouse.getStringUUID()),
                "Moving out removed parent links from the family tree");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "manual_housing")
    public static void moveCoupleAndChildFromEitherSpouse(GameTestHelper h) {
        var s = new Scene(h, BuildingType.HOUSE_MEDIUM);
        var a = s.person(Profession.UNEMPLOYED, false);
        var b = s.person(Profession.UNEMPLOYED, true);
        for (int x : List.of(3, 5, 7)) s.bed(x);
        s.v.families.engage(a.getUUID(), b.getUUID());
        h.assertTrue(s.review() != null, "Could not book original home");
        s.wedding(a, b);
        var child = s.child(a, b);
        var old = Map.copyOf(s.v.bedOwners);
        var target = second(s, BuildingType.HOUSE_LARGE, 2);
        long key = target.framePos.asLong();
        ManualHousing.assign(h.getLevel(), s.v, b.getUUID(), key);
        h.assertTrue(
                s.v.bedOwners.equals(old) && s.v.fixedHomes.isEmpty(),
                "A partial move evicted family members");
        s.bed(10);
        target.beds.add(s.home.beds.removeLast());
        ManualHousing.assign(h.getLevel(), s.v, child.getUUID(), key);
        h.assertTrue(s.v.bedOwners.equals(old), "An unaccompanied child left home");
        var result = ManualHousing.assign(h.getLevel(), s.v, b.getUUID(), key);
        for (var member : s.people) {
            h.assertTrue(
                    s.v.homeOf(member.getUUID()) == target
                            && target.beds.contains(member.getHomeBed()),
                    "The family was not moved together: " + Text.encode(result));
        }
        s.review();
        var after = Map.copyOf(s.v.bedOwners);
        var restored = Village.load(s.v.save());
        h.assertTrue(
                after.size() == 3
                        && after.equals(restored.bedOwners)
                        && restored.fixedHomes.containsAll(List.of(a.getUUID(), b.getUUID())),
                "The manual address did not survive reloading");
        ManualHousing.assign(h.getLevel(), s.v, a.getUUID(), null);
        h.assertTrue(
                s.v.fixedHomes.isEmpty() && s.v.bedOwners.equals(after),
                "Automatic mode moved someone immediately");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "manual_housing")
    public static void manualAddressRespectsFlatsAndRealPaths(GameTestHelper h) {
        var s = new Scene(h, BuildingType.HOUSE_SMALL);
        var first = s.person(Profession.UNEMPLOYED, false);
        var other = s.person(Profession.UNEMPLOYED, true);
        s.bed(3);
        var target = second(s, BuildingType.HOUSE_MEDIUM, 2);
        target.complex =
                new Building(
                        BuildingType.APARTMENT_BLOCK,
                        s.home.framePos,
                        s.home.doorPos,
                        Direction.WEST,
                        s.home.bounds,
                        true);
        ManualHousing.assign(h.getLevel(), s.v, first.getUUID(), s.home.framePos.asLong());
        var before = Map.copyOf(s.v.bedOwners);
        h.assertTrue(s.v.fixedHomes.contains(first.getUUID()), "Missing initial manual address");
        for (int x = 8; x <= 11; x++)
            for (int y = 2; y <= 5; y++)
                for (int z = 4; z <= 10; z++) {
                    if (y != 2 || x > 9 || z != 7 && z != 8)
                        h.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
        var result =
                ManualHousing.assign(h.getLevel(), s.v, first.getUUID(), target.framePos.asLong());
        h.assertTrue(
                Text.encode(result).contains("village.housing.route")
                        && before.equals(s.v.bedOwners)
                        && s.v.fixedHomes.contains(first.getUUID()),
                "An unreachable flat displaced a resident: " + Text.encode(result));
        for (int x = 8; x <= 11; x++)
            for (int y = 2; y <= 5; y++)
                for (int z = 4; z <= 10; z++) {
                    if (y != 2 || x > 9 || z != 7 && z != 8)
                        h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
        ManualHousing.assign(h.getLevel(), s.v, other.getUUID(), target.framePos.asLong());
        ManualHousing.assign(h.getLevel(), s.v, first.getUUID(), target.framePos.asLong());
        h.assertTrue(
                s.v.homeOf(first.getUUID()) == s.home && s.v.homeOf(other.getUUID()) == target,
                "Manual selection ignored exclusive apartment occupancy");
        var housing = new ManualHousing(h.getLevel(), s.v);
        var building = new JsonObject();
        building.addProperty("loaded", true);
        housing.describe(target, target.beds, building);
        var resident = new JsonObject();
        housing.describe(s.v.roster.get(first.getUUID()), s.home, resident);
        h.assertTrue(
                building.get("housingFree").getAsInt() == 1
                        && resident.getAsJsonArray("housingChoices").isEmpty()
                        && resident.get("manualHome").getAsLong() == s.home.framePos.asLong(),
                "The book offered another household's flat");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "manual_housing")
    public static void noManualBypassForGuardOrMaster(GameTestHelper h) {
        var s = new Scene(h, BuildingType.WORKSHOP);
        var master = s.person(Profession.ARTIST, false);
        var guard = s.person(Profession.GUARD, true);
        s.v.farms.assignHire(master.getUUID(), s.home.framePos.asLong());
        var civilian = second(s, BuildingType.HOUSE_MEDIUM, 2);
        ManualHousing.assign(h.getLevel(), s.v, master.getUUID(), civilian.framePos.asLong());
        h.assertTrue(
                s.v.fixedHomes.contains(master.getUUID()),
                "Missing address while workshop has no bed");
        s.bed(3);
        h.assertTrue(s.v.needsHomeReview(master), "A manual address hid a new service bed");
        master.setHomeBed(s.v.claimBed(master));
        h.assertTrue(
                s.v.homeOf(master.getUUID()) == s.home,
                "The master never claimed the new workshop bed");
        ManualHousing.assign(h.getLevel(), s.v, master.getUUID(), s.home.framePos.asLong());
        ManualHousing.assign(h.getLevel(), s.v, master.getUUID(), civilian.framePos.asLong());
        ManualHousing.assign(h.getLevel(), s.v, guard.getUUID(), civilian.framePos.asLong());
        h.assertTrue(
                s.v.homeOf(master.getUUID()) == s.home && s.v.bedOf(guard.getUUID()) == null,
                "Manual addresses bypassed service housing");
        s.finish();
    }
}
