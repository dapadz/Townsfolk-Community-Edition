package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.household.BuyPetGoal;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.security.DefenseOrder.Kind;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Owns service animals, constructs and purchase commitments for one town. This is server state.
 * Never infer a death from failure to resolve an unloaded UUID. A negative target means automatic
 * staffing. Lowering a target cancels excess orders without destroying existing defenders or taking
 * materials from the shop.
 */
public final class CityDefense {
    static final String OWNER = "TownsfolkDefenseTown";
    private static final int DOG_PRICE = 1100;
    private static final int MAX_UNITS = 32;
    private static final int PERIOD = 100;
    private final Village town;
    private final EnumMap<Kind, DefenseOrder> orders = new EnumMap<>(Kind.class);
    private final EnumMap<Kind, String> status = new EnumMap<>(Kind.class);
    private final Map<UUID, Unit> units = new LinkedHashMap<>();
    private final WatchLog log = new WatchLog();
    private int dogTarget = -1;
    private int golemTarget = -1;
    private int ticks;
    private int serial;
    private @Nullable DefenseOrder paying;

    static final class Unit {
        final Kind kind;
        @Nullable UUID handler;
        @Nullable UUID preferred;
        int dogId;
        long post;
        long fed = -1;
        long repairAt;
        boolean recovering;

        Unit(Kind kind) {
            this.kind = kind;
        }
    }

    public CityDefense(Village town) {
        this.town = town;
    }

    /** Sum already spoken for by accepted orders, excluding the quote currently being paid. */
    public int reserved() {
        int amount = 0;
        for (DefenseOrder order : orders.values()) if (order != paying) amount += order.amount;
        return amount;
    }

    public boolean training(UUID animal) {
        var order = orders.get(Kind.DOG);
        return order != null && animal.equals(order.wolf);
    }

    public boolean needsPumpkin(Building forge) {
        var order = orders.get(Kind.GOLEM);
        return order != null && order.site == forge.framePos.asLong();
    }

    public boolean heldForAssembly(@Nullable Building supplier, ItemStack stack) {
        return supplier != null
                && needsPumpkin(supplier)
                && (stack.is(Items.IRON_INGOT) || pumpkin(stack));
    }

    public int stockLimit(Building forge, Item item) {
        return item == Items.IRON_INGOT && needsPumpkin(forge) ? ForgeStock.IRON + 4 : 20;
    }

    /** A smith can carve a fresh pumpkin as part of the assembly job. */
    public static boolean pumpkin(ItemStack stack) {
        return stack.is(Items.CARVED_PUMPKIN) || stack.is(Items.PUMPKIN);
    }

    public boolean hasPumpkin(ServerLevel level, Building forge, TownsfolkEntity smith) {
        return WorkSupplies.count(smith.services.supplies, CityDefense::pumpkin) > 0
                || WorkSupplies.count(smith.inventory, CityDefense::pumpkin) > 0
                || Shops.chests(level, forge).stream()
                        .anyMatch(c -> WorkSupplies.count(c, CityDefense::pumpkin) > 0);
    }

    static int automaticDogs(int guards) {
        return Math.clamp((guards + 1) / 2, 0, MAX_UNITS);
    }

    static int automaticGolems(int population) {
        return Math.clamp(population / 22, 0, MAX_UNITS);
    }

    private int target(Kind kind) {
        if (kind == Kind.GOLEM)
            return golemTarget < 0 ? automaticGolems(town.population()) : golemTarget;
        return dogTarget < 0
                ? automaticDogs(
                        (int)
                                town.roster.values().stream()
                                        .filter(r -> Profession.GUARD.key().equals(r.profession))
                                        .count())
                : dogTarget;
    }

    int count(Kind kind) {
        return (int) units.values().stream().filter(u -> u.kind == kind).count();
    }

