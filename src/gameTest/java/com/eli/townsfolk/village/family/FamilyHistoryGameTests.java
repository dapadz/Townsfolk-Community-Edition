package com.eli.townsfolk.village.family;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.culture.Funeral;
import com.eli.townsfolk.village.family.FamilyHousingGameTests.Scene;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FamilyHistoryGameTests {
    private static Scene couple(GameTestHelper h) {
        var scene = new Scene(h, BuildingType.HOUSE_MEDIUM);
        scene.bed(3);
        scene.bed(5);
        scene.bed(7);
        var a = scene.person(Profession.UNEMPLOYED, false);
        var b = scene.person(Profession.UNEMPLOYED, true);
        scene.v.families.engage(a.getUUID(), b.getUUID());
        h.assertTrue(scene.review() != null, "No home for the test household");
        scene.wedding(a, b);
        return scene;
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void twoAddressesSurviveFailedWedding(GameTestHelper h) {
        var s = new Scene(h, BuildingType.HOUSE_MEDIUM);
        var a = s.person(Profession.UNEMPLOYED, false);
        var b = s.person(Profession.UNEMPLOYED, true);
        var door = h.absolutePos(new BlockPos(10, 2, 6));
        var old =
                new Building(
                        BuildingType.HOUSE_SMALL,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(9, 1, 5)),
                                h.absolutePos(new BlockPos(11, 5, 10))),
                        true);
        s.v.buildings.put(door.asLong(), old);
        s.bed(10);
        old.beds.add(s.home.beds.removeFirst());
        s.bed(3);
        s.bed(5);
        a.setHomeBed(s.home.beds.getFirst());
        b.setHomeBed(old.beds.getFirst());
        s.v.assignHome(a.getUUID(), s.home, a.getHomeBed());
        s.v.assignHome(b.getUUID(), old, b.getHomeBed());
        s.v.families.engage(a.getUUID(), b.getUUID());
        h.assertTrue(s.review() == null, "Two houses counted together");
        var loaded = Village.load(s.v.save());
        h.assertTrue(
                loaded.families.engaged(a.getUUID())
                        && a.getHomeBed().equals(loaded.bedOf(a.getUUID()))
                        && b.getHomeBed().equals(loaded.bedOf(b.getUUID())),
                "Engagement released an old bed");
        s.bed(7);
        h.assertTrue(s.review() != null, "No booking after extension");
        h.setBlock(new BlockPos(7, 2, 7), Blocks.AIR);
        h.assertTrue(
                !s.v.families.moveForWedding(h.getLevel(), s.manager, 1, a, b),
                "A missing spare bed allowed a wedding");
        h.assertTrue(
                s.v.homeOf(a.getUUID()) == s.home && s.v.homeOf(b.getUUID()) == old,
                "A failed wedding displaced a resident");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void oneHouseholdPerApartment(GameTestHelper h) {
        var s = new Scene(h, BuildingType.HOUSE_LARGE);
        var frame = h.absolutePos(new BlockPos(1, 2, 4));
        s.home.complex =
                new Building(
                        BuildingType.APARTMENT_BLOCK,
                        frame,
                        frame,
                        Direction.WEST,
                        s.home.bounds,
                        true);
        for (int x : List.of(3, 5, 7, 9)) s.bed(x);
        var a = s.person(Profession.UNEMPLOYED, false);
        var b = s.person(Profession.UNEMPLOYED, true);
        var neighbor = s.person(Profession.UNEMPLOYED, true);
        s.v.families.engage(a.getUUID(), b.getUUID());
        h.assertTrue(
                s.review() != null && s.v.claimBed(neighbor) == null,
                "A stranger took the fourth bed of a booked flat");
        s.wedding(a, b);
        h.assertTrue(s.v.claimBed(neighbor) == null, "A stranger moved into a married household");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void noEvictionAfterWorkshopContractChange(GameTestHelper h) {
        var s = new Scene(h, BuildingType.WORKSHOP);
        var master = s.person(Profession.ARTIST, false);
        var spouse = s.person(Profession.UNEMPLOYED, true);
        for (int x : List.of(3, 5, 7)) s.bed(x);
        s.v.farms.assignHire(master.getUUID(), s.home.framePos.asLong());
        master.setHomeBed(s.v.claimBed(master));
        s.v.families.engage(master.getUUID(), spouse.getUUID());
        h.assertTrue(s.review() != null, "Workshop did not accept the couple");
        s.wedding(master, spouse);
        s.child(master, spouse);
        var before = java.util.Map.copyOf(s.v.bedOwners);
        master.setProfession(Profession.BAKER);
        s.v.validateBeds(h.getLevel(), s.v.roster.keySet(), 2);
        s.review();
        h.assertTrue(
                !s.v.families.boundToWorkshop(master.getUUID()),
                "Former master remained locked to the old trade");
        var loaded = Village.load(s.v.save());
        loaded.validateBeds(h.getLevel(), loaded.roster.keySet(), 3);
        h.assertTrue(
                before.size() == 3 && before.equals(loaded.bedOwners),
                "Changing trade evicted the workshop household");
        for (var member : s.people) {
            h.assertTrue(
                    loaded.bedOf(member.getUUID()).equals(member.getHomeBed())
                            && loaded.homeOf(member.getUUID()) != null,
                    "Workshop protection did not survive reloading");
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void childKeepsHomeWhileGuardianLivesInBarracks(GameTestHelper h) {
        var s = couple(h);
        var father = s.people.get(0);
        var mother = s.people.get(1);
        var child = s.child(father, mother);
        var previous = child.getHomeBed();
        child.addFriendship(mother.getUUID(), 80);
        father.addGrudge(mother.getUUID(), 90);
        for (int day = 1; day <= 7; day++) s.v.families.review(h.getLevel(), s.manager, day, true);
        h.assertTrue(
                mother.getUUID().equals(s.v.historyFamily.guardian(child.getUUID())),
                "Missing initial custody");
        var door = h.absolutePos(new BlockPos(10, 2, 6));
        var barracks =
                new Building(
                        BuildingType.BARRACKS,
                        door,
                        door,
                        Direction.WEST,
                        BoundingBox.fromCorners(
                                h.absolutePos(new BlockPos(9, 1, 5)),
                                h.absolutePos(new BlockPos(11, 5, 10))),
                        true);
        s.v.buildings.put(door.asLong(), barracks);
        for (int x : List.of(9, 10)) {
            s.bed(x);
            barracks.beds.add(s.home.beds.removeLast());
        }
        s.v.invalidateCaches();
        father.setProfession(Profession.GUARD);
        s.v.noteResident(father);
        s.v.assignRecruitBed(father, barracks, barracks.beds.getFirst());
        Funeral.hold(h.getLevel(), s.v, mother, Component.literal("test"));
        s.v.removeResident(mother.getUUID());
        mother.discard();
        s.v.families.review(h.getLevel(), s.manager, 8, true);
        s.v.validateBeds(h.getLevel(), s.v.roster.keySet(), 8);
        h.assertTrue(
                father.getUUID().equals(s.v.historyFamily.guardian(child.getUUID()))
                        && s.v.homeOf(father.getUUID()) == barracks,
                "Surviving guard lost custody or barracks");
        h.assertTrue(
                previous.equals(child.getHomeBed())
                        && previous.equals(s.v.bedOf(child.getUUID()))
                        && s.v.families.needsMove(child.getUUID()),
                "A free barracks bed displaced the guard's child");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void familyCashBuysBreadOnce(GameTestHelper h) {
        var s = couple(h);
        var a = s.people.get(0);
        var b = s.people.get(1);
        var child = s.child(a, b);
        a.clearPurse();
        b.clearPurse();
        for (int i = 0; i < 10; i++) a.earn(1);
        b.earn(290);
        h.assertTrue(
                a.getPurse() == 7
                        && b.getPurse() == 203
                        && s.v.families.balance(child.getUUID()) == 90,
                "Fractional wages were rounded away");
        var loaded = Village.load(s.v.save());
        h.assertTrue(
                loaded.families.balance(b.getUUID()) == 90,
                "Family funds did not survive reloading");
        var shopkeeper = s.person(Profession.BAKER, false);
        var chest = h.absolutePos(new BlockPos(5, 2, 4));
        h.setBlock(new BlockPos(5, 2, 4), Blocks.BARREL);
        var bakery =
                new Building(
                        BuildingType.BAKERY, chest, chest, Direction.WEST, s.home.bounds, true);
        bakery.containers.add(chest);
        s.v.buildings.put(chest.asLong(), bakery);
        s.v.farms.assignHire(shopkeeper.getUUID(), chest.asLong());
        var stock = StorageAccess.container(h.getLevel(), chest);
        stock.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 16)));
        int before = shopkeeper.getPurse();
        var offer = s.v.economy.reserveMeal(child, chest, bakery);
        h.assertTrue(
                offer != null && s.v.economy.collectMeal(child, offer, 3).is(Items.BREAD),
                "Child could not buy bread");
        h.assertTrue(
                s.v.families.balance(child.getUUID()) == 35
                        && b.getPurse() == 203
                        && shopkeeper.getPurse() == before + 55,
                "The same purchase charged both wallets or credited no seller");
        h.assertTrue(
                s.v.economy.collectMeal(child, offer, 3).isEmpty()
                        && s.v.families.balance(a.getUUID()) == 35,
                "Replayed sale spent family funds twice");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void prolongedConflictAndCustody(GameTestHelper h) {
        var s = couple(h);
        var a = s.people.get(0);
        var b = s.people.get(1);
        var child = s.child(a, b);
        child.addFriendship(b.getUUID(), 80);
        a.addGrudge(b.getUUID(), 90);
        for (int i = 1; i <= 6; i++) s.v.families.review(h.getLevel(), s.manager, i, true);
        h.assertTrue(a.isMarried() && b.isMarried(), "A short quarrel ended the marriage");
        s.v.families.review(h.getLevel(), s.manager, 7, true);
        h.assertTrue(
                !a.isMarried()
                        && !b.isMarried()
                        && b.getUUID().equals(s.v.historyFamily.guardian(child.getUUID())),
                "Custody ignored the child's relationship");
        var restored = Village.load(s.v.save());
        h.assertTrue(
                restored.families.needsMove(a.getUUID()) && restored.bedOwners.size() == 3,
                "A separation evicted residents");
        h.assertTrue(
                !restored.historyFamily.canCourt(a.getUUID(), 13)
                        && restored.historyFamily.canCourt(a.getUUID(), 14),
                "Remarriage wait did not expire after one week");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void inheritThroughChunkUnload(GameTestHelper h) {
        var s = couple(h);
        var a = s.people.get(0);
        var b = s.people.get(1);
        var child = s.child(a, b);
        a.clearPurse();
        b.clearPurse();
        child.clearPurse();
        a.credit(101);
        h.assertTrue(s.v.bankAccounts.deposit(a, 48) == 48, "Could not set up a split estate");
        a.inventory.setItem(0, new ItemStack(Items.APPLE, 2));
        var snapshot = b.saveWithoutId(new CompoundTag());
        b.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        Funeral.hold(h.getLevel(), s.v, a, Component.literal("test"));
        s.v.removeResident(a.getUUID());
        Funeral.hold(h.getLevel(), s.v, a, Component.literal("repeat"));
        h.assertTrue(
                child.getPurse() == 0
                        && s.v.bankAccounts.savings(a.getUUID()) == 0
                        && a.getPurse() == 0,
                "The estate was shared despite a living spouse or paid twice");
        var restored = Village.load(s.v.save());
        var survivor = ModEntities.TOWNSFOLK.get().create(h.getLevel());
        survivor.load(snapshot);
        h.assertTrue(
                survivor.isMarried() && survivor.getUUID().equals(b.getUUID()),
                "Missing spouse in original snapshot");
        restored.noteResident(survivor);
        restored.noteResident(survivor);
        h.assertTrue(!survivor.isMarried(), "Returned survivor remained married");
        h.assertTrue(
                survivor.getPurse() == 101,
                "Returned survivor received " + survivor.getPurse() + " pennies instead of 101");
        h.assertTrue(
                survivor.inventory.countItem(Items.APPLE) == 2,
                "Returned survivor lost or duplicated an item");
        var cards = restored.historyFamily.branch(child.getUUID(), -1).getAsJsonArray("cards");
        h.assertTrue(
                cards.asList().stream()
                        .anyMatch(
                                e ->
                                        e.getAsJsonObject().has("died")
                                                && e.getAsJsonObject()
                                                        .get("role")
                                                        .getAsString()
                                                        .equals("father")),
                "Child lost the deceased parent in the archive");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_history")
    public static void legacyFamilyAndOrphanWithGrandparent(GameTestHelper h) {
        var s = couple(h);
        var father = s.people.get(0);
        var mother = s.people.get(1);
        var child = s.child(father, mother);
        var unrelated = s.person(Profession.UNEMPLOYED, false);
        var grandparent = s.person(Profession.UNEMPLOYED, true);
        // Pre-update family data has neither an archive nor an account balance.
        var save = s.v.save();
        save.remove("Genealogy");
        var household = save.getCompound("Families").getList("Households", 10).getCompound(0);
        for (String key :
                List.of(
                        "Balance",
                        "FatherTenths",
                        "MotherTenths",
                        "Review",
                        "Crisis",
                        "NextBirthDay",
                        "WeddingDelays",
                        "WeddingRetry")) household.remove(key);
        var restored = Village.load(save);
        h.assertTrue(
                restored.families.balance(father.getUUID()) == 0
                        && restored.bedOwners.size() == 3
                        && restored.families.livesAt(
                                child.getUUID(), restored.homeOf(child.getUUID())),
                "Lost the old household on upgrade");
        var record = s.v.roster.get(father.getUUID());
        record.mother = grandparent.getUUID();
        h.assertTrue(grandparent.isRelatedTo(child), "Kinship check missed a grandparent");
        // Preserve the real entity's parent link across death as well.
        var snapshot = father.saveWithoutId(new CompoundTag());
        snapshot.putUUID("Mother", grandparent.getUUID());
        father.load(snapshot);
        Funeral.hold(h.getLevel(), s.v, father, Component.literal("test"));
        s.v.removeResident(father.getUUID());
        h.assertTrue(
                mother.getUUID().equals(s.v.historyFamily.guardian(child.getUUID())),
                "Surviving parent lost custody");
        Funeral.hold(h.getLevel(), s.v, mother, Component.literal("test"));
        s.v.removeResident(mother.getUUID());
        var archive = Village.load(s.v.save());
        h.assertTrue(
                grandparent.getUUID().equals(archive.historyFamily.guardian(child.getUUID()))
                        && !unrelated
                                .getUUID()
                                .equals(archive.historyFamily.guardian(child.getUUID())),
                "The nearest relative was skipped");
        h.assertTrue(
                archive.historyFamily.related(grandparent.getUUID(), child.getUUID())
                        && archive.historyFamily
                                        .branch(child.getUUID(), 0)
                                        .getAsJsonArray("cards")
                                        .size()
                                == 2,
                "An earlier generation vanished");
        s.finish();
    }
}
