package com.eli.townsfolk.village.farming;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageAnnouncements;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.LivestockMarket;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/** Each marked holding owns its policy. Changing a limit never removes animals. */
public final class PenSettings {
    private PenSettings() {}

    public static boolean dairy(BuildingType type) {
        return type == BuildingType.COWSHED || type == BuildingType.GOAT_PEN;
    }

    public static boolean sells(BuildingType type) {
        return type != BuildingType.STABLE && type != BuildingType.GOAT_PEN;
    }

    public static UUID encode(
            BuildingType type,
            int limit,
            int reserve,
            boolean breed,
            boolean buy,
            boolean sell,
            boolean milk) {
        int flags = (breed ? 1 : 0) | (buy ? 2 : 0) | (sell ? 4 : 0) | (milk ? 8 : 0);
        return new UUID(type.ordinal(), (long) limit << 32 | (long) reserve << 16 | flags);
    }

    public static boolean configure(ServerLevel level, Village village, Building b, UUID values) {
        if (b == null
                || b.animalTypePending
                || !Husbandry.managed(b.type)
                || values.getMostSignificantBits() != b.type.ordinal()) return false;
        long bits = values.getLeastSignificantBits();
        int max = (int) (bits >>> 32), min = (int) (bits >>> 16) & 65535;
        if (max < 2 || max > 256 || min < 2 || min > max || (bits & 0xfff0L) != 0) return false;
        b.setAnimalLimits(max, min);
        b.breedAnimals = (bits & 1) != 0;
        b.buyAnimals = (bits & 2) != 0;
        b.sellAnimals = sells(b.type) && (bits & 4) != 0;
        b.produceMilk = dairy(b.type) && (bits & 8) != 0;
        for (var resident : List.copyOf(village.residents())) {
            var assignment = village.farms.get(resident.getUUID());
            if (assignment != null && assignment.building() == b.framePos.asLong())
                resident.refreshWorkAssignment();
        }
        return true;
    }

    public static void describe(ServerLevel level, Building b, JsonObject row) {
        describe(level, b, row, true);
    }

    static void describe(ServerLevel level, Building b, JsonObject row, boolean inspect) {
        describe(level, b, row, inspect, null);
    }

    public static void describe(
            ServerLevel level, Building b, JsonObject row, boolean inspect, Village village) {
        if (!Husbandry.managed(b.type)) return;
        row.addProperty("animalLimit", b.animalLimit);
        row.addProperty("herdTarget", LivestockMarket.target(b));
        row.addProperty(
                "liveExports",
                b.livestockExportDay == Calendar.day(level) ? b.livestockExports : 0);
        row.addProperty("animalReserve", b.animalReserve);
        row.addProperty("breedAnimals", b.breedAnimals);
        row.addProperty("buyAnimals", b.buyAnimals);
        row.addProperty("sellAnimals", b.sellAnimals);
        row.addProperty("produceMilk", b.produceMilk);
        row.addProperty("pending", b.animalTypePending);
        if (b.animalTypePending) {
            row.add("label", Text.row(Text.t("village.pen.choose")).get(0));
            return;
        }
        if (!inspect || !BuildingScanner.contentsLoaded(level, b)) return;
        var herd = Husbandry.herd(level, b);
        if (b.type == BuildingType.PET_PASTURE) {
            row.addProperty(
                    "wolves", herd.stream().filter(a -> a.getType() == EntityType.WOLF).count());
            row.addProperty(
                    "cats", herd.stream().filter(a -> a.getType() == EntityType.CAT).count());
        }
        if (village != null && b.sellAnimals && Husbandry.livestock(b.type) && sells(b.type)) {
            row.addProperty("saleReason", LivestockMarket.outlet(level, village, b, herd));
            row.addProperty("exportQuota", village.exportLevel * 2);
        }
        int housed = b.type == BuildingType.CHICKEN_COOP ? AnimalCare.housedBirds(level, b) : 0;
        int adults =
                (int) herd.stream().filter(a -> !a.isBaby()).count()
                        + (housed > 0 ? AnimalCare.housedAdults(level, b) : 0);
        row.addProperty("animals", b.herd.size() + housed);
        row.addProperty("adults", adults);
        row.addProperty("young", herd.size() + housed - adults);
        row.addProperty("away", Math.max(0, b.herd.size() - herd.size()));
        row.addProperty("fenced", AnimalCare.enclosed(level, b));
        row.addProperty("chest", !Shops.chests(level, b).isEmpty());
        if (AnimalCare.available() && b.type != BuildingType.PET_PASTURE) {
            var s = AnimalCare.status(level, b);
            row.addProperty("feeders", s.feeders());
            row.addProperty(
                    "todayFed",
                    herd.stream()
                            .filter(a -> !a.isBaby() && AnimalCare.fed(level, a, false))
                            .count());
            row.addProperty(
                    "wells",
                    b.workstations.stream()
                            .filter(
                                    p ->
                                            LoadedChunks.contains(level, p)
                                                    && PenWater.well(level.getBlockState(p))
                                                    && level.getBlockEntity(p) != null)
                            .count());
            row.addProperty("rations", s.feed());
            row.addProperty("drinkers", s.drinkers());
            row.addProperty("water", s.water());
            row.addProperty(
                    "waterProblem",
                    s.drinkers() > 0
                            && s.water() == 0
                            && PenWater.of(b).needsHelp(level.getGameTime()));
            row.addProperty("housed", s.birds());
            row.addProperty("coopEggs", s.eggs());
        }
    }