    /**
     * Validates a target count or golem post after the caller has checked management rights. A
     * target of -1 enables automatic staffing. Lower targets never discard living units.
     */
    public boolean configure(String action, UUID subject, long value) {
        if (action.equals("watch_dog")) return preferDog(subject, value);
        if (action.equals("golem_post")) {
            Unit unit = units.get(subject);
            if (unit == null
                    || unit.kind != Kind.GOLEM
                    || value != 0 && !post(town.buildings.get(value))) return false;
            unit.post = value;
            return true;
        }
        if (value < -1 || value > MAX_UNITS) return false;
        Kind kind;
        switch (action) {
            case "guard_dogs" -> {
                dogTarget = (int) value;
                kind = Kind.DOG;
            }
            case "city_golems" -> {
                golemTarget = (int) value;
                kind = Kind.GOLEM;
            }
            default -> {
                return false;
            }
        }
        if (target(kind) <= count(kind)) orders.remove(kind);
        status.remove(kind);
        return true;
    }

    /** Keep a positive, stable book ID even if two wolves happen to share a UUID hash. */
    private int dogId(UUID wolf, int saved) {
        int id = saved > 0 ? saved : 1 + Math.floorMod(wolf.hashCode(), Integer.MAX_VALUE);
        while (dog(id) != null) id = id == Integer.MAX_VALUE ? 1 : id + 1;
        return id;
    }

    private @Nullable Unit dog(int id) {
        for (var unit : units.values()) if (unit.kind == Kind.DOG && unit.dogId == id) return unit;
        return null;
    }

    /** Pair one officer with one town-owned dog. Off-duty officers can lend their partner. */
    private boolean preferDog(UUID guard, long value) {
        var record = town.roster.get(guard);
        if (record == null
                || !Profession.GUARD.key().equals(record.profession)
                || value < 0
                || value > Integer.MAX_VALUE) return false;
        Unit selected = dog((int) value);
        if (value != 0 && selected == null) return false;
        for (var unit : units.values()) {
            if (guard.equals(unit.preferred)) unit.preferred = null;
        }
        if (selected != null) selected.preferred = guard;
        return true;
    }

    void releaseHandler(UUID guard) {
        for (var unit : units.values()) {
            if (guard.equals(unit.handler)) unit.handler = null;
            if (guard.equals(unit.preferred)) unit.preferred = null;
        }
    }

    static boolean post(@Nullable Building place) {
        return place != null
                && switch (place.type) {
                    case GUARD_POST, TOWN_HALL, TOWN_SQUARE, BARRACKS, GENERAL_STORE -> true;
                    default -> false;
                };
    }

    public @Nullable Wolf dogFor(TownsfolkEntity guard) {
        if (!(guard.level() instanceof ServerLevel level)) return null;
        for (var entry : units.entrySet()) {
            if (guard.getUUID().equals(entry.getValue().handler)
                    && level.getEntity(entry.getKey()) instanceof Wolf dog
                    && dog.isAlive()
                    && guard.distanceToSqr(dog) < 24 * 24
                    && !dog.isOrderedToSit()) return dog;
        }
        return null;
    }

    private @Nullable TownsfolkEntity worker(Building site, Kind kind) {
        for (var f : town.residents()) {
            if (f.getProfession() != kind.role || !f.isAlive()) continue;
            var assignment = town.farms.get(f.getUUID());
            if (assignment != null
                    ? assignment.building() == site.framePos.asLong()
                    : town.nearest(site.type, f.blockPosition()) == site) return f;
        }
        return null;
    }

    private static boolean present(TownsfolkEntity f, Building site) {
        return !f.isSleeping()
                && !f.isJailed()
                && !f.isUnderArrest()
                && !f.isIll()
                && ResidentRoutine.phase(f) == Schedule.Activity.WORK
                && site.ownsPointsAt(f.blockPosition());
    }

