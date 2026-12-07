package com.eli.townsfolk.gametest.profession;

import static com.eli.townsfolk.gametest.profession.Fixture.TEMPLATE;
import static com.eli.townsfolk.gametest.profession.Fixture.fixture;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.logistics.CarrierCart;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ServiceExpeditions;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Checks expeditions, carrier routines and the return of horses, carts and cargo. */
@GameTestHolder("townsfolk")
@PrefixGameTestTemplate(false)
public final class CarrierGameTests {
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void expeditionReturnsOnceAfterReload(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.TOWN_HALL);
        TownsfolkEntity hunter = f.folk(Profession.HUNTER, 4, 2, 4);
        hunter.services.supplies.addItem(new ItemStack(Items.BREAD, 3));
        hunter.services.supplies.addItem(new ItemStack(Items.ARROW, 4));
        hunter.services.supplies.addItem(new ItemStack(Items.BOW));
        hunter.services.supplies.addItem(new ItemStack(Items.IRON_SWORD));
        UUID id = hunter.getUUID();
        h.assertTrue(
                ServiceExpeditions.depart(f.level, f.village, hunter, null),
                "Hunter failed to depart");
        CompoundTag saved = f.village.save();
        Village restored = Village.load(saved);
        f.village.expeditions.clear();
        f.village.expeditions.addAll(restored.expeditions);
        f.village.expeditions.getFirst().putLong("due", 0);
        h.runAfterDelay(
                3,
                () -> {
                    ServiceExpeditions.tick(f.level, f.village);
                    TownsfolkEntity returned = (TownsfolkEntity) f.level.getEntity(id);
                    h.assertTrue(returned != null, "Expedition did not restore its resident");
                    int meat = returned.services.cargo.countItem(Items.BEEF);
                    h.assertTrue(meat >= 6 && meat <= 12, "Unexpected hunting loot");
                    h.assertTrue(
                            returned.services.supplies.countItem(Items.ARROW) == 0,
                            "Arrows not consumed");
                    ServiceExpeditions.tick(f.level, f.village);
                    h.assertTrue(
                            f.village.expeditions.isEmpty()
                                    && returned.services.cargo.countItem(Items.BEEF) == meat,
                            "Expedition duplicated its result");
                    returned.discard();
                    f.cleanup();
                    h.succeed();
                });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void carrierReturnsWithTheSameHorse(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.STABLE);
        TownsfolkEntity carrier = f.folk(Profession.CARRIER, 4, 2, 4);
        var horse = EntityType.HORSE.create(f.level);
        horse.setTamed(true);
        horse.setOwnerUUID(carrier.getUUID());
        horse.moveTo(carrier.getX() + 1, carrier.getY(), carrier.getZ(), 0, 0);
        f.level.addFreshEntity(horse);
        horse.equipSaddle(new ItemStack(Items.SADDLE), net.minecraft.sounds.SoundSource.NEUTRAL);
        carrier.services.supplies.addItem(new ItemStack(Items.BREAD, 3));
        carrier.services.cargo.addItem(new ItemStack(Items.WHEAT, 16));
        UUID rider = carrier.getUUID(), mount = horse.getUUID();
        h.assertTrue(
                ServiceExpeditions.depart(f.level, f.village, carrier, horse),
                "Carrier failed to depart");
        CompoundTag journey = f.village.expeditions.getFirst().copy();
        journey.putLong("due", 0);
        f.village.expeditions.clear();
        f.village.expeditions.add(journey);
        h.runAfterDelay(
                3,
                () -> {
                    ServiceExpeditions.tick(f.level, f.village);
                    TownsfolkEntity returned = (TownsfolkEntity) f.level.getEntity(rider);
                    h.assertTrue(
                            returned != null && mount.equals(returned.getMountId()),
                            "Mount identity lost: returned="
                                    + returned
                                    + ", mount="
                                    + (returned == null ? "none" : returned.getMountId())
                                    + ", journeys="
                                    + f.village.expeditions.size()
                                    + ", hall="
                                    + f.village.townHall());
                    h.assertTrue(f.level.getEntity(mount) != null, "Horse was lost");
                    int goods = WorkSupplies.count(returned.services.cargo, t -> !t.isEmpty());
                    ServiceExpeditions.tick(f.level, f.village);
                    h.assertTrue(
                            f.village.expeditions.isEmpty()
                                    && goods
                                            == WorkSupplies.count(
                                                    returned.services.cargo, t -> !t.isEmpty()),
                            "Cargo awarded twice");
                    f.level.getEntity(mount).discard();
                    returned.discard();
                    f.cleanup();
                    h.succeed();
                });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 130)
    public static void carrierAndJailerSurviveRoutineEntityTicks(GameTestHelper h) {
        Fixture f = fixture(h, BuildingType.STABLE);
        TownsfolkEntity carrier = f.folk(Profession.CARRIER, 4, 2, 4),
                jailer = f.folk(Profession.JAILER, 6, 2, 4),
                prisoner = f.folk(Profession.MILLER, 7, 2, 4);
        var horse = EntityType.HORSE.create(f.level);
        horse.setTamed(true);
        horse.setOwnerUUID(carrier.getUUID());
        horse.setNoAi(true);
        horse.moveTo(carrier.getX(), carrier.getY(), carrier.getZ(), 0, 0);
        f.level.addFreshEntity(horse);
        horse.equipSaddle(new ItemStack(Items.SADDLE), net.minecraft.sounds.SoundSource.NEUTRAL);
        carrier.setMountId(horse.getUUID());
        carrier.startRiding(horse, true);
        prisoner.setArrestingGuard(jailer.getUUID());
        h.runAfterDelay(
                105,
                () -> {
                    h.assertTrue(
                            horse.getUUID().equals(carrier.getMountId())
                                    && carrier.getVehicle() == horse,
                            "Routine tick detached carrier from horse");
                    h.assertTrue(
                            jailer.getUUID().equals(prisoner.getArrestingGuard()),
                            "Routine tick rejected jailer escort");
                    horse.discard();
                    f.cleanup();
                    h.succeed();
                });
    }

    @GameTest(template = TEMPLATE)
    public static void farmCharmCartHitchesToVillageHorse(GameTestHelper h) {
        var type =
                BuiltInRegistries.ENTITY_TYPE
                        .getOptional(ResourceLocation.parse("farm_and_charm:cart"))
                        .orElse(null);
        if (type == null) {
            h.assertTrue(
                    !net.neoforged.fml.ModList.get().isLoaded("farm_and_charm"),
                    "Cart registry id changed");
            h.succeed();
            return;
        }
        Fixture f = fixture(h, BuildingType.STABLE);
        var horse = EntityType.HORSE.create(f.level);
        var cart = type.create(f.level);
        horse.moveTo(f.at(5, 2, 5), 0, 0);
        cart.moveTo(f.at(5, 2, 7), 0, 0);
        f.level.addFreshEntity(horse);
        f.level.addFreshEntity(cart);
        h.assertTrue(
                CarrierCart.find(f.level, f.building, horse) == cart
                        && CarrierCart.hitch(cart, horse, true),
                "Empty supply cart was not hitched");
        h.assertTrue(
                CarrierCart.find(f.level, f.building, horse) == null
                        && CarrierCart.hitch(cart, horse, false),
                "Cart could be claimed twice or could not unhitch");
        TownsfolkEntity rider = f.folk(Profession.CARRIER, 4, 2, 4);
        horse.setTamed(true);
        horse.setOwnerUUID(rider.getUUID());
        rider.services.supplies.addItem(new ItemStack(Items.BREAD, 3));
        rider.services.cargo.addItem(new ItemStack(Items.DIAMOND, 4));
        var horseId = horse.getUUID();
        var cartId = cart.getUUID();
        var riderId = rider.getUUID();
        h.assertTrue(
                CarrierCart.hitch(cart, horse, true)
                        && ServiceExpeditions.depart(f.level, f.village, rider, horse, cart),
                "Cart trip could not start");
        var journey = f.village.expeditions.getFirst().copy();
        h.assertTrue(
                journey.contains("cart") && journey.getInt("quantity") == 32 && cart.isRemoved(),
                "Cart did not travel with the shipment");
        journey.putLong("due", 0);
        f.village.expeditions.clear();
        f.village.expeditions.add(journey);
        h.runAfterDelay(
                3,
                () -> {
                    ServiceExpeditions.tick(f.level, f.village);
                    ServiceExpeditions.tick(f.level, f.village);
                    var returned = (TownsfolkEntity) f.level.getEntity(riderId);
                    h.assertTrue(
                            f.village.expeditions.isEmpty()
                                    && f.level.getEntity(cartId) != null
                                    && f.level.getEntity(horseId) != null
                                    && returned != null
                                    && WorkSupplies.count(
                                                    returned.services.cargo, s -> !s.isEmpty())
                                            == 32,
                            "Lost cart, horse or trade cargo after reload");
                    f.level.getEntity(cartId).discard();
                    f.level.getEntity(horseId).discard();
                    f.cleanup();
                    h.succeed();
                });
    }
}
