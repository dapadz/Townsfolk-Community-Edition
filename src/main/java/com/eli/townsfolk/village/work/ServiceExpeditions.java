package com.eli.townsfolk.village.work;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageArrivals;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.logistics.CarrierCart;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Coordinates off-site work and supplies for service professions. */
public final class ServiceExpeditions {
    private ServiceExpeditions() {}

    public static boolean depart(
            ServerLevel level, Village village, TownsfolkEntity folk, AbstractHorse horse) {
        return depart(level, village, folk, horse, null);
    }

    public static boolean depart(
            ServerLevel level,
            Village village,
            TownsfolkEntity folk,
            AbstractHorse horse,
            Entity cart) {
        boolean carrier = folk.getProfession() == Profession.CARRIER;
        if (!folk.isAlive() || folk.isRemoved() || (carrier && (horse == null || !horse.isAlive())))
            return false;
        if (village.expeditions.stream()
                .anyMatch(t -> t.hasUUID("id") && t.getUUID("id").equals(folk.getUUID())))
            return false;
        if (WorkSupplies.count(folk.services.supplies, TradeTables::isEdible) < 3) return false;
        if (!carrier && WorkSupplies.count(folk.services.supplies, s -> s.is(Items.ARROW)) < 4)
            return false;
        if (carrier && (folk.services.cargo.isEmpty() || !folk.services.parcels.isEmpty()))
            return false;
        CompoundTag wagon = carrier && cart != null ? CarrierCart.pack(cart, horse) : null;
        CompoundTag horseTag = new CompoundTag();
        if (horse != null) {
            folk.stopRiding();
            if (!horse.save(horseTag)) return false;
        }
        WorkSupplies.consume(
                folk.services.supplies, List.of(new WorkSupplies.Input(TradeTables::isEdible, 3)));
        if (!carrier) {
            WorkSupplies.consume(
                    folk.services.supplies, List.of(WorkSupplies.Input.of(Items.ARROW, 4)));
            for (int i = 0; i < folk.services.supplies.getContainerSize(); i++) {
                ItemStack tool = folk.services.supplies.getItem(i);
                if (tool.isDamageableItem()) {
                    tool.setDamageValue(tool.getDamageValue() + 1);
                    if (tool.getDamageValue() >= tool.getMaxDamage()) tool.shrink(1);
                }
            }
        }
        CompoundTag entity = new CompoundTag();
        if (!folk.save(entity)) return false;
        CompoundTag journey = new CompoundTag();
        journey.putString("type", carrier ? "trade" : "hunt");
        journey.putUUID("id", folk.getUUID());
        journey.putString("name", folk.getFullName());
        journey.put("entity", entity);
        journey.putLong("due", Calendar.day(level) + (carrier ? 2 : 1));
        if (horse != null) journey.put("horse", horseTag);
        if (wagon != null) journey.put("cart", wagon);
        // Precompute the result once. Reloading a pending journey never rerolls or repeats a trade.
        if (carrier) {
            int budget = 0;
            for (int i = 0; i < folk.services.cargo.getContainerSize(); i++) {
                ItemStack cargo = folk.services.cargo.getItem(i);
                if (!cargo.isEmpty()) budget += Economy.worth(cargo) * cargo.getCount() * 135 / 100;
            }
            Item[] imports = {
                Items.WHEAT,
                Items.COAL,
                Items.IRON_INGOT,
                Items.GLASS_BOTTLE,
                Items.PAPER,
                Items.WHITE_WOOL,
                Items.ARROW
            };
            Item wanted =
                    imports[
                            Math.floorMod(
                                    folk.getUUID().hashCode() + (int) Calendar.day(level),
                                    imports.length)];
            wanted = AgriculturalDemand.importChoice(level, village, wanted);
            int unit = Economy.merchantPrice(new ItemStack(wanted), 1);
            int amount = Math.min(wagon == null ? 16 : 32, budget / Math.max(1, unit));
            journey.putString(
                    "import",
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(wanted).toString());
            journey.putInt("quantity", amount);
            journey.putInt("profit", budget - amount * unit);
        } else journey.putInt("quantity", 6 + level.random.nextInt(7));
        village.expeditions.add(journey);
        village.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t(
                        "text.townsfolk.services.departed",
                        folk.getFullName(),
                        folk.getProfession().displayName));
        if (wagon != null) cart.discard();
        folk.discard();
        if (horse != null) horse.discard();
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public static void tick(ServerLevel level, Village village) {
        if (village.townHall() == null) return;
        BlockPos at = village.townHall().outsidePos();
        if (!LoadedChunks.contains(level, at)) return;
        var iterator = village.expeditions.iterator();
        while (iterator.hasNext()) {
            CompoundTag journey = iterator.next();
            if (!journey.contains("type") || journey.getLong("due") > Calendar.day(level)) continue;
            boolean trade = journey.getString("type").equals("trade");
            if (!trade && !journey.getString("type").equals("hunt")) continue;
            // Leave all saved cargo and companions pending if the entrance is blocked.
            Entity existing = level.getEntity(journey.getUUID("id"));
            if (existing != null && existing.isRemoved()) continue;
            Vec3 spot =
                    existing == null
                            ? VillageArrivals.nearby(level, at, ModEntities.TOWNSFOLK.get(), null)
                            : existing.position();
            if (spot == null) continue;
            // Try the assigned stable first. Restoring a cart must not force distant chunks to
            // load.
            var assignment = village.farms.get(journey.getUUID("id"));
            Building stable =
                    assignment == null ? null : village.buildings.get(assignment.building());
            BlockPos arrival = trade ? CarrierCart.returnPoint(level, stable, at) : at;
            if (!CarrierCart.restore(level, journey, arrival)
                    && (arrival.equals(at) || !CarrierCart.restore(level, journey, at))) continue;
            journey.remove("cart");
            // A resident already restored from a completed return must not receive the cargo again.
            TownsfolkEntity folk =
                    existing instanceof TownsfolkEntity f ? f : restoreFolk(level, journey, spot);
            if (folk == null) continue;
            if (journey.contains("horse")) {
                Entity found = restoreHorse(level, journey.getCompound("horse"), arrival, at, spot);
                if (found == null) continue;
                if (found instanceof AbstractHorse horse) {
                    folk.setMountId(horse.getUUID());
                    RiddenGoal.attach(horse);
                }
            }
            if (existing == null) {
                folk.services.returningCargo = true;
                folk.services.cargo.clearContent();
                Item item =
                        trade
                                ? net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                                        net.minecraft.resources.ResourceLocation.parse(
                                                journey.getString("import")))
                                : Items.BEEF;
                ItemStack goods = new ItemStack(item, journey.getInt("quantity"));
                // Restored goods stay with the entity until it can deliver them normally.
                com.eli.townsfolk.component.ModComponents.mark(goods);
                folk.services.cargo.addItem(goods);
                folk.earn(journey.getInt("profit"));
                folk.setLastExpeditionDay(Calendar.day(level));
                folk.feed(10);
                folk.addXp(30);
                if (!level.addFreshEntity(folk)) continue;
            }
            iterator.remove();
            village.record(
                    Calendar.day(level),
                    VillageEvent.Kind.NOTE,
                    Text.t("text.townsfolk.services.returned", folk.getFullName()));
        }
    }

    private static TownsfolkEntity restoreFolk(ServerLevel level, CompoundTag journey, Vec3 spot) {
        Entity entity =
                EntityType.loadEntityRecursive(
                        journey.getCompound("entity"),
                        level,
                        e -> {
                            e.moveTo(spot, 0, 0);
                            return e;
                        });
        return entity instanceof TownsfolkEntity folk ? folk : null;
    }

    private static Entity restoreHorse(
            ServerLevel level,
            CompoundTag horseTag,
            BlockPos arrival,
            BlockPos fallback,
            Vec3 rider) {
        Entity existing =
                horseTag.hasUUID("UUID") ? level.getEntity(horseTag.getUUID("UUID")) : null;
        if (existing != null) return existing;
        Entity horse = EntityType.loadEntityRecursive(horseTag, level, e -> e);
        if (horse == null) return null;
        Vec3 spot = VillageArrivals.forMount(level, arrival, horse.getType(), rider);
        if (spot == null && !arrival.equals(fallback))
            spot = VillageArrivals.forMount(level, fallback, horse.getType(), rider);
        if (spot == null) return null;
        horse.moveTo(spot, 0, 0);
        return level.addFreshEntity(horse) ? horse : null;
    }

    public static boolean recoverWithoutVillage(
            ServerLevel level, CompoundTag journey, BlockPos at) {
        Vec3 spot = VillageArrivals.belowFrame(level, at);
        if (spot == null) return false;
        BlockPos arrival = BlockPos.containing(spot.add(0, .5, 0));
        if (!CarrierCart.restore(level, journey, arrival)) return false;
        journey.remove("cart");
        TownsfolkEntity folk = restoreFolk(level, journey, spot);
        if (journey.contains("horse")
                && restoreHorse(level, journey.getCompound("horse"), arrival, arrival, spot)
                        == null) return false;
        if (folk != null && level.getEntity(folk.getUUID()) == null) {
            folk.setVillageId(null);
            if (!level.addFreshEntity(folk)) return false;
        }
        return true;
    }

    public static void deliver(TownsfolkEntity folk) {
        Village village = folk.getVillage();
        if (village == null || folk.services.cargo.isEmpty()) return;
        ServerLevel level = (ServerLevel) folk.level();
        Building shop = ProfessionBuildings.workplace(folk);
        if (shop == null) return;
        for (int i = 0; i < folk.services.cargo.getContainerSize(); i++) {
            ItemStack stack = folk.services.cargo.getItem(i);
            if (stack.isEmpty()) continue;
            ItemStack rest =
                    StorageAccess.put(
                            level,
                            shop.containers.stream()
                                    .filter(
                                            pos ->
                                                    com.eli.townsfolk.entity.ai.nav
                                                            .NavigationTargets.atInteraction(
                                                            folk, pos, null, 3))
                                    .toList(),
                            stack);
            folk.services.cargo.setItem(i, rest);
        }
        if (folk.services.cargo.isEmpty()) folk.services.returningCargo = false;
    }
}