    /** Called every 20 ticks. Procurement is staggered and never forces a chunk to load. */
    public void tick(ServerLevel level) {
        log.rollover(level, town);
        if (++ticks % (PERIOD / 20) == 0) {
            for (Kind kind : Kind.values()) {
                status.put(kind, process(level, kind));
            }
        }
        if (units.isEmpty()) return;
        var guards = new ArrayList<TownsfolkEntity>();
        for (var f : town.residents()) {
            if (f.getProfession() == Profession.GUARD
                    && !f.isSworn()
                    && !f.isJailed()
                    && !f.isUnderArrest()
                    && f.isAlive()
                    && !f.isSleeping()
                    && !f.isIll()
                    && ResidentRoutine.guardOnDuty(f)) guards.add(f);
        }
        guards.sort(
                Comparator.comparing((TownsfolkEntity g) -> !town.watch.handler(g.getUUID()))
                        .thenComparing(TownsfolkEntity::getUUID));
        var available = new LinkedHashMap<UUID, TownsfolkEntity>();
        guards.forEach(guard -> available.put(guard.getUUID(), guard));
        // Assign active pairs before automatic matches, regardless of purchase order.
        var roster = new ArrayList<>(units.entrySet());
        roster.sort(
                Comparator.comparing(entry -> !available.containsKey(entry.getValue().preferred)));
        for (var entry : roster) {
            Unit unit = entry.getValue();
            if (!(level.getEntity(entry.getKey()) instanceof Mob mob) || !mob.isAlive()) continue;
            boolean recovering =
                    mob.getHealth() <= mob.getMaxHealth() * .4f
                            || unit.recovering && mob.getHealth() < mob.getMaxHealth() * .8f;
            if (unit.recovering != recovering) {
                unit.recovering = recovering;
                dirty(level);
            }
            if (mob instanceof Wolf dog && unit.kind == Kind.DOG) {
                TownsfolkEntity handler = null;
                // Overlapping shifts can keep a dog on patrol indefinitely. Give it a
                // short feeding window before dusk, unless a fight is already underway.
                long time = Math.floorMod(level.getDayTime(), 24000L);
                boolean meal =
                        time >= 11000
                                && time < 12000
                                && unit.fed < Calendar.day(level)
                                && dog.getTarget() == null
                                && town.has(BuildingType.BARRACKS);
                if (!recovering && !meal) handler = pair(unit, available);
                UUID nextHandler = handler == null ? null : handler.getUUID();
                if (!java.util.Objects.equals(unit.handler, nextHandler)) {
                    unit.handler = nextHandler;
                    dirty(level);
                }
                if (ticks % 5 == 0) tendDog(level, dog, unit);
                DefenderPatrol.direct(level, town, dog, handler, null);
            } else if (mob instanceof IronGolem golem && unit.kind == Kind.GOLEM) {
                if (ticks % 5 == 0) repair(level, golem, unit);
                var site = unit.post == 0 ? null : town.buildings.get(unit.post);
                DefenderPatrol.direct(
                        level, town, golem, null, post(site) ? site : town.townHall());
            }
        }
    }

    /** Pick each handler at most once. Keep an existing pair within the same priority group. */
    private @Nullable TownsfolkEntity pair(
            Unit unit, LinkedHashMap<UUID, TownsfolkEntity> available) {
        if (available.isEmpty()) return null;
        if (unit.preferred != null && available.containsKey(unit.preferred))
            return available.remove(unit.preferred);
        UUID first = available.firstEntry().getKey();
        if (unit.handler != null
                && available.containsKey(unit.handler)
                && (town.watch.handler(unit.handler) || !town.watch.handler(first)))
            return available.remove(unit.handler);
        return available.remove(first);
    }

