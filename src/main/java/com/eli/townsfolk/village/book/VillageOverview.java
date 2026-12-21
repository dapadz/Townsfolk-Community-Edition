package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingLevels;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.HarvestReport;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.culture.ChurchFunds;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.family.BedUse;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.farming.AgriculturalFields;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.LeisurePlaces;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Constructs the requested sections of the village book snapshot. Keep expensive page-specific work
 * behind the corresponding page check.
 */
public final class VillageOverview {
    private VillageOverview() {}

    public static JsonObject build(ServerLevel level, Village village) {
        return build(level, village, true, BookPage.ALL);
    }

    static JsonObject build(ServerLevel level, Village village, boolean legacy, BookPage page) {
        if (page.people()) village.residents().forEach(village::noteResident);
        JsonObject out = new JsonObject();
        out.addProperty("population", village.population());
        out.addProperty("present", village.residents().size());
        if (page.overview() || page.tab() == 10)
            out.add("defense", village.defense.describe(level));
        if (page.overview()) {
            out.addProperty("beds", village.totalBeds());
            out.addProperty("free", village.freeBeds());
            out.addProperty("emblemDiscovery", village.discoverByEmblems);
        }
        if (page.map()) {
            out.addProperty("hallX", village.townHallFrame.getX());
            out.addProperty("hallZ", village.townHallFrame.getZ());
            out.addProperty("hallY", village.townHallFrame.getY());
            if (page.tab() == 1 || page.tab() == -1 || page.tab() == 10)
                village.watch.describe(level, out);
        }
        if (legacy) {
            out.add("agenda", VillageAgenda.week(level, village));
            JsonArray requests = new JsonArray();
            village.families.requests().forEach(message -> requests.add(Text.json(message)));
            out.add("familyRequests", requests);
        }
        if (page.hiring()) out.add("hiring", village.hiring.report(level));
        out.addProperty("donationsToday", village.tithesToday);
        if (page.people()) {
            JsonArray couples = new JsonArray();
            village.families.describe(couples);
            out.add("couples", couples);
        }
        JsonArray hours = new JsonArray();
        for (var slot : VillageAgenda.Slot.values()) {
            var window = VillageAgenda.hours(village, slot);
            hours.add(Text.row(window.start(), window.end()));
        }
        out.add("hours", hours);
        var captain = village.captain();
        if (captain != null) out.addProperty("captain", captain.id.toString());
        out.addProperty(
                "watch",
                village.residents().stream()
                        .filter(ResidentRoutine::guardOnDuty)
                        .filter(f -> !f.isIll() && !f.isJailed() && !f.isSleeping() && !f.isSworn())
                        .count());
        Map<UUID, Building> homes = page.people() || page.buildings() ? village.homes() : Map.of();
        Map<UUID, Building> workplaces = new HashMap<>();
        Map<Long, Integer> staff = new HashMap<>();
        if (page.people() || page.buildings())
            for (ResidentRecord person : village.roster.values()) {
                Building site = village.hiring.workplace(person, homes.get(person.id));
                if (site == null) continue;
                workplaces.put(person.id, site);
                staff.merge(site.framePos.asLong(), 1, Integer::sum);
            }
        if (page.buildings()) {
            JsonArray buildings = new JsonArray();
            for (Building b : village.buildings.values()) {
                boolean details = page.buildingDetails(b.framePos.asLong());
                JsonObject row = new JsonObject();
                row.addProperty("id", b.framePos.asLong());
                row.addProperty("type", b.type.key());
                row.add("label", Text.row(b.type.displayName).get(0));
                row.addProperty("x0", b.bounds.minX());
                row.addProperty("z0", b.bounds.minZ());
                row.addProperty("x1", b.bounds.maxX());
                row.addProperty("z1", b.bounds.maxZ());
                row.addProperty("doorX", b.doorPos.getX());
                row.addProperty("doorY", b.doorPos.getY());
                row.addProperty("doorZ", b.doorPos.getZ());
                row.addProperty("colour", b.type.colour);
                if (!b.customName().isEmpty()) row.addProperty("customName", b.customName());
                row.addProperty("manual", b.manual());
                JsonArray areas = new JsonArray();
                for (var area : b.areas())
                    areas.add(
                            Text.row(
                                    area.minX(),
                                    area.minY(),
                                    area.minZ(),
                                    area.maxX(),
                                    area.maxY(),
                                    area.maxZ()));
                row.add("areas", areas);
                BuildingLevels.describe(village, b, row);
                JsonArray entrances = new JsonArray();
                for (var entry : b.entrances())
                    entrances.add(
                            Text.row(entry.pos().getX(), entry.pos().getY(), entry.pos().getZ()));
                row.add("entrances", entrances);
                row.addProperty("containers", b.containers.size() + b.domesticContainers.size());
                row.addProperty(
                        "domestic",
                        Village.isFamilyHome(b.type)
                                ? b.containers.size()
                                : b.domesticContainers.size());
                if (details && b.type == BuildingType.BANK)
                    village.bankAccounts.describe(level, b, row);
                if (details
                        && b.type == BuildingType.CHURCH
                        && BuildingScanner.contentsLoaded(level, b))
                    row.addProperty("churchFunds", ChurchFunds.balance(level, b));
                row.addProperty("stations", b.workstations.size());
                if (details && b.type == BuildingType.LIBRARY)
                    b.library.describe(level, village, b, row);
                row.addProperty("loaded", BuildingScanner.contentsLoaded(level, b));
                row.addProperty(
                        "equipped",
                        !ProfessionBuildings.hasSupplies(b.type)
                                || ProfessionBuildings.equipped(level, b));
                BedUse use = BedUse.of(b.type);
                var beds =
                        b.beds.stream()
                                .filter(bed -> BedUse.owns(village, b, bed))
                                .distinct()
                                .toList();
                row.addProperty("bedUse", use.name().toLowerCase(Locale.ROOT));
                row.addProperty(
                        "beds",
                        use == BedUse.NONE
                                ? 0
                                : use.permitsHome(null)
                                        ? Math.min(b.bedCount(), beds.size())
                                        : beds.size());
                row.addProperty(
                        "used",
                        beds.stream()
                                .filter(
                                        bed ->
                                                switch (use) {
                                                    case HOME, WORKER, GUARD ->
                                                            village.bedOwners.containsKey(
                                                                            bed.asLong())
                                                                    || village.families.reserved(
                                                                            bed.asLong());
                                                    case GUEST -> village.rentals.reserved(b, bed);
                                                    case PATIENT ->
                                                            village.medicalBeds.containsKey(bed);
                                                    case PRISONER ->
                                                            village.cellOwners.containsKey(bed);
                                                    default -> false;
                                                })
                                .count());
                if (details && (use == BedUse.GUEST || use == BedUse.PATIENT)) {
                    var assignments = use == BedUse.GUEST ? village.guestBeds : village.medicalBeds;
                    row.addProperty(
                            "inBed",
                            beds.stream()
                                    .filter(
                                            bed ->
                                                    assignments.containsKey(bed)
                                                            && level.getEntity(assignments.get(bed))
                                                                    instanceof
                                                                    com.eli.townsfolk.entity
                                                                                    .TownsfolkEntity
                                                                            folk
                                                            && folk.getSleepingPos()
                                                                    .filter(bed::equals)
                                                                    .isPresent())
                                    .count());
                }
                if (b.type.isVenue()) {
                    row.addProperty(
                            "open", ResidentRoutine.venueOpen(level.getDayTime(), village, b.type));
                    row.add("venuePolicy", b.venuePolicy.describe());
                    if (details && b.type.hasLodging())
                        b.venuePolicy.rooms.describe(level, village, b, row);
                    row.addProperty(
                            "equipped",
                            !b.containers.isEmpty() && !b.workstations.isEmpty() && b.enclosed);
                    if (details && BuildingScanner.contentsLoaded(level, b)) {
                        row.addProperty("occupied", LeisurePlaces.occupied(level, b));
                        row.addProperty("places", LeisurePlaces.capacity(level, b));
                        b.tavern.describe(level, village, b, row);
                    }
                }
                if (details && b.type == BuildingType.HOSPITAL)
                    b.clinic.describe(level, village, b, row);
                if (details && b.type == BuildingType.JAIL) {
                    JsonArray inmates = new JsonArray();
                    for (BlockPos bed : beds) {
                        var uuid = village.cellOwners.get(bed);
                        if (uuid != null) inmates.add(uuid.toString());
                    }
                    row.add("inmates", inmates);
                    if (BuildingScanner.contentsLoaded(level, b))
                        row.addProperty(
                                "rations",
                                Village.containersAt(level, b.containers).stream()
                                        .mapToInt(c -> WorkSupplies.count(c, VillageEconomy::meal))
                                        .sum());
                }
                PenSettings.describe(
                        level, b, row, details || page.overview(), details ? village : null);
                if (details
                        && (b.type == BuildingType.CHURCH || b.type == BuildingType.GRAVEYARD)
                        && BuildingScanner.contentsLoaded(level, b))
                    village.parish.describe(level, b, row);
                if (details) HarvestReport.describe(level, village, b, row);
                else if (b.type == BuildingType.FARM && BuildingScanner.contentsLoaded(level, b))
                    row.addProperty(
                            "equipped",
                            !Shops.chests(level, b).isEmpty() && !b.workstations.isEmpty());
                if (details
                        && row.has("animals")
                        && b.type == BuildingType.CHICKEN_COOP
                        && BuildingScanner.contentsLoaded(level, b)) {
                    row.addProperty("flock", row.get("animals").getAsInt());
                    var stock = Village.containersAt(level, b.containers);
                    row.addProperty(
                            "eggs",
                            stock.stream()
                                    .mapToInt(c -> c.countItem(net.minecraft.world.item.Items.EGG))
                                    .sum());
                    row.addProperty(
                            "feed",
                            stock.stream()
                                    .mapToInt(
                                            c ->
                                                    WorkSupplies.count(
                                                            c,
                                                            s ->
                                                                    s.is(
                                                                            net.minecraft.tags
                                                                                    .ItemTags
                                                                                    .CHICKEN_FOOD)))
                                    .sum());
                }
                row.addProperty("workers", staff.getOrDefault(b.framePos.asLong(), 0));
                buildings.add(row);
            }
            out.add("buildings", buildings);
        }
        if (page.stocks()) {
            JsonArray stores = new JsonArray();
            int nutrition = 0;
            Set<BlockPos> countedFood = new HashSet<>();
            for (Building building : village.buildings.values()) {
                if (building.containers.isEmpty()
                        || !(Shops.isShopType(building.type)
                                || MunicipalSupply.serviceBuilding(building.type)
                                || building.type == BuildingType.STORAGE)) continue;
                JsonObject store = new JsonObject();
                store.addProperty("id", building.framePos.asLong());
                store.add("label", Text.json(building.type.displayName));
                if (!building.customName().isEmpty())
                    store.addProperty("customName", building.customName());
                store.addProperty("x", building.doorPos.getX());
                store.addProperty("z", building.doorPos.getZ());
                store.addProperty("loaded", BuildingScanner.contentsLoaded(level, building));
                // Shops.keeper may select a new job for an unassigned worker. Viewing stock must
                // not do that.
                var owner =
                        Shops.isShopType(building.type)
                                ? village.residents().stream()
                                        .filter(
                                                f ->
                                                        workplaces.get(f.getUUID()) == building
                                                                && f.isAlive()
                                                                && !f.isChild()
                                                                && f.getProfession().keepsShop())
                                        .min(Comparator.comparing(f -> f.getUUID()))
                                        .orElse(null)
                                : null;
                store.addProperty("owner", owner == null ? "" : owner.getFolkName());
                store.addProperty("public", MunicipalSupply.serviceBuilding(building.type));
                store.addProperty("legacy", building.type == BuildingType.STORAGE);
                JsonArray stock = new JsonArray();
                Map<net.minecraft.world.item.Item, int[]> quantities = new LinkedHashMap<>();
                for (BlockPos chest : StorageAccess.positions(level, building.containers)) {
                    var container = StorageAccess.container(level, chest);
                    if (container == null) continue;
                    boolean countFood =
                            (owner != null || MunicipalSupply.serviceBuilding(building.type))
                                    && countedFood.add(chest);
                    for (int slot = 0; slot < container.getContainerSize(); slot++) {
                        var item = container.getItem(slot);
                        if (item.isEmpty()) continue;
                        int[] counts =
                                quantities.computeIfAbsent(
                                        item.getItem(),
                                        key ->
                                                new int[] {
                                                    0,
                                                    0,
                                                    village.economy.reserved(level, building, key)
                                                            + AgriculturalFields.reserve(
                                                                    building, item)
                                                });
                        counts[0] += item.getCount();
                        boolean onSale =
                                owner != null
                                        && !building.shopBusy
                                        && VillageEconomy.saleStock(item);
                        int visible = item.getCount();
                        if (onSale) {
                            int held = Math.min(visible, counts[2]);
                            counts[2] -= held;
                            visible -= held;
                            counts[1] += visible;
                        }
                        if (countFood
                                && (onSale || MunicipalSupply.serviceBuilding(building.type))
                                && VillageEconomy.meal(item))
                            nutrition +=
                                    visible
                                            * item.get(
                                                            net.minecraft.core.component
                                                                    .DataComponents.FOOD)
                                                    .nutrition();
                    }
                }
                quantities.forEach(
                        (item, counts) ->
                                stock.add(
                                        Text.row(
                                                item.getDescription(),
                                                counts[0],
                                                counts[1],
                                                net.minecraft.core.registries.BuiltInRegistries.ITEM
                                                        .getKey(item)
                                                        .toString())));
                store.add("stock", stock);
                stores.add(store);
            }
            out.add("stores", stores);
            int dailyNutrition =
                    village.residents().stream().mapToInt(person -> person.dailyNutrition()).sum();
            out.addProperty(
                    "foodDays", dailyNutrition == 0 ? 0 : (double) nutrition / dailyNutrition);
        }
        out.addProperty("debt", village.payroll.totalDebt());
        village.week.refresh(Calendar.day(level), level.getGameTime());
        out.addProperty("missingGuards", village.week.missingGuards());
        out.addProperty("watchShortage", village.week.watchShortage());
        if (page.accounts()) {
            out.addProperty("pensionDebt", village.pensions.debt());
            out.addProperty("pensionForecast", village.pensions.forecast());
            out.addProperty("publicCash", village.economy.publicCash(level));
            out.addProperty("publicReserved", village.economy.reservedPublic(level, null));
            out.addProperty("wageReserved", village.payroll.reservedShifts(Calendar.day(level)));
            out.addProperty("taxesCollected", village.economy.taxesCollected());
            out.addProperty("taxPercent", VillageEconomy.taxPercent(village.taxRate));
            out.addProperty("payrollForecast", village.payroll.dailyForecast());
            village.economy.describeBudget(level, out);
            JsonArray sales = new JsonArray();
            for (VillageEconomy.Sale sale : village.economy.recentSales()) {
                var key = net.minecraft.resources.ResourceLocation.tryParse(sale.item());
                var item =
                        key == null
                                ? net.minecraft.world.item.Items.AIR
                                : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(key);
                sales.add(
                        Text.row(
                                sale.day(),
                                sale.buyer(),
                                sale.seller(),
                                item.getDescription(),
                                sale.count(),
                                sale.amount(),
                                sale.purpose().name()));
            }
            out.add("sales", sales);
        }
        if (page.people()) {
            JsonArray people = new JsonArray();
            Plans plans = new Plans();
            out.add("plans", plans.all);
            for (ResidentRecord r : village.roster.values()) {
                people.add(
                        person(
                                level,
                                village,
                                r,
                                homes.get(r.id),
                                workplaces.get(r.id),
                                captain,
                                page.profile(r.id) ? plans : null,
                                page.route(r.id)));
            }
            out.add("residents", people);
        }
        if (page.map()) {
            JsonArray claims = new JsonArray();
            for (var b : village.territory.anchors())
                claims.add(Text.row(b.minX(), b.minZ(), b.maxX(), b.maxZ()));
            out.add("claims", claims);
        }
        if (page.overview()) {
            JsonArray unknown = new JsonArray();
            village.bedOwners.forEach(
                    (bed, id) -> {
                        if (!village.roster.containsKey(id) && !village.onExpedition(id))
                            unknown.add(Text.row(id.toString(), bed));
                    });
            out.add("unknown", unknown);
        }
        if (page.accounts() || page.overview()) BookAccounts.describe(level, village, out);
        if (page.overview() || page.tab() == 3) BookPlaces.describe(level, village, out, page);
        if (page.dates()) BookDates.describe(level, village, out);
        else out.addProperty("dateTick", Math.floorMod(level.getDayTime(), 24000L));
        return out;
    }

