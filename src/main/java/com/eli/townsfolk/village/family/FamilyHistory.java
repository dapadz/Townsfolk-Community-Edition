package com.eli.townsfolk.village.family;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Living people stay in the roster. A confirmed death leaves a genealogy entry, never an entity.
 */
public final class FamilyHistory {
    private final Village village;

    private record Memorial(ResidentRecord person, long day) {}

    private record Separation(UUID a, UUID b, long day, boolean divorce) {}

    private final LinkedHashMap<UUID, Memorial> departed = new LinkedHashMap<>();
    private final List<Separation> separations = new ArrayList<>();
    private final Map<UUID, Long> availableFrom = new HashMap<>();
    // Custody is separate from ancestry. Never replace the biological parents.
    private final Map<UUID, UUID> guardians = new HashMap<>();
    private final Map<UUID, UUID> fostered = new HashMap<>();
    private final Set<UUID> needGuardian = new LinkedHashSet<>();
    private final Map<UUID, Integer> legacies = new HashMap<>();
    private final Map<UUID, ListTag> parcels = new HashMap<>();
    private final Map<UUID, Long> nextDelivery = new HashMap<>();

    public FamilyHistory(Village village) {
        this.village = village;
    }

    public @Nullable UUID uniqueMemorial(String name, long day) {
        UUID result = null;
        for (var entry : departed.values()) {
            if (entry.day != day || !entry.person.name.equals(name)) continue;
            if (result != null) return null;
            result = entry.person.id;
        }
        return result;
    }

    public boolean departed(UUID id) {
        return departed.containsKey(id);
    }

    public long deathDay(UUID id) {
        return departed.containsKey(id) ? departed.get(id).day : -1L;
    }

    public boolean needsGuardian(UUID id) {
        return needGuardian.contains(id);
    }

    public @Nullable ResidentRecord person(@Nullable UUID id) {
        if (id == null) return null;
        Memorial memorial = departed.get(id);
        return memorial != null ? memorial.person : village.roster.get(id);
    }

    private boolean living(@Nullable UUID id) {
        return id != null && !departed.containsKey(id) && village.roster.containsKey(id);
    }

    private static boolean minor(ResidentRecord r) {
        return Profession.byKey(r.profession) == Profession.CHILD;
    }

    private static boolean parent(ResidentRecord r, UUID id) {
        return id.equals(r.mother) || id.equals(r.father);
    }

    private static boolean siblings(ResidentRecord a, ResidentRecord b) {
        return a.mother != null && parent(b, a.mother) || a.father != null && parent(b, a.father);
    }

    private Set<UUID> ancestors(UUID subject, int generations) {
        Set<UUID> seen = new HashSet<>();
        ArrayDeque<UUID> queue = new ArrayDeque<>();
        queue.add(subject);
        while (generations-- > 0 && !queue.isEmpty()) {
            for (int i = queue.size(); i > 0; i--) {
                ResidentRecord r = person(queue.removeFirst());
                if (r == null) continue;
                if (r.father != null && seen.add(r.father)) queue.add(r.father);
                if (r.mother != null && seen.add(r.mother)) queue.add(r.mother);
            }
        }
        return seen;
    }

    /** Direct ancestry at any depth, siblings, aunts/uncles and first cousins. */
    public boolean related(UUID a, UUID b) {
        if (a.equals(b) || a.equals(fostered.get(b)) || b.equals(fostered.get(a))) return true;
        ResidentRecord first = person(a), second = person(b);
        if (first == null || second == null) return false;
        if (parent(first, b) || parent(second, a) || siblings(first, second)) return true;
        if (first.mother == null
                && first.father == null
                && second.mother == null
                && second.father == null) return false;
        return ancestors(a, Integer.MAX_VALUE).contains(b)
                || ancestors(b, Integer.MAX_VALUE).contains(a)
                || !java.util.Collections.disjoint(ancestors(a, 2), ancestors(b, 2));
    }

    boolean canCourt(UUID id, long day) {
        return day >= availableFrom.getOrDefault(id, Long.MIN_VALUE);
    }