    private String process(ServerLevel level, Kind kind) {
        if (count(kind) >= target(kind) || kind == Kind.DOG && !town.has(BuildingType.BARRACKS)) {
            if (orders.remove(kind) != null) dirty(level);
            return count(kind) >= target(kind) ? "ready" : "barracks";
        }
        var order = orders.get(kind);
        if (order == null) {
            String missing = "site";
            for (Building site : town.buildingsOf(kind.site)) {
                if (!BuildingScanner.contentsLoaded(level, site)
                        || !ProfessionBuildings.equipped(level, site)) continue;
                missing = "worker";
                var vendor = worker(site, kind);
                if (vendor == null) continue;
                UUID wolf = null;
                if (kind == Kind.DOG) {
                    missing = "wolf";
                    for (var animal : BuyPetGoal.forSale(level, site)) {
                        if (animal instanceof Wolf
                                && animal.getHealth() >= animal.getMaxHealth()
                                && !vendor.animalTaken(animal)) {
                            wolf = animal.getUUID();
                            break;
                        }
                    }
                    if (wolf == null) continue;
                }
                int price = kind == Kind.DOG ? DOG_PRICE : ForgeStock.price(level, site);
                if (town.economy.discretionaryCash(level) < price) return "budget";
                orders.put(kind, new DefenseOrder(kind, site.framePos.asLong(), price, wolf));
                dirty(level);
                return "accepted";
            }
            return missing;
        }
        var site = town.buildings.get(order.site);
        if (site == null || site.type != kind.site || kind == Kind.DOG && !site.sellAnimals) {
            orders.remove(kind);
            dirty(level);
            return "site";
        }
        if (!BuildingScanner.contentsLoaded(level, site)) return "unloaded";
        var vendor = worker(site, kind);
        if (vendor == null || !present(vendor, site) || !ProfessionBuildings.equipped(level, site))
            return "worker";
        if (kind == Kind.DOG) {
            if (!(level.getEntity(order.wolf) instanceof Wolf dog)
                    || !Stock.isVillageStock(dog)
                    || !site.ownsPointsAt(dog.blockPosition())
                    || !dog.isAlive()) {
                orders.remove(kind);
                dirty(level);
                return "wolf";
            }
            if (!BuyPetGoal.forSale(level, site).contains(dog)
                    || dog.getHealth() < dog.getMaxHealth()) return "wolf";
            if (!advance(level, order)) return "training";
            var position = findSpace(level, site.outsidePos(), dog);
            if (position == null) return "space";
            if (!pay(level, vendor, order)) return "budget";
            Husbandry.release(level, dog);
            dog.setTame(true, true);
            dog.setOwnerUUID(town.id);
            // The vanilla collar setter is private. Round-trip its saved state once on handover.
            var appearance = new CompoundTag();
            dog.addAdditionalSaveData(appearance);
            appearance.putByte("CollarColor", (byte) DyeColor.BLUE.getId());
            dog.readAdditionalSaveData(appearance);
            dog.setOrderedToSit(false);
            dog.setInSittingPose(false);
            dog.moveTo(position.x, position.y, position.z, dog.getYRot(), 0);
            dog.setCustomName(Text.t("village.defense.name." + Math.floorMod(serial++, 8)));
            register(level, dog, kind);
        } else {
            var stock = new ForgeStock(level, town, site, vendor);
            if (!stock.plan(ForgeStock.IRON, true)) return "supplies";
            if (!advance(level, order)) return "assembly";
            IronGolem golem = EntityType.IRON_GOLEM.create(level);
            if (golem == null) return "space";
            var position = findSpace(level, site.outsidePos(), golem);
            if (position == null) return "space";
            golem.setPlayerCreated(true);
            golem.moveTo(position.x, position.y, position.z, 0, 0);
            if (!level.addFreshEntity(golem)) return "space";
            if (!pay(level, vendor, order)) {
                golem.discard();
                return "budget";
            }
            stock.consume();
            register(level, golem, kind);
        }
        return "ready";
    }

    private static void dirty(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
    }

    private boolean advance(ServerLevel level, DefenseOrder order) {
        if (order.worked < order.kind.duration) dirty(level);
        return order.advance(PERIOD);
    }

    private boolean pay(ServerLevel level, TownsfolkEntity vendor, DefenseOrder order) {
        paying = order;
        try {
            return town.economy.payDefense(level, vendor, order.amount);
        } finally {
            paying = null;
        }
    }

    private @Nullable Vec3 findSpace(ServerLevel level, BlockPos entrance, Mob mob) {
        for (BlockPos point : BlockPos.withinManhattan(entrance, 4, 1, 4)) {
            if (!LoadedChunks.contains(level, point) || !VillageWatch.isOutdoor(town, point))
                continue;
            var stand = Passages.stand(level, point, mob.getBbWidth(), mob.getBbHeight());
            if (stand == null
                    || !level.noCollision(
                            mob, mob.getDimensions(mob.getPose()).makeBoundingBox(stand))) continue;
            if (level.getEntities(
                            mob,
                            mob.getDimensions(mob.getPose()).makeBoundingBox(stand),
                            LivingEntity.class::isInstance)
                    .isEmpty()) return stand;
        }
        return null;
    }

