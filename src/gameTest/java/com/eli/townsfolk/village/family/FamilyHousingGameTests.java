package com.eli.townsfolk.village.family;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.StorageAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class FamilyHousingGameTests {
    @GameTest(template = "service_test", batch = "family_treasury")
    public static void churchAndFamilyFundsStayPrivateAcrossOverlappingZones(GameTestHelper h) {
        Scene s = new Scene(h, BuildingType.HOUSE_MEDIUM);
        Building hall =
                new Building(
                        BuildingType.TOWN_HALL,
                        s.v.townHallFrame,
                        s.v.townHallFrame,
                        Direction.WEST,
                        s.home.bounds,
                        true);
        BlockPos frame = h.absolutePos(new BlockPos(4, 2, 4));
        Building church =
                new Building(
                        BuildingType.CHURCH, frame, frame, Direction.WEST, s.home.bounds, true);
        s.v.buildings.put(hall.framePos.asLong(), hall);
        s.v.buildings.put(church.framePos.asLong(), church);
        for (int i = 0; i < 3; i++) {
            BlockPos local = new BlockPos(4 + i, 2, 7);
            BlockPos chest = h.absolutePos(local);
            h.setBlock(local, Blocks.BARREL);
            StorageAccess.container(h.getLevel(), chest)
                    .setItem(0, ModComponents.mark(new ItemStack(Items.EMERALD, 2)));
            hall.containers.add(chest);
            if (i == 0) s.home.containers.add(chest);
            if (i == 1) church.containers.add(chest);
        }
        s.v.coffers = 0;
        h.assertTrue(s.v.wealth(h.getLevel()) == 200, "Church or housing funds included in wealth");
        h.assertTrue(s.v.withdraw(h.getLevel(), 600) == 200, "The treasury used private funds");
        for (var building : List.of(s.home, church)) {
            var container = StorageAccess.container(h.getLevel(), building.containers.getFirst());
            h.assertTrue(
                    container.countItem(Items.EMERALD) == 2,
                    "Public spending touched the wrong chest");
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_wait")
    public static void coupleKeepsPlaceUntilThirdBedExists(GameTestHelper h) {
        Scene s = new Scene(h, BuildingType.HOUSE_MEDIUM);
        var groom = s.person(Profession.UNEMPLOYED, false);
        var bride = s.person(Profession.UNEMPLOYED, true);
        s.bed(3);
        s.bed(5);
        s.v.families.engage(groom.getUUID(), bride.getUUID());
        h.assertTrue(
                s.review() == null && s.v.families.requests().size() == 1,
                "Two beds allowed a wedding");
        int messages = s.v.history.size();
        var copy = Village.load(s.v.save());
        h.assertTrue(
                copy.families.engaged(bride.getUUID()) && copy.families.requests().size() == 1,
                "Lost engagement on save");
        s.review();
        h.assertTrue(messages == s.v.history.size(), "Repeated the same housing request");
        s.bed(7);
        h.assertTrue(s.review() != null && s.v.freeHouseBeds() == 0, "Wedding beds not reserved");
        h.assertTrue(
                s.v.claimBed(s.person(Profession.UNEMPLOYED, false)) == null,
                "Another resident took the reservation");
        h.assertTrue(
                s.v.families.cradle(h.getLevel(), groom, bride) == null,
                "Unmarried couple had a child");
        s.wedding(groom, bride);
        h.assertTrue(
                !s.v.hiring.placeManual(h.getLevel(), groom, Profession.GUARD),
                "Married resident joined the guard");
        groom.setProfession(Profession.GUARD);
        h.assertTrue(
                groom.getProfession() != Profession.GUARD, "Direct role change bypassed marriage");
        var child = s.child(groom, bride);
        h.assertTrue(
                s.v.homeOf(child.getUUID()) == s.home && s.v.bedOwners.size() == 3,
                "Child lacks a bed");
        h.assertTrue(
                s.v.families.cradle(h.getLevel(), groom, bride) == null,
                "Full house allowed another birth");
        s.bed(9);
        s.review();
        var another = s.child(groom, bride);
        h.assertTrue(
                !child.getHomeBed().equals(another.getHomeBed()) && s.v.bedOwners.size() == 4,
                "Second child lost a sibling's bed");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "family_workshop")
    public static void workshopFamilyStaysTogether(GameTestHelper h) {
        Scene s = new Scene(h, BuildingType.WORKSHOP);
        var master = s.person(Profession.ARTIST, false);
        var bride = s.person(Profession.UNEMPLOYED, true);
        var guard = s.person(Profession.GUARD, false);
        h.assertTrue(!FamilyHousing.eligible(guard), "Guard was allowed to marry");
        s.bed(3);
        s.v.farms.assignHire(master.getUUID(), s.home.framePos.asLong());
        master.setHomeBed(s.v.claimBed(master));
        var old = master.getHomeBed();
        s.v.families.engage(master.getUUID(), bride.getUUID());
        h.assertTrue(
                s.review() == null
                        && old != null
                        && old.equals(master.getHomeBed())
                        && com.eli.townsfolk.text.Text.encode(s.v.families.requests().getFirst())
                                .contains("village.family.expand"),
                "The master did not request a larger workshop");
        s.bed(5);
        s.bed(7);
        h.assertTrue(s.review() != null, "Expanded workshop was ignored");
        s.wedding(master, bride);
        var child = s.child(master, bride);
        var restored = Village.load(s.v.save());
        for (var member : List.of(master, bride, child)) {
            var home = restored.homeOf(member.getUUID());
            h.assertTrue(
                    home != null && home.type == BuildingType.WORKSHOP,
                    "A family member lost workshop housing");
            h.assertTrue(
                    member.getHomeBed().equals(s.v.claimBed(member)),
                    "Daily assignment split the family");
        }
        s.finish();
    }

    public static final class Scene {
        public final GameTestHelper h;
        public final Village v;
        public final Building home;
        public final VillageManager manager;
        public final List<TownsfolkEntity> people = new ArrayList<>();

        public Scene(GameTestHelper h, BuildingType type) {
            this.h = h;
            for (int x = 0; x <= 12; x++)
                for (int z = 0; z <= 12; z++)
                    for (int y = 1; y <= 5; y++) {
                        h.setBlock(new BlockPos(x, y, z), y == 1 ? Blocks.STONE : Blocks.AIR);
                    }
            manager = VillageManager.get(h.getLevel());
            v = new Village(UUID.randomUUID(), "Family", h.absolutePos(new BlockPos(0, 2, 0)));
            VillageSavedData.get(h.getLevel()).villages.put(v.id, v);
            BlockPos door = h.absolutePos(new BlockPos(2, 2, 5));
            home =
                    new Building(
                            type,
                            door,
                            door,
                            Direction.WEST,
                            BoundingBox.fromCorners(
                                    h.absolutePos(new BlockPos(2, 1, 2)),
                                    h.absolutePos(new BlockPos(11, 5, 11))),
                            true);
            v.buildings.put(door.asLong(), home);
        }

        public void bed(int x) {
            var state =
                    Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
            h.setBlock(new BlockPos(x, 2, 8), state.setValue(BedBlock.PART, BedPart.FOOT));
            h.setBlock(new BlockPos(x, 2, 7), state.setValue(BedBlock.PART, BedPart.HEAD));
            home.beds.add(h.absolutePos(new BlockPos(x, 2, 7)));
        }

        public TownsfolkEntity person(Profession profession, boolean female) {
            var folk = ModEntities.TOWNSFOLK.get().create(h.getLevel());
            BlockPos pos = h.absolutePos(new BlockPos(3 + people.size(), 2, 5));
            folk.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            folk.setProfession(profession);
            folk.setFemale(female);
            folk.setNoAi(true);
            folk.setOnGround(true);
            folk.setVillageId(v.id);
            h.getLevel().addFreshEntity(folk);
            people.add(folk);
            v.residentsCache = List.copyOf(people);
            v.noteResident(folk);
            return folk;
        }

        public FamilyHousing.Couple review() {
            return v.families.review(h.getLevel(), manager, 1, true);
        }

        void wedding(TownsfolkEntity a, TownsfolkEntity b) {
            h.assertTrue(
                    v.families.moveForWedding(h.getLevel(), manager, 1, a, b),
                    "Wedding move failed");
            a.marry(b);
        }

        TownsfolkEntity child(TownsfolkEntity a, TownsfolkEntity b) {
            var cradle = v.families.cradle(h.getLevel(), a, b);
            h.assertTrue(cradle != null, "No available child's bed");
            var child = person(Profession.CHILD, false);
            child.inheritFrom(a, b);
            v.families.welcome(a, child, cradle);
            return child;
        }

        public void finish() {
            people.forEach(TownsfolkEntity::discard);
            VillageSavedData.get(h.getLevel()).villages.remove(v.id);
            h.succeed();
        }
    }
}
