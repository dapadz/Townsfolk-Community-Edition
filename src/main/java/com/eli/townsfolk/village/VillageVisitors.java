package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.trade.PackAnimalGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;

/** Schedules visiting travellers and caravans and equips their escorts and pack animals. */
final class VillageVisitors {
    private final VillageManager manager;
    private final ServerLevel level;

    VillageVisitors(VillageManager manager, ServerLevel level) {
        this.manager = manager;
        this.level = level;
    }

    private static final EntityType<?>[] CARAVAN_STOCK =
            new EntityType<?>[] {
                EntityType.WOLF,
                EntityType.CAT,
                EntityType.PARROT,
                EntityType.HORSE,
                EntityType.DONKEY,
                EntityType.MULE,
                EntityType.LLAMA,
                EntityType.COW,
                EntityType.SHEEP,
                EntityType.PIG,
                EntityType.RABBIT,
                EntityType.GOAT,
                EntityType.CHICKEN
            };

    private boolean anyoneWatching(Village village) {
        if (!LoadedChunks.contains(this.level, village.townHallFrame)) {
            return false;
        }

        double distance = 25600.0;

        for (ServerPlayer player : this.level.players()) {
            if (!player.isSpectator()
                    && player.blockPosition().distSqr(village.center()) <= distance) {
                return true;
            }
        }

        return false;
    }

    private double appeal(Village village) {
        double offset =
                0.06
                        + village.averageHappiness() / 600.0
                        + Math.min(0.12, village.buildings.size() / 250.0);
        if (village.hasVenue()) {
            offset *= 1.25;
        }

        if (village.countProfession(Profession.BARD) > 0) {
            offset *= 1.3;
        }

        offset *= village.welcomeFactor();
        return Math.min(0.45, offset);
    }