    private void register(ServerLevel level, Mob mob, Kind kind) {
        mob.setPersistenceRequired();
        mob.getPersistentData().putUUID(OWNER, town.id);
        var unit = new Unit(kind);
        if (kind == Kind.DOG) unit.dogId = dogId(mob.getUUID(), 0);
        units.put(mob.getUUID(), unit);
        orders.remove(kind);
        town.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t(
                        kind == Kind.DOG ? "village.defense.trained" : "village.defense.built",
                        mob.getDisplayName()));
        dirty(level);
    }

    private void tendDog(ServerLevel level, Wolf dog, Unit unit) {
        long today = Calendar.day(level);
        var barracks = town.nearest(BuildingType.BARRACKS, dog.blockPosition());
        if (barracks == null
                || !BuildingScanner.contentsLoaded(level, barracks)
                || !dog.blockPosition().closerThan(barracks.outsidePos(), 12)) return;
        if (unit.fed < today
                || dog.getHealth() < dog.getMaxHealth() && level.getGameTime() >= unit.repairAt) {
            var meat = town.takeFromBuilding(level, barracks, s -> s.is(ItemTags.WOLF_FOOD), 1);
            if (!meat.isEmpty()) {
                dog.heal(6);
                unit.fed = today;
                unit.repairAt = level.getGameTime() + 1200;
                dirty(level);
            }
        }
        if (dog.getItemBySlot(EquipmentSlot.BODY).isEmpty()) {
            var armor = town.takeFromBuilding(level, barracks, s -> s.is(Items.WOLF_ARMOR), 1);
            if (!armor.isEmpty()) {
                dog.setItemSlot(EquipmentSlot.BODY, armor);
                dog.setDropChance(EquipmentSlot.BODY, 0);
            }
        }
    }

    private void repair(ServerLevel level, IronGolem golem, Unit unit) {
        if (golem.getHealth() >= golem.getMaxHealth()
                || level.getGameTime() < unit.repairAt
                || golem.getTarget() != null) return;
        Building site = town.nearest(BuildingType.FORGE, golem.blockPosition());
        if (site == null
                || !BuildingScanner.contentsLoaded(level, site)
                || !golem.blockPosition().closerThan(site.outsidePos(), 10)) return;
        var smith = worker(site, Kind.GOLEM);
        if (smith == null || !present(smith, site)) return;
        var stock = new ForgeStock(level, town, site, smith);
        int price =
                25
                        + VillageEconomy.price(
                                new ItemStack(Items.IRON_INGOT),
                                1,
                                Shops.count(level, site, s -> s.is(Items.IRON_INGOT)));
        if (!stock.plan(1, false) || !town.economy.payDefense(level, smith, price)) return;
        stock.consume();
        golem.heal(25);
        unit.repairAt = level.getGameTime() + 1200;
        dirty(level);
    }

    public void alarm(ServerLevel level, LivingEntity hostile) {
        log.alarm(level, hostile);
    }

    WatchLog log() {
        return log;
    }

    /** Count a full block even when the damage pipeline exits before its post event. */
    public void shieldBlock(ServerLevel level, TownsfolkEntity officer) {
        log.hurt(level, officer, false, true);
    }

    boolean canFight(Mob mob) {
        Unit unit = units.get(mob.getUUID());
        return unit != null
                && !unit.recovering
                && mob.getHealth() > mob.getMaxHealth() * .4f
                && (unit.kind != Kind.DOG || unit.handler != null);
    }

    public void arrest(ServerLevel level) {
        log.arrest(level);
    }

    public void shot(ServerLevel level) {
        log.shot(level);
    }

    public void news(JsonArray news, long day) {
        log.news(news, day);
    }

    void remove(ServerLevel level, UUID id) {
        if (training(id)) orders.remove(Kind.DOG);
        units.remove(id);
        dirty(level);
    }

    /**
     * Returns a snapshot of orders, loaded units and reports without advancing production or
     * debiting the treasury.
     */
    public JsonObject describe(ServerLevel level) {
        var result = new JsonObject();
        for (Kind kind : Kind.values()) {
            String key = kind.name().toLowerCase(Locale.ROOT);
            var order = orders.get(kind);
            result.addProperty(key + "Count", count(kind));
            result.addProperty(key + "Target", target(kind));
            result.addProperty(key + "Auto", (kind == Kind.DOG ? dogTarget : golemTarget) < 0);
            String state = status.get(kind);
            if (state == null) {
                if (target(kind) <= count(kind)) state = "ready";
                else if (kind == Kind.DOG && !town.has(BuildingType.BARRACKS)) state = "barracks";
                else if (!town.has(kind.site)) state = "site";
                else state = order == null ? "checking" : "accepted";
            }
            result.addProperty(key + "Status", state);
            result.addProperty(key + "Cost", order == null ? 0 : order.amount);
            result.addProperty(
                    key + "Progress", order == null ? 0 : 100 * order.worked / kind.duration);
            if (order != null) result.addProperty(key + "Site", order.site);
        }
        var list = new JsonArray();
        for (var entry : units.entrySet()) {
            var unit = entry.getValue();
            var row = new JsonObject();
            row.addProperty("id", entry.getKey().toString());
            row.addProperty("dog", unit.kind == Kind.DOG);
            if (unit.kind == Kind.DOG) {
                row.addProperty("dogId", unit.dogId);
                row.addProperty(
                        "preferred", unit.preferred == null ? "" : unit.preferred.toString());
            }
            row.addProperty("post", unit.post);
            row.addProperty("fed", unit.fed == Calendar.day(level));
            if (unit.handler != null) row.addProperty("handler", unit.handler.toString());
            if (level.getEntity(entry.getKey()) instanceof Mob mob) {
                row.add("name", Text.json(mob.getDisplayName()));
                row.addProperty("health", (int) mob.getHealth());
                row.addProperty("max", (int) mob.getMaxHealth());
            }
            list.add(row);
        }
        result.add("units", list);
        result.addProperty("reserved", reserved());
        log.describe(level, town, result);
        return result;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Dogs", dogTarget);
        tag.putInt("Golems", golemTarget);
        tag.putInt("Serial", serial);
        tag.put("Log", log.save());
        for (var order : orders.values()) tag.put(order.kind.name(), order.save());
        var list = new ListTag();
        units.forEach(
                (id, unit) -> {
                    var row = new CompoundTag();
                    row.putUUID("Id", id);
                    row.putString("Kind", unit.kind.name());
                    if (unit.handler != null) row.putUUID("Handler", unit.handler);
                    if (unit.kind == Kind.DOG) {
                        row.putInt("DogId", unit.dogId);
                        if (unit.preferred != null) row.putUUID("Preferred", unit.preferred);
                    }
                    row.putLong("Post", unit.post);
                    row.putLong("Fed", unit.fed);
                    row.putLong("Care", unit.repairAt);
                    row.putBoolean("Recovering", unit.recovering);
                    list.add(row);
                });
        tag.put("Units", list);
        return tag;
    }

    /**
     * Replaces the roster and open quotes, preserving unit IDs across chunk unloads. Missing target
     * keys select automatic procurement.
     */
    public void load(CompoundTag tag) {
        dogTarget = tag.contains("Dogs") ? Math.clamp(tag.getInt("Dogs"), -1, MAX_UNITS) : -1;
        golemTarget = tag.contains("Golems") ? Math.clamp(tag.getInt("Golems"), -1, MAX_UNITS) : -1;
        serial = tag.getInt("Serial");
        log.load(tag.getCompound("Log"));
        orders.clear();
        units.clear();
        status.clear();
        for (Kind kind : Kind.values()) {
            var order = DefenseOrder.read(kind, tag.getCompound(kind.name()));
            if (order != null) orders.put(kind, order);
        }
        for (Tag item : tag.getList("Units", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) item;
            if (!row.hasUUID("Id")) continue;
            Kind kind;
            try {
                kind = Kind.valueOf(row.getString("Kind"));
            } catch (IllegalArgumentException ex) {
                continue;
            }
            var unit = new Unit(kind);
            if (row.hasUUID("Handler")) unit.handler = row.getUUID("Handler");
            if (kind == Kind.DOG) {
                unit.dogId = dogId(row.getUUID("Id"), row.getInt("DogId"));
                if (row.hasUUID("Preferred")) unit.preferred = row.getUUID("Preferred");
            }
            unit.fed = row.getLong("Fed");
            unit.post = row.getLong("Post");
            unit.repairAt = row.getLong("Care");
            unit.recovering = row.getBoolean("Recovering");
            units.put(row.getUUID("Id"), unit);
        }
    }
}