    /** Called only for residents who already share, or are being considered for, a unit. */
    public boolean sameHousehold(UUID a, UUID b) {
        if (a.equals(b)) return true;
        ResidentRecord first = person(a), second = person(b);
        if (first == null || second == null) return false;
        if (a.equals(second.spouse) || b.equals(first.spouse)) return true;
        if (first.spouse != null && second.spouse != null) return false;
        if (first.spouse == null
                && (caredBy(first, b) || second.spouse != null && caredBy(first, second.spouse)))
            return true;
        if (second.spouse == null
                && (caredBy(second, a) || first.spouse != null && caredBy(second, first.spouse)))
            return true;
        if (first.spouse != null || second.spouse != null) return false;
        if (guardian(a) != null && guardian(a).equals(guardian(b))) return true;
        if (siblings(first, second) && java.util.Objects.equals(guardian(a), guardian(b)))
            return true;
        // Stepchildren and wards sharing an adult household need not be blood relatives.
        for (UUID id : new UUID[] {first.mother, first.father, guardian(a)}) {
            if (id == null || !caredBy(first, id) || !living(id)) continue;
            var adult = village.roster.get(id);
            if (caredBy(second, id) || adult.spouse != null && caredBy(second, adult.spouse))
                return true;
        }
        return false;
    }

    public @Nullable UUID guardian(UUID child) {
        return guardians.get(child);
    }

    public boolean caredBy(ResidentRecord child, UUID adult) {
        UUID guardian = guardians.get(child.id);
        return guardian != null ? guardian.equals(adult) : parent(child, adult);
    }

