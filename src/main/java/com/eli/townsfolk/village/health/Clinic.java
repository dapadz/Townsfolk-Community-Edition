package com.eli.townsfolk.village.health;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/**
 * Per-hospital policy. All sums use hundredths of an emerald, and only completed services are
 * booked.
 */
public final class Clinic {
    public static final int FREE = 0, PAID = 1, MIXED = 2;
    public static final int MODE = 0,
            SHARE = 1,
            CHILD = 2,
            ELDER = 3,
            POOR = 4,
            URGENT = 5,
            EMPLOYER = 6,
            EXAM = 7,
            FOLLOW = 8,
            VISIT = 9,
            ORDINARY = 10,
            TRAUMA = 11,
            DAY = 12,
            COMPLEX = 13;
    private static final int[] DEFAULTS = {MIXED, 50, 1, 1, 0, 1, 1, 25, 10, 50, 50, 100, 100, 200};
    private final int[] settings = DEFAULTS.clone();
    private final TreeMap<Long, long[]> accounts = new TreeMap<>();
    private static final int EXAMS = 0,
            HOME = 1,
            DOSES = 2,
            NIGHTS = 3,
            PATIENT = 4,
            CITY = 5,
            COMPANY = 6,
            WRITTEN_OFF = 7,
            MEALS = 8,
            COLUMNS = 9;

    public int get(int field) {
        return settings[field];
    }

    public boolean configure(long field, long value) {
        if (field < 0
                || field >= settings.length
                || value < 0
                || value
                        > (field == MODE ? MIXED : field == SHARE ? 100 : field < EXAM ? 1 : 10000))
            return false;
        settings[(int) field] = (int) value;
        return true;
    }

    private boolean enabled(int field) {
        return settings[field] != 0;
    }

    public int subsidy(int total, boolean child, boolean elder, boolean poor, boolean emergency) {
        if (get(MODE) == FREE
                || child && enabled(CHILD)
                || elder && enabled(ELDER)
                || poor && enabled(POOR)
                || emergency && enabled(URGENT)) return total;
        return get(MODE) == PAID ? 0 : (int) ((long) total * get(SHARE) / 100);
    }

    private long[] today(long day) {
        accounts.headMap(day - 6, false).clear();
        return accounts.computeIfAbsent(day, ignored -> new long[COLUMNS]);
    }

    public void fed(ServerLevel level) {
        today(Calendar.day(level))[MEALS]++;
        VillageSavedData.get(level).setDirty();
    }

    /**
     * Empty dose means an examination only. No route, reservation or cancelled approach can debit a
     * patient.
     */
    public boolean visit(TownsfolkEntity staff, TownsfolkEntity patient, ItemStack dose) {
        ServerLevel level = (ServerLevel) staff.level();
        Village town = staff.getVillage();
        long now = level.getGameTime(), day = Calendar.day(level);
        var record = patient.patientRecord;
        if (Hospital.needsCare(patient) && record.diagnosis == Diagnosis.NONE) record.sync(patient);
        boolean emergency = Hospital.urgent(patient);
        boolean exam = record.needsExam(now);
        boolean ward = Hospital.ward(patient) != null;
        boolean home = !ward && record.queue == null;
        boolean stay = ward && record.wardDay != day && patient.isSleeping();
        boolean injury = Hospital.condition(patient).injury();
        boolean checkup = !Hospital.needsCare(patient);
        int medicine = dose.isEmpty() ? 0 : Math.max(0, Economy.base(dose));
        int services =
                (exam ? get(record.examined() || record.postReview(now) ? FOLLOW : EXAM) : 0)
                        + (home && exam ? get(VISIT) : 0)
                        + (stay ? get(DAY) : 0)
                        + (dose.isEmpty()
                                ? 0
                                : get(emergency ? COMPLEX : injury ? TRAUMA : ORDINARY));
        int total = services + medicine;
        int shared = town.families.balance(patient.getUUID());
        long cash = (long) shared + patient.spendable();
        var workplace =
                injury && enabled(EMPLOYER) && record.employer != Long.MIN_VALUE
                        ? town.buildings.get(record.employer)
                        : null;
        var sponsor = workplace == null ? null : Shops.keeper(town, workplace);
        if (sponsor == patient) sponsor = null;
        int employer = sponsor == null ? 0 : Math.min(total, sponsor.spendable());
        int subsidy =
                workplace != null
                        ? total - employer
                        : subsidy(
                                total,
                                patient.isChild(),
                                patient.getProfession() == Profession.PENSIONER,
                                cash < VillageEconomy.FOOD_RESERVE,
                                emergency);
        int due = total - employer - subsidy;

        // Give the patient time to withdraw savings or request a medical loan. Never delay urgent
        // aid.
        if (due > cash && !emergency && !checkup && town.has(BuildingType.BANK)) {
            if (record.quote == 0) {
                record.quote = Math.max(0, due - shared);
                record.quoteUntil = now + 1200;
            }
            if (now < record.quoteUntil) return false;
        }
        record.quote = 0;
        int personal = town.families.payMeal(patient.getUUID(), patient, (int) Math.min(cash, due));
        if (sponsor != null) employer = sponsor.spend(employer);
        // The town already funds salaries and pharmacy purchases. The exempt part of a bill
        // is care provided in kind, not a payment from the treasury to itself.
        town.economy.services.care(level, this, staff, personal + employer, medicine);

        long[] row = today(day);
        row[PATIENT] += personal;
        row[CITY] += subsidy;
        row[COMPANY] += employer;
        row[WRITTEN_OFF] += total - subsidy - personal - employer;
        if (exam) {
            row[EXAMS]++;
            if (home) row[HOME]++;
            if (checkup) record.reviewed(day);
            else {
                record.examined = now;
                record.prescribe(patient);
            }
            record.followUp = -1;
        }
        if (stay) {
            record.wardDay = day;
            row[NIGHTS]++;
        }
        if (!dose.isEmpty()) {
            if (ward && emergency) record.observe(patient);
            record.received(patient, dose);
            row[DOSES]++;
        }
        VillageSavedData.get(level).setDirty();
        return true;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putIntArray("Settings", settings.clone());
        var rows = new ListTag();
        accounts.forEach(
                (day, amounts) -> {
                    var row = new CompoundTag();
                    row.putLong("Day", day);
                    row.putLongArray("Amounts", amounts.clone());
                    rows.add(row);
                });
        tag.put("Week", rows);
        return tag;
    }