    void tryVisitor(Village village, long time) {
        if (village.townHall() != null && this.anyoneWatching(village)) {
            int count = (int) Math.floorMod(this.level.getDayTime(), 24000L);
            if (count < 11000) {
                if (time - village.lastVisitor >= 1500L) {
                    village.lastVisitor = time;
                    int size =
                            village.entities(
                                            this.level,
                                            TownsfolkEntity.class,
                                            resident ->
                                                    resident.getProfession() == Profession.VISITOR)
                                    .size();
                    if (size < 2 + village.residents().size() / 6) {
                        if (!(this.level.getRandom().nextDouble() > this.appeal(village))) {
                            if (this.level.getRandom().nextFloat() < 0.12F) {
                                this.foreignExplorer(village);
                            } else {
                                BlockPos pos = manager.edgeSpot(village);
                                int amount = 1 + this.level.getRandom().nextInt(3);
                                var names = new ArrayList<String>();

                                for (int index = 0; index < amount; index++) {
                                    TownsfolkEntity currentResident =
                                            this.spawnTraveller(
                                                    village,
                                                    pos,
                                                    12000 + this.level.getRandom().nextInt(8000),
                                                    null);
                                    if (currentResident != null) {
                                        names.add(currentResident.getFolkName());
                                    }
                                }

                                if (!names.isEmpty()) {
                                    var message = listed(names);
                                    manager.announce(
                                            village,
                                            manager.oneOf(
                                                    Text.t(
                                                            "text.townsfolk.visitors.arrival",
                                                            message),
                                                    Text.t(
                                                            "text.townsfolk.visitors.tired",
                                                            message),
                                                    Text.t(
                                                            "text.townsfolk.villagemanager.travellers_at_the_gate_s_eight_emeralds_wo.606216",
                                                            message),
                                                    Text.t(
                                                            "text.townsfolk.visitors.night",
                                                            message),
                                                    Text.t(
                                                            "text.townsfolk.villagemanager.the_road_has_brought_us_s_make_them_welcom.06b78a",
                                                            message)));
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private @Nullable TownsfolkEntity spawnTraveller(
            Village village, @Nullable BlockPos pos, int count, @Nullable UUID id) {
        Vec3 arrival =
                VillageArrivals.arrive(this.level, village, pos, ModEntities.TOWNSFOLK.get());
        TownsfolkEntity resident = manager.addTownsfolk(arrival, Profession.VISITOR);
        if (resident == null) {
            return null;
        }

        resident.setVisitTarget(village.id, count);
        resident.setCaravanId(id);
        resident.credit((5 + this.level.getRandom().nextInt(8)) * 100);
        return resident;
    }

    private void armCaravanGuard(TownsfolkEntity resident) {
        resident.setCaravanGuard(true);
        resident.setCostume(98);
        resident.setWorkStatus(Text.t("text.townsfolk.villagemanager.caravan_guard.7598bf"));
        RandomSource random = this.level.getRandom();
        equipPermanently(
                resident,
                EquipmentSlot.MAINHAND,
                new ItemStack(random.nextFloat() < 0.25F ? Items.IRON_AXE : Items.IRON_SWORD));
        equipPermanently(resident, EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        equipPermanently(
                resident,
                EquipmentSlot.CHEST,
                new ItemStack(
                        random.nextFloat() < 0.5F
                                ? Items.IRON_CHESTPLATE
                                : Items.LEATHER_CHESTPLATE));
        if (random.nextFloat() < 0.5F) {
            equipPermanently(resident, EquipmentSlot.LEGS, new ItemStack(Items.LEATHER_LEGGINGS));
            equipPermanently(resident, EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        }

        resident.setHealth(resident.getMaxHealth());
        resident.refreshGoals();
    }

    private static void equipPermanently(
            TownsfolkEntity resident, EquipmentSlot slot, ItemStack stack) {
        resident.setItemSlot(slot, stack);
        resident.setDropChance(slot, 0.0F);
    }

    private void foreignExplorer(Village village) {
        var text = this.otherVillageName(village);
        TownsfolkEntity resident =
                this.spawnTraveller(
                        village,
                        manager.edgeSpot(village),
                        14000 + this.level.getRandom().nextInt(10000),
                        null);
        if (resident != null) {
            resident.setExplorerFrom(text);
            resident.setCostume(99);
            resident.setWorkStatus(
                    Text.t("text.townsfolk.villagemanager.explorer_from_s.4c4f8d", text));
            resident.credit((10 + this.level.getRandom().nextInt(15)) * 100);
            manager.announce(
                    village,
                    Text.t(
                            "text.townsfolk.villagemanager.s_an_explorer_from_s_has_wandered_in_full.c945a9",
                            resident.getFolkName(),
                            text));
        }
    }

    private String otherVillageName(Village village) {
        var knownNames = new ArrayList<String>();

        for (Village town : manager.villages()) {
            if (town != village && !town.name.isEmpty()) {
                knownNames.add(town.name);
            }
        }

        RandomSource random = this.level.getRandom();
        if (!knownNames.isEmpty() && random.nextFloat() < 0.6F) {
            return knownNames.get(random.nextInt(knownNames.size()));
        }

        String[] texts =
                new String[] {
                    "Ash", "Bram", "Cold", "Dun", "Elm", "Fal", "Glen", "Hart", "Ivy", "Kings",
                    "Lark", "Mill", "North", "Oak", "Pen", "Red", "Stone", "Thorn", "West", "Wyn"
                };
        String[] texts2 =
                new String[] {
                    "ford", "wick", "bury", "ham", "stead", "moor", "dale", "haven", "field",
                    "mere", "cross", "wold"
                };

        for (int index = 0; index < 6; index++) {
            var text = texts[random.nextInt(texts.length)] + texts2[random.nextInt(texts2.length)];
            if (!text.equals(village.name)) {
                return text;
            }
        }

        return "Highmoor";
    }

    private static Component listed(List<String> names) {
        return Text.list(names.stream().map(Component::literal).toList());
    }

    void tryCaravan(Village village, long time) {
        if (village.townHall() != null && this.anyoneWatching(village)) {
            int count = (int) Math.floorMod(this.level.getDayTime(), 24000L);
            if (count < 6000 || count >= 23000) {
                long timestamp =
                        Calendar.festivalOn(Calendar.day(this.level)) == null
                                        && Calendar.festivalOn(Calendar.day(this.level) + 1L)
                                                == null
                                ? 20000L
                                : 8000L;
                if (time - village.lastMerchant >= timestamp) {
                    int size =
                            village.entities(
                                            this.level,
                                            TownsfolkEntity.class,
                                            resident ->
                                                    resident.getProfession() == Profession.MERCHANT)
                                    .size();
                    if (size <= 0) {
                        long day = Calendar.day(this.level);
                        boolean enabled =
                                Calendar.festivalOn(day) != null
                                        || Calendar.festivalOn(day + 1L) != null;
                        double distance =
                                Math.min(
                                        0.95,
                                        (0.2 + this.appeal(village))
                                                * (enabled ? 3.0 : 1.0)
                                                * village.welcomeFactor());
                        if (!(this.level.getRandom().nextDouble() > distance / 12.0)) {
                            village.lastMerchant = time;
                            RandomSource random = this.level.getRandom();
                            BlockPos pos = manager.edgeSpot(village);
                            int amount = 18000 + random.nextInt(18000);
                            Vec3 arrival =
                                    VillageArrivals.arrive(
                                            this.level, village, pos, ModEntities.TOWNSFOLK.get());
                            TownsfolkEntity currentResident =
                                    manager.addTownsfolk(arrival, Profession.MERCHANT);
                            if (currentResident != null) {
                                currentResident.setVisitTarget(village.id, amount);
                                currentResident.setCaravanId(currentResident.getUUID());
                                currentResident.credit((24 + random.nextInt(48)) * 100);
                                var names = new ArrayList<String>();
                                int amount2 = 1 + random.nextInt(3);

                                for (int index = 0; index < amount2; index++) {
                                    TownsfolkEntity resident2 =
                                            this.spawnTraveller(
                                                    village,
                                                    pos,
                                                    amount,
                                                    currentResident.getUUID());
                                    if (resident2 != null) {
                                        names.add(resident2.getFolkName());
                                    }
                                }

                                int quantity =
                                        random.nextFloat() < 0.25F ? 0 : 1 + random.nextInt(2);

                                for (int index2 = 0; index2 < quantity; index2++) {
                                    TownsfolkEntity resident3 =
                                            this.spawnTraveller(
                                                    village,
                                                    pos,
                                                    amount,
                                                    currentResident.getUUID());
                                    if (resident3 != null) {
                                        this.armCaravanGuard(resident3);
                                        names.add(resident3.getFolkName());
                                    }
                                }

                                float roll = random.nextFloat();
                                EntityType<? extends AbstractHorse> type =
                                        roll < 0.45F
                                                ? EntityType.DONKEY
                                                : (roll < 0.85F
                                                        ? EntityType.LLAMA
                                                        : EntityType.CAMEL);
                                int count2 =
                                        type == EntityType.CAMEL
                                                ? 1 + random.nextInt(2)
                                                : 1 + random.nextInt(3);
                                int total = 0;

                                for (int index3 = 0; index3 < count2; index3++) {
                                    AbstractHorse horse = type.create(this.level);
                                    if (horse != null) {
                                        Vec3 spot =
                                                VillageArrivals.arrive(
                                                        this.level, village, pos, horse.getType());
                                        if (spot == null) continue;
                                        horse.moveTo(spot, random.nextFloat() * 360.0F, 0.0F);
                                        horse.finalizeSpawn(
                                                this.level,
                                                this.level.getCurrentDifficultyAt(
                                                        horse.blockPosition()),
                                                MobSpawnType.EVENT,
                                                null);
                                        horse.setTamed(true);
                                        horse.setOwnerUUID(currentResident.getUUID());
                                        horse.setPersistenceRequired();
                                        horse.addTag("townsfolk_caravan");
                                        if (horse
                                                instanceof
                                                AbstractChestedHorse abstractChestedHorse) {
                                            abstractChestedHorse.setChest(true);
                                        }

                                        if (horse instanceof Llama llama) {
                                            DyeColor dyeColor =
                                                    DyeColor.values()[
                                                            random.nextInt(
                                                                    DyeColor.values().length)];
                                            Item item =
                                                    BuiltInRegistries.ITEM.get(
                                                            ResourceLocation.withDefaultNamespace(
                                                                    dyeColor.getName()
                                                                            + "_carpet"));
                                            llama.setBodyArmorItem(new ItemStack(item));
                                        }

                                        if (!this.level.addFreshEntity(horse)) continue;
                                        currentResident.getPackAnimals().add(horse.getUUID());
                                        PackAnimalGoal.attach(horse, currentResident.getUUID());
                                        total++;
                                    }
                                }

                                int count3 =
                                        this.caravanStock(village, currentResident, pos, random);
                                Component animals =
                                        total > 0
                                                ? Text.t(
                                                        "text.townsfolk.caravan.pack_animals",
                                                        total,
                                                        type.getDescription())
                                                : Component.empty();
                                Component stock =
                                        count3 > 0
                                                ? Text.t("text.townsfolk.caravan.stock", count3)
                                                : Component.empty();
                                Component travellers =
                                        !names.isEmpty()
                                                ? Text.t(
                                                        "text.townsfolk.caravan.travellers",
                                                        listed(names))
                                                : Component.empty();
                                manager.announce(
                                        village,
                                        Text.t(
                                                "text.townsfolk.caravan.arrival",
                                                currentResident.getFolkName(),
                                                animals,
                                                stock,
                                                travellers));
                            }
                        }
                    }
                }
            }
        }
    }

    private int caravanStock(
            Village village,
            TownsfolkEntity resident,
            @Nullable BlockPos pos,
            RandomSource random) {
        if (random.nextFloat() > 0.65F) {
            return 0;
        }

        int amount = 1 + random.nextInt(3);
        int total = 0;

        for (int index = 0; index < amount; index++) {
            EntityType<?> type = CARAVAN_STOCK[random.nextInt(CARAVAN_STOCK.length)];
            if (type.create(this.level) instanceof Mob mob) {
                Vec3 spot = VillageArrivals.arrive(this.level, village, pos, mob.getType());
                if (spot == null) continue;
                mob.moveTo(spot, random.nextFloat() * 360.0F, 0.0F);
                EventHooks.finalizeMobSpawn(
                        mob,
                        this.level,
                        this.level.getCurrentDifficultyAt(mob.blockPosition()),
                        MobSpawnType.EVENT,
                        null);
                if (mob.isBaby() && mob instanceof AgeableMob ageableMob) {
                    ageableMob.setAge(0);
                }

                if (mob instanceof TamableAnimal tamableAnimal) {
                    tamableAnimal.setTame(true, false);
                    tamableAnimal.setOwnerUUID(resident.getUUID());
                } else if (mob instanceof AbstractHorse horse) {
                    horse.setTamed(true);
                    horse.setOwnerUUID(resident.getUUID());
                }

                mob.setPersistenceRequired();
                mob.addTag("townsfolk_caravan_stock");
                mob.getPersistentData().putUUID(Husbandry.VENDOR, resident.getUUID());
                if (!this.level.addFreshEntity(mob)) continue;
                resident.getPackAnimals().add(mob.getUUID());
                if (mob instanceof AbstractHorse horse2) {
                    PackAnimalGoal.attach(horse2, resident.getUUID());
                }

                total++;
            }
        }

        return total;
    }
}