    public Set<UUID> dependents(UUID a, @Nullable UUID b) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (ResidentRecord child : village.roster.values()) {
            if (minor(child) && (caredBy(child, a) || b != null && caredBy(child, b)))
                ids.add(child.id);
        }
        return ids;
    }

    /**
     * Optional help during a completed visit. Never draws household funds or the donor's meal
     * allowance.
     */
    public void assistParent(TownsfolkEntity adult, TownsfolkEntity elder) {
        UUID id = elder.getUUID();
        if (adult.isChild()
                || elder.getProfession() != Profession.PENSIONER
                || !id.equals(adult.getMotherId())
                        && !id.equals(adult.getFatherId())
                        && !id.equals(fostered.get(adult.getUUID()))) return;
        int target = VillageEconomy.FOOD_RESERVE;
        long need = (long) target - Math.max(0, elder.getPurse()) - village.families.balance(id);
        if (need <= 0 || adult.grudge(id) >= 20) return;
        int spare = village.economy.tradingCash(adult) - target * 2;
        if (spare <= 0) return;
        int paid = adult.spend((int) Math.min(need, spare));
        if (paid == 0) return;
        elder.credit(paid);
        elder.remember(Text.t("village.family.aid", adult.getFullName(), Economy.format(paid)));
        elder.addFriendship(adult.getUUID(), 2);
    }

    private void separation(UUID a, UUID b, long day, boolean divorce) {
        separations.add(new Separation(a, b, day, divorce));
        if (living(a)) availableFrom.put(a, day + 7);
        if (living(b)) availableFrom.put(b, day + 7);
        if (living(a)) village.roster.get(a).spouse = null;
        if (living(b)) village.roster.get(b).spouse = null;
    }

    /** A tie keeps siblings with the same parent unless a child has a stronger preference. */
    UUID divorce(TownsfolkEntity a, TownsfolkEntity b, long day) {
        UUID first = a.getUUID(), second = b.getUUID();
        int staying = 0;
        for (UUID id : dependents(first, second)) {
            var child = village.roster.get(id);
            if (!caredBy(child, first) || !caredBy(child, second)) {
                staying += caredBy(child, first) ? 1 : -1;
                continue;
            }
            int affinity =
                    a.level() instanceof ServerLevel level
                                    && level.getEntity(id) instanceof TownsfolkEntity kid
                            ? kid.friendship(first)
                                    - kid.grudge(first)
                                    - kid.friendship(second)
                                    + kid.grudge(second)
                            : child.childPreference;
            guardians.put(id, affinity >= 0 ? first : second);
            staying += affinity >= 0 ? 1 : -1;
        }
        separation(first, second, day, true);
        a.widow();
        b.widow();
        a.addHappiness(-12);
        b.addHappiness(-12);
        return staying >= 0 ? second : first;
    }

    /** Restore payments and widowhood when the other spouse was in an unloaded chunk. */
    public void reconcile(TownsfolkEntity folk) {
        UUID id = folk.getUUID();
        if (folk.getSpouse() != null && departed.containsKey(folk.getSpouse())) {
            folk.widow();
            folk.addHappiness(-30);
        }
        if (!folk.isChild()) {
            if (guardians.remove(id) != null) village.families.grown(id);
            needGuardian.remove(id);
        }
        if (!(folk.level() instanceof ServerLevel level)) return;
        Integer due = legacies.remove(id);
        if (due != null) folk.credit(due);
        ListTag items = parcels.get(id);
        if (items == null && due == null) return;
        if (items != null) {
            if (due == null && level.getGameTime() < nextDelivery.getOrDefault(id, 0L)) return;
            for (int i = items.size() - 1; i >= 0; i--) {
                var stack = ItemStack.parseOptional(level.registryAccess(), items.getCompound(i));
                if (stack.isEmpty()) continue;
                var leftover = Village.insert(folk.inventory, stack);
                if (leftover.isEmpty()) items.remove(i);
                else items.set(i, leftover.save(level.registryAccess()));
            }
            if (items.isEmpty()) {
                parcels.remove(id);
                nextDelivery.remove(id);
            } else nextDelivery.put(id, level.getGameTime() + 200);
        }
        VillageSavedData.get(level).setDirty();
    }

    public void creditLater(UUID id, int amount) {
        if (amount > 0) legacies.merge(id, amount, Math::addExact);
    }

    private void addLiving(Set<UUID> group, @Nullable UUID id) {
        if (id != null && living(id)) group.add(id);
    }

    public List<UUID> moneyHeirs(TownsfolkEntity deceased) {
        UUID id = deceased.getUUID();
        if (living(deceased.getSpouse()) && !id.equals(deceased.getSpouse()))
            return List.of(deceased.getSpouse());
        Set<UUID> group = new LinkedHashSet<>();
        for (ResidentRecord r : village.roster.values()) if (parent(r, id)) addLiving(group, r.id);
        for (UUID child : deceased.getChildren()) addLiving(group, child);
        group.remove(id);
        return List.copyOf(group);
    }

    public int unsettledLegacy(UUID id) {
        Integer amount = legacies.remove(id);
        return amount == null ? 0 : amount;
    }

    public List<UUID> heirs(TownsfolkEntity deceased) {
        UUID id = deceased.getUUID();
        Set<UUID> group = new LinkedHashSet<>();
        addLiving(group, deceased.getSpouse());
        for (ResidentRecord r : village.roster.values()) if (parent(r, id)) addLiving(group, r.id);
        for (UUID child : deceased.getChildren()) addLiving(group, child);
        if (group.isEmpty()) {
            addLiving(group, deceased.getMotherId());
            addLiving(group, deceased.getFatherId());
        }
        if (group.isEmpty()) {
            var who = person(id);
            if (who != null)
                for (ResidentRecord r : village.roster.values())
                    if (!r.id.equals(id) && siblings(who, r)) addLiving(group, r.id);
        }
        group.remove(id);
        return List.copyOf(group);
    }

    public void deceased(ServerLevel level, TownsfolkEntity folk, long day, List<UUID> heirs) {
        UUID id = folk.getUUID();
        if (departed.putIfAbsent(id, new Memorial(ResidentRecord.of(folk), day)) != null) return;
        village.families.protectSurvivors(id);
        availableFrom.remove(id);
        guardians.remove(id);
        needGuardian.remove(id);
        if (folk.getSpouse() != null) separation(id, folk.getSpouse(), day, false);

        // Only personal inventory belongs to the estate. Issued equipment and cargo use their own
        // routes.
        var existing = parcels.remove(id);
        nextDelivery.remove(id);
        int index = 0;
        for (var item : folk.inventory.removeAllItems()) {
            if (item.isEmpty()) continue;
            if (heirs.isEmpty()) {
                var rest = village.deposit(level, item);
                if (!rest.isEmpty()) folk.spawnAtLocation(rest);
            } else {
                item.remove(com.eli.townsfolk.component.ModComponents.RESTOCK_OWNER.get());
                parcels.computeIfAbsent(heirs.get(index++ % heirs.size()), key -> new ListTag())
                        .add(item.save(level.registryAccess()));
            }
        }
        if (existing != null)
            for (Tag item : existing) {
                if (heirs.isEmpty()) {
                    var rest =
                            village.deposit(
                                    level,
                                    ItemStack.parseOptional(
                                            level.registryAccess(), (CompoundTag) item));
                    if (!rest.isEmpty()) folk.spawnAtLocation(rest);
                } else
                    parcels.computeIfAbsent(heirs.get(index++ % heirs.size()), key -> new ListTag())
                            .add(item);
            }

        for (ResidentRecord r : village.roster.values()) {
            if (!living(r.id) || !minor(r) || !caredBy(r, id)) continue;
            guardians.remove(r.id);
            UUID other = living(r.mother) ? r.mother : living(r.father) ? r.father : null;
            if (other != null) {
                guardians.put(r.id, other);
                village.families.reunite(r.id);
            } else needGuardian.add(r.id);
        }
        placeOrphans(day);
    }

    /** Prefer a nearby blood relative, then an adult with a home, even when unloaded. */
    void placeOrphans(long day) {
        if (needGuardian.isEmpty()) return;
        for (UUID orphan : List.copyOf(needGuardian)) {
            ResidentRecord child = village.roster.get(orphan);
            if (child == null || !minor(child)) {
                needGuardian.remove(orphan);
                continue;
            }
            var adults =
                    village.roster.values().stream()
                            .filter(
                                    r ->
                                            living(r.id)
                                                    && !minor(r)
                                                    && Profession.byKey(r.profession)
                                                            != Profession.GUARD
                                                    && !r.id.equals(orphan));
            ResidentRecord guardian =
                    adults.min(
                                    Comparator.<ResidentRecord>comparingInt(
                                                    r ->
                                                            siblings(child, r)
                                                                    ? 0
                                                                    : related(orphan, r.id) ? 1 : 2)
                                            .thenComparingInt(
                                                    r -> village.bedOf(r.id) == null ? 1 : 0)
                                            .thenComparingDouble(
                                                    r -> child.position.distSqr(r.position)))
                            .orElse(null);
            if (guardian == null) continue;
            guardians.put(orphan, guardian.id);
            fostered.put(orphan, guardian.id);
            needGuardian.remove(orphan);
            village.families.reunite(orphan);
            village.record(
                    day,
                    VillageEvent.Kind.NOTE,
                    Text.t("village.family.guardianship", child.name, guardian.name));
        }
    }

    private void card(JsonArray list, @Nullable UUID id, String role, long endDay) {
        ResidentRecord r = person(id);
        if (r == null) return;
        var row = new JsonObject();
        row.addProperty("id", r.id.toString());
        row.addProperty("name", r.name);
        row.addProperty("role", role);
        if (r.father != null) row.addProperty("father", r.father.toString());
        if (r.mother != null) row.addProperty("mother", r.mother.toString());
        row.add("label", Text.json(Profession.byKey(r.profession).displayName(r.female)));
        row.addProperty("female", r.female);
        row.addProperty("skin", r.skin);
        if (r.birthDay != TownsfolkEntity.UNKNOWN_BIRTH) row.addProperty("born", r.birthDay);
        if (departed.containsKey(id)) row.addProperty("died", departed.get(id).day);
        if (endDay >= 0) row.addProperty("ended", endDay);
        list.add(row);
    }

    /**
     * Fetch a single branch or an archive page on demand. No historical records in the periodic
     * book refresh.
     */
    public JsonObject branch(UUID id, int page) {
        var out = new JsonObject();
        out.addProperty("treeVillage", village.id.toString());
        out.addProperty("person", id.toString());
        out.addProperty("page", page);
        out.addProperty("pages", Math.ceilDiv(departed.size(), 24));
        var cards = new JsonArray();
        out.add("cards", cards);
        if (page >= 0) {
            departed.sequencedKeySet().reversed().stream()
                    .skip(page * 24L)
                    .limit(24)
                    .forEach(key -> card(cards, key, "grave", -1));
            return out;
        }
        ResidentRecord r = person(id);
        if (r == null) return out;
        if (departed.containsKey(id)) village.parish.describePerson(out, id);
        card(cards, r.mother, "mother", -1);
        card(cards, r.father, "father", -1);
        card(cards, id, "self", -1);
        if (living(id)) card(cards, r.spouse, r.female ? "husband" : "wife", -1);
        for (ResidentRecord relative : village.roster.values()) addRelative(cards, r, relative);
        for (Memorial entry : departed.values()) addRelative(cards, r, entry.person);
        if (fostered.containsKey(id)) card(cards, fostered.get(id), "guardian", -1);
        for (Separation s : separations)
            if (s.a.equals(id) || s.b.equals(id))
                card(cards, s.a.equals(id) ? s.b : s.a, s.divorce ? "divorced" : "bereaved", s.day);
        return out;
    }

    private void addRelative(JsonArray cards, ResidentRecord who, ResidentRecord other) {
        if (who.id.equals(other.id)) return;
        if (parent(other, who.id)) card(cards, other.id, other.female ? "daughter" : "son", -1);
        else if (siblings(who, other))
            card(cards, other.id, other.female ? "sister" : "brother", -1);
        else if (who.id.equals(fostered.get(other.id))) card(cards, other.id, "ward", -1);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var archive = new ListTag();
        departed.values()
                .forEach(
                        memorial -> {
                            var row = memorial.person.save();
                            row.putLong("Died", memorial.day);
                            archive.add(row);
                        });
        tag.put("Departed", archive);
        var past = new ListTag();
        for (Separation s : separations) {
            var row = new CompoundTag();
            row.putUUID("A", s.a);
            row.putUUID("B", s.b);
            row.putLong("Day", s.day);
            row.putBoolean("Divorce", s.divorce);
            past.add(row);
        }
        tag.put("Past", past);
        var queue = new ListTag();
        var ids = new LinkedHashSet<>(availableFrom.keySet());
        ids.addAll(guardians.keySet());
        ids.addAll(fostered.keySet());
        ids.addAll(legacies.keySet());
        ids.addAll(parcels.keySet());
        ids.addAll(needGuardian);
        for (UUID id : ids) {
            var row = new CompoundTag();
            row.putUUID("Id", id);
            if (availableFrom.containsKey(id)) row.putLong("From", availableFrom.get(id));
            if (guardians.containsKey(id)) row.putUUID("Guardian", guardians.get(id));
            if (fostered.containsKey(id)) row.putUUID("Fostered", fostered.get(id));
            if (legacies.containsKey(id)) row.putInt("Legacy", legacies.get(id));
            if (parcels.containsKey(id)) row.put("Items", parcels.get(id).copy());
            if (needGuardian.contains(id)) row.putBoolean("Wait", true);
            queue.add(row);
        }
        tag.put("Pending", queue);
        return tag;
    }

    public void load(CompoundTag tag) {
        for (Tag raw : tag.getList("Departed", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) raw;
            if (!row.hasUUID("id")) continue;
            var r = ResidentRecord.load(row);
            departed.put(r.id, new Memorial(r, row.getLong("Died")));
        }
        for (Tag raw : tag.getList("Past", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) raw;
            if (row.hasUUID("A") && row.hasUUID("B"))
                separations.add(
                        new Separation(
                                row.getUUID("A"),
                                row.getUUID("B"),
                                row.getLong("Day"),
                                row.getBoolean("Divorce")));
        }
        for (Tag raw : tag.getList("Pending", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) raw;
            if (!row.hasUUID("Id")) continue;
            UUID id = row.getUUID("Id");
            if (row.contains("From")) availableFrom.put(id, row.getLong("From"));
            if (row.hasUUID("Guardian")) guardians.put(id, row.getUUID("Guardian"));
            if (row.hasUUID("Fostered")) fostered.put(id, row.getUUID("Fostered"));
            if (row.contains("Legacy")) creditLater(id, row.getInt("Legacy"));
            if (row.contains("Items"))
                parcels.put(id, row.getList("Items", Tag.TAG_COMPOUND).copy());
            if (row.getBoolean("Wait")) needGuardian.add(id);
        }
    }
}