    public void load(CompoundTag tag) {
        int[] values = tag.getIntArray("Settings");
        for (int i = 0; i < Math.min(values.length, settings.length); i++) configure(i, values[i]);
        accounts.clear();
        for (var entry : tag.getList("Week", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            accounts.put(row.getLong("Day"), Arrays.copyOf(row.getLongArray("Amounts"), COLUMNS));
            if (accounts.size() > 7) accounts.pollFirstEntry();
        }
    }

    public void describe(ServerLevel level, Village town, Building site, JsonObject out) {
        long today = Calendar.day(level);
        long[] week = new long[COLUMNS];
        for (var row : accounts.subMap(today - 6, true, today, true).values())
            for (int i = 0; i < COLUMNS; i++) week[i] += row[i];
        var data = new JsonObject();
        var config = new JsonArray();
        for (int value : settings) config.add(value);
        data.add("settings", config);
        var stats = new JsonArray();
        for (long value : week) stats.add(value);
        data.add("week", stats);
        var patients = new JsonArray();
        var staff = new JsonArray();
        int calls = 0, home = 0, queue = 0;
        for (var resident : town.residents()) {
            var id = resident.getUUID();
            if (Hospital.clinician(resident.getProfession())
                    || resident.getProfession() == Profession.APOTHECARY) {
                if (Hospital.attached(town, site, resident))
                    staff.add(
                            Text.row(
                                    id.toString(),
                                    resident.getFullName(),
                                    resident.getProfession().displayName(resident.isFemale()),
                                    resident.getWorkStatus()));
            }
            var record = resident.patientRecord;
            if (!Hospital.needsCare(resident)
                    && record.queue == null
                    && !Hospital.underObservation(resident)) continue;
            var ward = Hospital.ward(resident);
            if (ward != null
                    ? !site.beds.contains(ward)
                    : record.queue != null
                            ? !site.framePos.equals(record.queue)
                            : Hospital.closest(town, resident) != site) continue;
            boolean assigned = record.requesting(level.getGameTime());
            if (assigned) calls++;
            if (record.queue != null) queue++;
            else if (ward == null) home++;
            if (patients.size() >= 80) continue;
            var caller =
                    assigned
                                    && level.getEntity(record.attendant)
                                            instanceof TownsfolkEntity attendant
                            ? attendant.getFullName()
                            : "";
            patients.add(
                    Text.row(
                            id.toString(),
                            resident.getFullName(),
                            Hospital.condition(resident).label(),
                            Hospital.stage(resident),
                            ward != null ? "ward" : record.queue != null ? "queue" : "home",
                            caller));
        }
        data.addProperty("calls", calls);
        data.addProperty("home", home);
        data.addProperty("queue", queue);
        data.add("patients", patients);
        data.add("staff", staff);
        if (BuildingScanner.contentsLoaded(level, site)) {
            var stock = new JsonArray();
            for (var recipe : Pharmacy.recipes())
                stock.add(
                        Text.row(
                                recipe.result().getDescription(),
                                Shops.chests(level, site).stream()
                                        .mapToInt(
                                                c ->
                                                        WorkSupplies.count(
                                                                c, s -> s.is(recipe.result())))
                                        .sum()));
            data.add("stock", stock);
            int count =
                    Shops.chests(level, site).stream()
                            .mapToInt(c -> WorkSupplies.count(c, Hospital::medicine))
                            .sum();
            data.addProperty("count", count);
            data.addProperty("days", week[DOSES] == 0 ? -1 : (int) (7L * count / week[DOSES]));
            data.addProperty(
                    "food",
                    Shops.chests(level, site).stream()
                            .mapToInt(c -> WorkSupplies.count(c, VillageEconomy::meal))
                            .sum());
        }
        out.add("clinic", data);
    }
}