    // Only the book needs a plan table, the inventory and the full friendship index.
    static final class Plans {
        final JsonArray all = new JsonArray();
        final Map<JsonArray, Integer> index = new LinkedHashMap<>();

        int add(TownsfolkEntity resident) {
            return index.computeIfAbsent(
                    ResidentRoutine.personalPlan(resident),
                    plan -> {
                        all.add(plan);
                        return all.size() - 1;
                    });
        }
    }

    static JsonObject person(
            ServerLevel level,
            Village village,
            ResidentRecord r,
            Building home,
            Building workplace,
            ResidentRecord captain,
            Plans plans) {
        return person(level, village, r, home, workplace, captain, plans, true);
    }

    private static JsonObject person(
            ServerLevel level,
            Village village,
            ResidentRecord r,
            Building home,
            Building workplace,
            ResidentRecord captain,
            Plans plans,
            boolean includePath) {
        var f =
                level.getEntity(r.id) instanceof com.eli.townsfolk.entity.TownsfolkEntity person
                        ? person
                        : null;
        var pos = f == null ? r.position : f.blockPosition();
        Profession profession = f == null ? Profession.byKey(r.profession) : f.getProfession();
        var state = f == null ? r.workState : f.getWorkState();
        var row = new JsonObject();
        row.addProperty("id", r.id.toString());
        row.addProperty("name", f == null ? r.name : f.getFullName());
        if (home == null) village.rentals.describe(r.id, row);
        var meeting = village.meetings.description(r.id, Calendar.day(level));
        if (meeting != null) row.add("meeting", Text.json(meeting));
        row.addProperty("profession", profession.key());
        if (profession == Profession.GUARD) {
            var orders = village.watch.orders(r.id);
            orders.describe(row);
            row.addProperty("watchRoute", village.watch.routes.assigned(r.id));
            var trace = village.watch.trace(r.id);
            if (trace != null && trace.mode().equals("manual")) {
                row.addProperty("watchPoint", trace.displayIndex(orders) + 1);
                row.addProperty("watchBlocked", trace.blockedMask(orders));
            }
            JsonArray gear = new JsonArray();
            if (f != null) {
                for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
                    var stack = f.getItemBySlot(slot);
                    if (!stack.isEmpty())
                        gear.add(
                                net.minecraft.core.registries.BuiltInRegistries.ITEM
                                        .getKey(stack.getItem())
                                        .toString());
                }
                row.addProperty(
                        "watchArrows", WorkSupplies.count(f.inventory, MunicipalSupply.AMMO));
            }
            row.add("watchEquipment", gear);
        }
        row.add("label", Text.json(profession.displayName(f == null ? r.female : f.isFemale())));
        row.addProperty("x", pos.getX());
        row.addProperty("y", pos.getY());
        row.addProperty("z", pos.getZ());
        row.addProperty("present", f != null);
        row.addProperty("female", r.female);
        row.addProperty("skin", r.skin);
        UUID guardian = village.historyFamily.guardian(r.id);
        if (guardian != null) row.addProperty("guardian", guardian.toString());
        if (r.spouse != null || profession == Profession.CHILD)
            row.addProperty("familyCash", village.families.balance(r.id));
        if (village.families.needsMove(r.id)) row.addProperty("moving", true);
        if (r.mother != null) row.addProperty("mother", r.mother.toString());
        if (r.father != null) row.addProperty("father", r.father.toString());
        if (r.spouse != null) row.addProperty("spouse", r.spouse.toString());
        ResourceLoan loan = village.resourceLoans.get(r.id);
        row.addProperty("loan", loan == null ? 0 : loan.balance);
        int savings = village.bankAccounts.savings(r.id);
        row.addProperty("savings", savings);
        if (f != null) row.addProperty("totalSavings", (long) f.getPurse() + savings);
        row.addProperty("expedition", village.onExpedition(r.id));
        row.addProperty(
                "age",
                r.birthDay == TownsfolkEntity.UNKNOWN_BIRTH
                        ? -1
                        : Math.max(0, Calendar.day(level) - r.birthDay));
        row.addProperty("served", village.justice.served(r.id));
        row.addProperty("criminalTerms", village.justice.criminalTerms(r.id));
        if (village.justice.laws().automatic()) row.addProperty("automatic", true);
        village.pensions.describe(r.id, row);
        String duties = village.week.preview(r.id, Calendar.day(level));
        if (!duties.isEmpty()) row.addProperty("duties", duties);
        if (captain != null && captain.id.equals(r.id)) row.addProperty("captain", true);
        if (f != null) {
            if (includePath || plans != null) ResidentHabits.describe(f, row);
            var mood = com.eli.townsfolk.entity.ai.venue.VenueBehavior.status(f);
            if (!Text.isEmpty(mood)) row.add("drink", Text.json(mood));
            if (village.justice.publicSentence(r.id)) row.addProperty("publicSentence", true);
            else if (village.justice.lifeSentence(r.id)) row.addProperty("life", true);
            else if (f.isAwaitingJudgement()) row.addProperty("held", true);
            else if (f.isJailed()) row.addProperty("release", f.getJailUntil());
        }
        row.add("status", Text.json(f == null ? Text.decode(r.status) : f.getWorkStatus()));
        boolean problem = state.problem;
        row.addProperty("state", state.name().toLowerCase(java.util.Locale.ROOT));
        if (f != null) {
            problem |= Hospital.needsCare(f) || ResidentRoutine.criticalHunger(f);
            row.add("activity", Text.json(f.describeActivity()));
            row.addProperty("hunger", f.getHunger());
            row.addProperty("purse", f.getPurse());
            row.add(
                    "traits",
                    Text.json(
                            Text.t(
                                    "text.townsfolk.ledger.traits",
                                    f.getPersonality().displayName,
                                    f.getHobby().displayName)));
            row.addProperty("mood", f.getHappiness());
            row.addProperty("hp", Math.round(f.getHealth() * 10));
            row.addProperty("maxHp", Math.round(f.getMaxHealth() * 10));
            if (plans != null) {
                row.addProperty("plan", plans.add(f));
                JsonArray inventory = new JsonArray();
                for (int slot = 0; slot < f.inventory.getContainerSize(); slot++) {
                    var stack = f.inventory.getItem(slot);
                    if (!stack.isEmpty())
                        inventory.add(
                                Text.row(
                                        slot,
                                        net.minecraft.core.registries.BuiltInRegistries.ITEM
                                                .getKey(stack.getItem())
                                                .toString(),
                                        stack.getCount(),
                                        stack.getHoverName()));
                }
                row.add("inventory", inventory);
                JsonArray friends = new JsonArray();
                for (UUID id : village.roster.keySet()) {
                    int score = f.friendship(id);
                    if (score > 0 && !id.equals(r.id)) friends.add(Text.row(id.toString(), score));
                }
                row.add("friends", friends);
            }
            row.addProperty("health", Math.round(f.getHealth() * 100 / f.getMaxHealth()));
            if (f.getProfession() == Profession.GUARD) {
                row.addProperty(
                        "shift",
                        ResidentRoutine.guardShift(f).name().toLowerCase(java.util.Locale.ROOT));
                row.addProperty(
                        "onWatch",
                        ResidentRoutine.guardOnDuty(f)
                                && !f.isIll()
                                && !f.isJailed()
                                && !f.isSleeping()
                                && !f.isSworn());
            }
            var path = f.activeRoute();
            if (path != null && path.getNodeCount() > 0 && !path.isDone()) {
                row.addProperty("walking", true);
            }
            if (includePath && path != null && path.getNodeCount() > 0) {
                BlockPos destination = path.getTarget();
                row.addProperty("targetX", destination.getX());
                row.addProperty("targetY", destination.getY());
                row.addProperty("targetZ", destination.getZ());
                JsonArray points = new JsonArray();
                int step = Math.max(1, (path.getNodeCount() - path.getNextNodeIndex() + 31) / 32);
                int first = path.getNextNodeIndex();
                for (int i = first; i < path.getNodeCount() - 1 && points.size() < 128; i++) {
                    var node = path.getNode(i);
                    if ((i - first) % step == 0
                            || node.y != path.getNode(i + 1).y
                            || i > first && node.y != path.getNode(i - 1).y)
                        points.add(Text.row(node.x, node.z, node.y));
                }
                var last = path.getNode(path.getNodeCount() - 1);
                points.add(Text.row(last.x, last.z, last.y));
                row.add("path", points);
            }
        }
        row.addProperty("problem", problem);
        BuildingType workType = workplace == null ? profession.workplace : workplace.type;
        row.addProperty("workType", workType == null ? "" : workType.key());
        var account = village.payroll.account(r.id);
        row.addProperty("earned", account.earned);
        row.addProperty("paid", account.paid);
        row.addProperty("debt", account.debt);
        row.addProperty("pending", account.pending);
        var economy = village.economy.account(r.id);
        row.addProperty("sales", economy.sales);
        row.addProperty("supplies", economy.supplies);
        row.addProperty("wages", economy.wages);
        row.addProperty("taxDue", economy.taxDue);
        row.addProperty("taxPaid", economy.taxPaid);
        row.addProperty("income", VillagePayroll.source(profession));
        row.addProperty("rate", VillagePayroll.rate(profession));
        var bed = village.bedOf(r.id);
        if (home != null && village.fixedHomes.contains(r.id))
            row.addProperty("manualHome", home.framePos.asLong());
        boolean housed = bed != null && home != null && !HomeBeds.removed(level, bed);
        row.addProperty("home", housed);
        if (housed) {
            row.addProperty("bedX", bed.getX());
            row.addProperty("bedY", bed.getY());
            row.addProperty("bedZ", bed.getZ());
            row.addProperty("dwelling", home.framePos.asLong());
        }
        var assignment = village.farms.get(r.id);
        row.addProperty(
                "pinned",
                workplace != null
                        && assignment != null
                        && assignment.pinned()
                        && assignment.building() == workplace.framePos.asLong());
        if (workplace != null) row.addProperty("work", workplace.framePos.asLong());
        if (profession == Profession.CHILD) {
            var school = village.nearest(BuildingType.SCHOOL, pos);
            if (school != null) row.addProperty("school", school.framePos.asLong());
        }
        return row;
    }
}
