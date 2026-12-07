package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.block.GraveBedBlock;
import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.VillageDebugData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.FamilyHousingGameTests;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class ParishGameTests {
    private static FamilyHousingGameTests.Scene garden(GameTestHelper h) {
        var scene = new FamilyHousingGameTests.Scene(h, BuildingType.GRAVEYARD);
        scene.home.bounds =
                BoundingBox.fromCorners(
                        h.absolutePos(new BlockPos(1, 1, 1)),
                        h.absolutePos(new BlockPos(12, 5, 12)));
        for (int x = 1; x <= 12; x++)
            for (int z = 1; z <= 12; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.GRASS_BLOCK);
        return scene;
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void rowsKeepAisleAndHonorPlayerMarks(GameTestHelper h) {
        var s = garden(h);
        var plan = GravePlan.free(h.getLevel(), s.home, List.of(), 1, 12);
        h.assertTrue(plan.size() == 12, "Two rows should fit twelve plots");
        h.assertTrue(
                plan.stream().map(p -> p.head().getZ()).distinct().count() == 2,
                "Plan spread over unnecessary extra rows");
        for (var a : plan)
            for (var b : plan) {
                if (a == b) continue;
                h.assertTrue(!a.overlaps(b), "Missing gap between graves");
                if (a.facing() != b.facing())
                    h.assertTrue(
                            Math.abs(a.foot().getZ() - b.foot().getZ()) >= 3,
                            "Aisle is narrower than two blocks");
            }
        var first = plan.getFirst();
        h.assertTrue(
                GravePlan.free(h.getLevel(), s.home, List.of(first), 1, 12).size() == 11,
                "Reservation shrank the usable grid");
        var marked = h.absolutePos(new BlockPos(6, 2, 6));
        s.home.stallSpots.add(marked);
        h.assertTrue(
                GravePlan.free(h.getLevel(), s.home, List.of(), 1, 12).size() == 1,
                "Automatic graves ignored the manual plan");
        var north = GravePlan.free(h.getLevel(), s.home, List.of(), 3, 12);
        h.assertTrue(
                north.size() == 1 && north.getFirst().facing() == Direction.NORTH,
                "Manual facing ignored");
        h.getLevel().setBlockAndUpdate(marked, Blocks.OAK_LOG.defaultBlockState());
        h.assertTrue(
                GravePlan.free(h.getLevel(), s.home, List.of(), 1, 12).isEmpty(),
                "Manual plot would remove a tree");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void delayedBurialSurvivesSaveAndMovesBothBlocks(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var deceased = s.person(Profession.UNEMPLOYED, false);
        var friend = s.person(Profession.UNEMPLOYED, true);
        var id = deceased.getUUID();
        long day = Calendar.day(level);
        s.v.historyFamily.deceased(level, deceased, day, List.of());
        s.v.parish.reserve(
                level, deceased, Component.literal("Epitaph"), Set.of(friend.getUUID()), day + 1);
        var plot = s.v.parish.entries.get(id).plot;
        h.assertTrue(
                plot != null && level.getBlockState(plot.head()).isAir(),
                "Marker was raised before the ceremony");
        var copy = Village.load(s.v.save()).parish.entries.get(id);
        h.assertTrue(
                copy.pending && plot.equals(copy.plot) && copy.mourners.contains(friend.getUUID()),
                "Lost reservation or mourner on save");
        s.v.parish.entries.get(id).service = day - 1;
        s.v.parish.tick(level);
        h.assertTrue(
                level.getBlockEntity(plot.head()) instanceof GravestoneEntity stone
                        && id.equals(stone.person()),
                "Skipped ceremony lost the grave");
        h.assertTrue(
                level.getBlockState(plot.foot()).is(ModBlocks.GRAVE_BED.get()),
                "Missing flower bed");
        h.assertTrue(
                s.v.parish.restyle(level, id, 4)
                        && level.getBlockState(plot.head()).getValue(GravestoneBlock.STYLE) == 4
                        && level.getBlockState(plot.foot()).is(ModBlocks.GRAVE_BED.get()),
                "Restyling changed the second block");
        h.assertTrue(
                plot.head().equals(s.v.parish.address(friend, false)),
                "Friend was sent to an unrelated grave");
        s.v.parish.entries.get(id).cared = day - 14;
        friend.moveTo(
                plot.visitor().getX() + .5,
                plot.visitor().getY(),
                plot.visitor().getZ() + .5,
                0,
                0);
        h.assertTrue(
                s.v.parish.tend(level, plot.head(), friend, false),
                "Nearby mourner could not leave flowers");
        int mood = friend.getHappiness();
        s.v.parish.tend(level, plot.head(), friend, false);
        h.assertTrue(friend.getHappiness() == mood, "Repeated navigation awarded happiness twice");
        h.assertTrue(
                level.getBlockState(plot.foot()).getValue(GraveBedBlock.CARE) > 0,
                "Care was not recorded");
        h.assertTrue(s.v.parish.relocate(level, s.home, id), "Relocation failed");
        h.assertTrue(
                level.getBlockState(plot.head()).isAir()
                        && level.getBlockState(plot.foot()).isAir(),
                "Old grave left behind");
        var moved = Village.load(s.v.save()).parish.graveOf(id);
        h.assertTrue(
                moved != null
                        && !moved.equals(plot.head())
                        && level.getBlockEntity(moved) instanceof GravestoneEntity newStone
                        && id.equals(newStone.person()),
                "Ledger no longer points at the new marker");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void privateAnniversaryDoesNotDependOnGroupLeisure(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var lost = s.person(Profession.UNEMPLOYED, false);
        var visitor = s.person(Profession.UNEMPLOYED, true);
        var stranger = s.person(Profession.UNEMPLOYED, false);
        long date = Calendar.day(level) - Calendar.YEAR;
        s.v.historyFamily.deceased(level, lost, date, List.of());
        s.v.parish.reserve(
                level, lost, Component.literal("Epitaph"), Set.of(visitor.getUUID()), date + 1);
        s.v.parish.tick(level);
        var address = s.v.parish.graveOf(lost.getUUID());
        h.assertTrue(
                address != null && address.equals(s.v.parish.remembrance(visitor)),
                "Anniversary did not choose the friend's grave");
        h.assertTrue(
                s.v.parish.remembrance(stranger) == null,
                "Unrelated passerby received a private invitation");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void kitchenMealUsesOnlyChurchMoneyAndReachesOneHungryChild(GameTestHelper h) {
        var s = new FamilyHousingGameTests.Scene(h, BuildingType.CHURCH);
        var level = h.getLevel();
        var helper = s.person(Profession.CHURCH_ATTENDANT, false);
        var chef = s.person(Profession.CHEF, true);
        var child = s.person(Profession.CHILD, false);
        child.feed(-(child.getHunger() - 8) / 4);
        var pantry = h.absolutePos(new BlockPos(3, 2, 4));
        var chest = h.absolutePos(new BlockPos(8, 2, 4));
        for (var p : List.of(pantry, chest))
            level.setBlockAndUpdate(p, Blocks.BARREL.defaultBlockState());
        var kitchen =
                new Building(
                        BuildingType.KITCHEN, pantry, pantry, Direction.WEST, s.home.bounds, true);
        s.v.buildings.put(pantry.asLong(), kitchen);
        kitchen.containers.add(pantry);
        s.home.containers.add(chest);
        s.v.farms.assignHire(chef.getUUID(), pantry.asLong());
        var meals = s.v.parish.meals;
        var stock = StorageAccess.container(level, pantry);
        stock.setItem(0, ModComponents.mark(new ItemStack(Items.BREAD, 3)));
        int price = VillageEconomy.price(stock.getItem(0), 1, 3);
        h.assertTrue(
                meals.order(level, s.home, helper) == null,
                "An empty church treasury allowed a purchase");
        StorageAccess.container(level, chest).setItem(0, new ItemStack(Items.EMERALD, 20));
        var order = meals.order(level, s.home, helper);
        h.assertTrue(
                order != null && meals.collect(level, s.home, helper, order),
                "Funded helper failed to take one serving");
        h.assertTrue(
                stock.countItem(Items.BREAD) == 2
                        && ParishMeals.carries(helper)
                        && !meals.collect(level, s.home, helper, order),
                "Helper duplicated a serving");
        int hunger = child.getHunger();
        h.assertTrue(
                meals.give(level, s.home, helper, child)
                        && child.getHunger() > hunger
                        && !ParishMeals.carries(helper),
                "Hungry child did not receive the serving");
        h.assertTrue(meals.recipient(helper) == null, "Second serving offered on the same day");
        var report = new JsonObject();
        Village.load(s.v.save()).parish.meals.describe(level, s.home, report);
        h.assertTrue(
                report.get("churchMeals").getAsInt() == 1
                        && report.get("churchFoodCost").getAsInt() == price
                        && ChurchFunds.balance(level, s.home) * 100
                                        + report.get("churchChange").getAsInt()
                                        + price
                                == 2000,
                "Parish lost change or report totals when saved");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void oldStonesAreIdentifiedWithoutMovingOrTouchingEmptyMarkers(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var person = s.person(Profession.UNEMPLOYED, false);
        long day = Calendar.day(level);
        s.v.historyFamily.deceased(level, person, day, List.of());
        var old = h.absolutePos(new BlockPos(6, 2, 6));
        var empty = old.east();
        for (var p : List.of(old, empty))
            level.setBlockAndUpdate(p, ModBlocks.GRAVESTONE.get().defaultBlockState());
        var stone = (GravestoneEntity) level.getBlockEntity(old);
        stone.inscribe(person.getFullName(), Component.literal("Old memorial"), day, 41);
        s.v.parish.survey(level, s.home, true);
        h.assertTrue(
                old.equals(s.v.parish.graveOf(person.getUUID()))
                        && person.getUUID().equals(stone.person()),
                "Lost old address");
        h.assertTrue(level.getBlockState(old.north()).isAir(), "Survey modified landscaping");
        h.assertTrue(
                level.getBlockEntity(empty) instanceof GravestoneEntity blank
                        && blank.person() == null,
                "Adopted a player decoration");
        s.home.stallSpots.add(empty);
        h.assertTrue(
                !s.v.parish.relocate(level, s.home, person.getUUID())
                        && level.getBlockEntity(old) == stone,
                "Failed move destroyed original");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void approvedLayoutRotatesPairsAndReservationsWithoutRestyling(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var parish = s.v.parish;
        var editor = new GraveRenovation(parish);
        var day = Calendar.day(level);
        var a = s.person(Profession.UNEMPLOYED, false);
        var b = s.person(Profession.UNEMPLOYED, true);
        var c = s.person(Profession.PRIEST, true);
        a.marry(b);
        for (var person : List.of(a, b, c)) {
            s.v.historyFamily.deceased(level, person, day, List.of());
            h.assertTrue(
                    parish.reserve(
                            level,
                            person,
                            Component.literal("Epitaph " + person.getUUID()),
                            Set.of(a.getUUID()),
                            person == c ? day + 2 : day - 1),
                    "Missing initial plot");
        }
        parish.tick(level);
        var first = parish.entries.get(a.getUUID());
        var second = parish.entries.get(b.getUUID());
        var reserved = parish.entries.get(c.getUUID());
        var initial = first.plot;
        h.assertTrue(parish.restyle(level, a.getUUID(), 4), "Could not choose a personal style");
        first.candle = day;
        level.setBlockAndUpdate(
                initial.foot(),
                level.getBlockState(initial.foot()).setValue(GraveBedBlock.CARE, 2));
        var settings = new GraveSettings(2, 8, 3, 2, 3, 1, true, true, 1, 1 << 3);
        var plan = editor.plan(level, s.home, settings);
        h.assertTrue(
                initial.equals(first.plot) && plan.fits() && plan.moves().size() == 3,
                "Preview changed a plot or omitted a reservation");
        h.assertTrue(editor.apply(level, s.home, plan, false), "Complete layout did not apply");
        h.assertTrue(
                !initial.equals(first.plot) && first.plot.facing().getAxis() == Direction.Axis.X,
                "Old orientation survived the move");
        h.assertTrue(
                first.plot.facing() == second.plot.facing()
                        && first.plot.head().distSqr(second.plot.head()) == 9,
                "Spouses were not placed side by side");
        h.assertTrue(
                reserved.pending
                        && !reserved.buried
                        && level.getBlockState(reserved.plot.head()).isAir()
                        && reserved.plot.facing().getAxis() == Direction.Axis.X,
                "Reservation became a block");
        h.assertTrue(
                level.getBlockEntity(first.plot.head()) instanceof GravestoneEntity stone
                        && a.getUUID().equals(stone.person())
                        && stone.epitaph().getString().endsWith(a.getUUID().toString())
                        && level.getBlockState(first.plot.head()).getValue(GravestoneBlock.STYLE)
                                == 4
                        && level.getBlockState(first.plot.foot()).getValue(GraveBedBlock.CARE) == 2,
                "Personal marker lost its inscription, style or candle");
        h.assertTrue(
                level.getBlockState(second.plot.head()).getValue(GravestoneBlock.STYLE) == 0,
                "A layout change also restyled the stones");
        var snapshot = Village.load(s.v.save()).parish;
        h.assertTrue(
                settings.equals(snapshot.settings(s.home))
                        && snapshot.entries.get(a.getUUID()).personalStyle
                        && snapshot.entries.get(a.getUUID()).candle == day
                        && snapshot.entries.get(c.getUUID()).pending,
                "Plan or personal style lost on save");
        var location = second.plot;
        h.assertTrue(
                editor.apply(level, s.home, editor.plan(level, s.home, settings), true),
                "Model refresh failed");
        h.assertTrue(
                location.equals(second.plot)
                        && level.getBlockState(location.head()).getValue(GravestoneBlock.STYLE) == 3
                        && level.getBlockState(first.plot.head()).getValue(GravestoneBlock.STYLE)
                                == 4,
                "Mix ignored its model filter or personal override");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void crowdedOrStaleProposalDoesNotPartiallyMoveGraves(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var parish = s.v.parish;
        var editor = new GraveRenovation(parish);
        var day = Calendar.day(level);
        var first = s.person(Profession.UNEMPLOYED, true);
        var other = s.person(Profession.UNEMPLOYED, false);
        for (var p : List.of(first, other)) {
            s.v.historyFamily.deceased(level, p, day, List.of());
            parish.reserve(level, p, Component.literal("test"), Set.of(), day - 1);
        }
        parish.tick(level);
        var a = parish.graveOf(first.getUUID());
        var b = parish.graveOf(other.getUUID());
        var stone = level.getBlockEntity(a);
        var second = level.getBlockEntity(b);
        var small = GraveSettings.standard(2, 1, 1);
        var proposal = editor.plan(level, s.home, small);
        h.assertTrue(
                !proposal.fits() && !editor.apply(level, s.home, proposal, false),
                "Only some graves were moved");
        var mark = h.absolutePos(new BlockPos(2, 2, 3));
        var mark2 = h.absolutePos(new BlockPos(2, 2, 9));
        var protectedStone = h.absolutePos(new BlockPos(11, 2, 11));
        level.setBlockAndUpdate(protectedStone, ModBlocks.GRAVESTONE.get().defaultBlockState());
        var old = level.getBlockEntity(protectedStone);
        s.home.stallSpots.addAll(List.of(mark, mark2));
        var marked = GraveSettings.standard(4, 12, 1);
        var good = editor.plan(level, s.home, marked);
        h.assertTrue(
                good.fits() && good.protectedStones().size() == 1,
                "Unlinked stone missing from preview");
        level.setBlockAndUpdate(mark2, Blocks.OAK_LOG.defaultBlockState());
        h.assertTrue(
                !editor.apply(level, s.home, good, false),
                "Obsolete approval allowed replacing a tree");
        var failed = editor.plan(level, s.home, marked);
        h.assertTrue(
                !failed.fits()
                        && failed.grid().blocked().stream()
                                .anyMatch(x -> x.plot().head().equals(mark2)),
                "No visible blocked mark");
        h.assertTrue(
                level.getBlockEntity(a) == stone
                        && level.getBlockEntity(b) == second
                        && level.getBlockEntity(protectedStone) == old
                        && level.getBlockState(mark2).is(Blocks.OAK_LOG),
                "Rejected transfer changed the source or a decoration");
        level.removeBlock(mark2, false);
        h.assertTrue(
                editor.apply(level, s.home, editor.plan(level, s.home, marked), false),
                "Valid marked plan failed");
        h.assertTrue(
                level.getBlockEntity(protectedStone) == old
                        && level.getBlockState(mark).is(ModBlocks.GRAVESTONE.get())
                        && level.getBlockState(mark2).is(ModBlocks.GRAVESTONE.get()),
                "Protected stone changed or player marks were ignored");
        var debug = VillageDebugData.snapshot(level, s.v, VillageDebugData.GRAVES);
        h.assertTrue(
                debug.getList("sites", net.minecraft.nbt.Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .contains("yard"),
                "Missing debug projection");
        var broken = parish.entries.get(first.getUUID()).plot;
        level.setBlockAndUpdate(broken.foot(), Blocks.OAK_LOG.defaultBlockState());
        s.home.stallSpots.clear();
        var damaged = editor.plan(level, s.home, GraveSettings.DEFAULT);
        h.assertTrue(
                damaged.damaged() && !editor.apply(level, s.home, damaged, false),
                "Missing bed did not stop a batch");
        h.assertTrue(
                parish.relocate(level, s.home, first.getUUID())
                        && level.getBlockState(broken.foot()).is(Blocks.OAK_LOG),
                "An individual repair failed or destroyed landscaping");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void biographyUsesAllowedStylesAndAnExistingSpousesModel(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var priest = s.person(Profession.PRIEST, false);
        var spouse = s.person(Profession.UNEMPLOYED, true);
        var settings = new GraveSettings(1, 12, 0, 1, 2, 2, true, false, 2, GraveSettings.ALL);
        h.assertTrue(
                settings.equals(GraveSettings.decode(settings.packet(), false))
                        && GraveSettings.decode(
                                        new GraveSettings(1, 12, 0, 1, 2, 2, true, false, 2, 0)
                                                .packet(),
                                        false)
                                == null,
                "Invalid settings accepted or valid options lost");
        priest.marry(spouse);
        var parish = s.v.parish;
        long day = Calendar.day(level);
        parish.commit(level, s.home, settings);
        for (var p : List.of(priest, spouse)) {
            s.v.historyFamily.deceased(level, p, day, List.of());
            parish.reserve(level, p, Component.literal("test"), Set.of(), day - 1);
        }
        parish.tick(level);
        for (var p : List.of(priest, spouse)) {
            var head = parish.graveOf(p.getUUID());
            h.assertTrue(
                    head != null && level.getBlockState(head).getValue(GravestoneBlock.STYLE) == 2,
                    "Biographical design did not honour profession or spouse");
        }
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void twoOccupiedMarksCanSwapWithoutAnEmptyThirdPlot(GameTestHelper h) {
        var s = garden(h);
        var level = h.getLevel();
        var parish = s.v.parish;
        var editor = new GraveRenovation(parish);
        var settings = new GraveSettings(4, 2, 0, 1, 1, 2, false, false, 0, GraveSettings.ALL);
        var a = h.absolutePos(new BlockPos(4, 2, 3));
        var b = h.absolutePos(new BlockPos(4, 2, 9));
        s.home.stallSpots.addAll(List.of(a, b));
        parish.commit(level, s.home, settings);
        var first = s.person(Profession.UNEMPLOYED, false);
        var second = s.person(Profession.UNEMPLOYED, true);
        long day = Calendar.day(level);
        for (var p : List.of(first, second)) {
            s.v.historyFamily.deceased(level, p, day, List.of());
            parish.reserve(level, p, Component.literal("swap " + p.getUUID()), Set.of(), day - 1);
        }
        parish.tick(level);
        h.assertTrue(
                a.equals(parish.graveOf(first.getUUID()))
                        && b.equals(parish.graveOf(second.getUUID())),
                "Lost mark order");
        h.assertTrue(
                parish.restyle(level, first.getUUID(), 0)
                        && parish.entries.get(first.getUUID()).personalStyle,
                "Could not protect a retained model from an older save");
        java.util.Collections.reverse(s.home.stallSpots);
        var preview = editor.plan(level, s.home, settings);
        h.assertTrue(
                preview.fits()
                        && preview.capacity() == 2
                        && editor.apply(level, s.home, preview, false),
                "An old marker blocked its replacement");
        h.assertTrue(
                level.getBlockEntity(a) instanceof GravestoneEntity newA
                        && level.getBlockEntity(b) instanceof GravestoneEntity newB
                        && second.getUUID().equals(newA.person())
                        && first.getUUID().equals(newB.person())
                        && newA.epitaph().getString().endsWith(second.getUUID().toString())
                        && newB.epitaph().getString().endsWith(first.getUUID().toString()),
                "A swap lost a marker or copied the wrong inscription");
        h.assertTrue(
                parish.unlockStyle(level, first.getUUID())
                        && !parish.entries.get(first.getUUID()).personalStyle,
                "Protection could not be removed");
        s.finish();
    }

    @GameTest(template = "service_test", batch = "parish")
    public static void strictGapAndAisleNeverShrinkToReachTheRequestedCount(GameTestHelper h) {
        var s = garden(h);
        var settings = new GraveSettings(1, 64, 0, 3, 4, 0, false, false, 0, GraveSettings.ALL);
        var plots = GravePlan.grid(h.getLevel(), s.home, List.of(), settings, Set.of()).free();
        h.assertTrue(plots.size() == 6, "The plan silently reduced the requested gap or aisle");
        for (var p : plots)
            for (var q : plots)
                if (p != q) {
                    if (p.facing() == q.facing())
                        h.assertTrue(
                                Math.abs(p.head().getX() - q.head().getX()) >= 4, "Lost a gap");
                    else
                        h.assertTrue(
                                Math.abs(p.foot().getZ() - q.foot().getZ()) == 5,
                                "Wrong aisle width");
                }
        s.finish();
    }
}