    // Only inspect a former shared pasture once all its entities are available.
    public static void migrate(ServerLevel level, Village village) {
        for (Building b : village.buildings.values()) {
            if (!b.animalTypePending || b.animalSurveyed || !ready(level, b)) continue;
            if (!b.manual() && !BuildingScanner.prepareAnimalZone(level, b)) continue;
            var kinds = EnumSet.noneOf(BuildingType.class);
            for (Animal animal :
                    level.getEntitiesOfClass(
                            Animal.class,
                            b.aabb(),
                            a ->
                                    a.isAlive()
                                            && Stock.unowned(a)
                                            && !a.getTags()
                                                    .contains(VillageManager.CARAVAN_STOCK_TAG)
                                            && b.ownsPointsAt(a.blockPosition()))) {
                for (BuildingType type : BuildingType.values()) {
                    if (Husbandry.managed(type) && Husbandry.matches(type, animal)) kinds.add(type);
                }
            }
            b.animalSurveyed = true;
            if (kinds.size() == 1) convert(level, village, b, kinds.iterator().next());
            else {
                var message = Text.t("village.pen.legacy", b.framePos.toShortString());
                village.record(Calendar.day(level), VillageEvent.Kind.NOTE, message);
                VillageAnnouncements.send(level.players(), village, message, false);
            }
            VillageSavedData.get(level).setDirty();
        }
    }

    private static boolean ready(ServerLevel level, Building b) {
        if (!BuildingScanner.contentsLoaded(level, b)) return false;
        for (var box : b.areas()) {
            for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++)
                for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++)
                    if (!level.areEntitiesLoaded(ChunkPos.asLong(x, z))) return false;
        }
        return true;
    }

    public static boolean convert(
            ServerLevel level, Village village, Building b, BuildingType type) {
        if (b == null
                || !b.animalTypePending
                || type == null
                || !Husbandry.managed(type)
                || !ready(level, b)) return false;
        b.type = type;
        b.animalTypePending = false;
        b.resetAnimalSettings();
        if (!b.manual()) {
            for (ItemFrame frame :
                    level.getEntitiesOfClass(
                            ItemFrame.class,
                            new AABB(b.framePos).inflate(1),
                            f ->
                                    f.blockPosition().equals(b.framePos)
                                            && BuildingScanner.emblemOf(f)
                                                    == BuildingType.COWSHED)) {
                frame.setItem(ModItems.EMBLEMS.get(type).get().getDefaultInstance(), false);
            }
        }
        village.hiring.convertPen(b, keeper(type));
        village.invalidateCaches();
        BuildingScanner.refreshFully(level, b);
        for (TownsfolkEntity worker : List.copyOf(village.residents()))
            updateKeeper(village, worker);
        village.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t("village.pen.converted", b.framePos.toShortString(), type.displayName));
        return true;
    }

    // A worker may load later than the former pasture. Keep the same workplace and contract.
    public static void updateKeeper(Village village, TownsfolkEntity worker) {
        if (worker.getProfession() != Profession.SHEPHERD) return;
        var assignment = village.farms.get(worker.getUUID());
        if (assignment == null) return;
        var b = village.buildings.get(assignment.building());
        if (b == null
                || b.animalTypePending
                || !Husbandry.managed(b.type)
                || b.type == BuildingType.SHEEPFOLD) return;
        Profession role = keeper(b.type);
        if (role != null) {
            worker.setProfession(role);
            if (assignment.hired())
                village.farms.assignHire(worker.getUUID(), assignment.building());
            else village.farms.assign(worker.getUUID(), assignment.building());
            village.noteResident(worker);
        }
    }

    private static Profession keeper(BuildingType type) {
        return switch (type) {
            case SHEEPFOLD -> Profession.SHEPHERD;
            case COWSHED -> Profession.CATTLE_KEEPER;
            case GOAT_PEN -> Profession.GOATHERD;
            case PIGSTY -> Profession.SWINEHERD;
            case RABBITRY -> Profession.RABBIT_KEEPER;
            case CHICKEN_COOP -> Profession.POULTRY_KEEPER;
            case STABLE -> Profession.GROOM;
            case PET_PASTURE -> Profession.TAMER;
            default -> null;
        };
    }
}
