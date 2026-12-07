package com.eli.townsfolk.village.health;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.hospitality.RentalLedger;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.VillageHiring;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;

/** Payroll covers missed time. A temporary worker never inherits a post, a shop or a home. */
public final class SickLeave {
    private static final String BENEFIT = "townsfolk:sick_pay";
    private final Village town;

    private record Cover(UUID patient, long site, Profession role) {}

    private final Map<UUID, Cover> shifts = new HashMap<>();

    public SickLeave(Village town) {
        this.town = town;
    }

    public boolean isCover(UUID id) {
        return shifts.containsKey(id);
    }

    public void remove(UUID id) {
        shifts.remove(id);
    }

    public void leaving(TownsfolkEntity person) {
        var assignment = shifts.remove(person.getUUID());
        if (assignment != null && person.getProfession() == assignment.role)
            person.reliefShift(Profession.UNEMPLOYED);
    }

    public void pay(TownsfolkEntity patient) {
        if (!(patient.level() instanceof ServerLevel level)
                || !patient.getProfession().isWorker()
                || isCover(patient.getUUID())
                || !Hospital.onLeave(patient)
                || patient.isJailed()
                || patient.isUnderArrest()
                || patient.isChild()
                || patient.isNoAi()
                || town.farms.get(patient.getUUID()) == null
                || ResidentRoutine.scheduled(patient) != Schedule.Activity.WORK) return;
        var workplace = town.buildings.get(town.farms.get(patient.getUUID()).building());
        if (workplace == null || !patient.getProfession().worksAt(workplace.type)) return;
        long day = Calendar.day(level);
        var data = patient.getPersistentData();
        var pay = data.getCompound(BENEFIT);
        long now = level.getGameTime();
        if (pay.contains("Day") && (pay.getLong("Day") > day || pay.getLong("Last") >= now)) return;
        if (!pay.contains("Day") || pay.getLong("Day") != day) {
            pay = new CompoundTag();
            pay.putLong("Day", day);
        }
        int shift = ResidentRoutine.paidShiftTicks(patient, town);
        int ticks = Math.min(20, shift - pay.getInt("Ticks"));
        if (ticks <= 0) return;
        // Two, three or four quarters of the configured maximum, paid only for time missed.
        int weight =
                switch (Hospital.stage(patient)) {
                    case 3 -> 4;
                    case 2 -> 3;
                    default -> 2;
                };
        long amount =
                (long) TownsfolkConfig.serviceRate(patient.getProfession())
                        * TownsfolkConfig.sickPay()
                        * weight
                        * ticks;
        long total = amount + pay.getLong("Fraction");
        long divisor = shift * 400L;
        pay.putLong("Last", now);
        pay.putLong("Fraction", total % divisor);
        pay.putInt("Ticks", pay.getInt("Ticks") + ticks);
        data.put(BENEFIT, pay);
        if (total < divisor) return;
        int available =
                Math.min(town.economy.publicCash(level), Integer.MAX_VALUE - patient.getPurse());
        int payment =
                town.withdraw(
                        level,
                        Math.clamp(total / divisor, 0, Math.max(0, available)),
                        BookAccounts.Flow.WAGES,
                        false);
        if (payment > 0) {
            patient.credit(payment);
            pay.putInt("Paid", pay.getInt("Paid") + payment);
            VillageSavedData.get(level).setDirty();
        }
    }

    public static int paidToday(TownsfolkEntity patient) {
        var pay = patient.getPersistentData().getCompound(BENEFIT);
        return pay.getLong("Day") == Calendar.day(patient.level()) ? pay.getInt("Paid") : 0;
    }

    // No weapons, private counters, clinical qualifications, licences or custodial keys.
    private static boolean supported(Profession role) {
        return switch (role) {
            case FARMER,
                    BAKER,
                    CHEF,
                    MILLER,
                    GARDENER,
                    GUARD_COOK,
                    BATH_ATTENDANT,
                    GROOM,
                    CHURCH_ATTENDANT,
                    GROUNDSKEEPER,
                    NANNY ->
                    true;
            default -> false;
        };
    }

    private boolean needed(ServerLevel level, Cover post) {
        var assigned = town.farms.get(post.patient);
        var site = town.buildings.get(post.site);
        if (site == null
                || assigned == null
                || assigned.building() != post.site
                || !post.role.worksAt(site.type)
                || !town.roster.containsKey(post.patient)
                || !TownsfolkConfig.sickCover()) return false;
        if (level.getEntity(post.patient) instanceof TownsfolkEntity owner) {
            return owner.isAlive() && owner.getProfession() == post.role && Hospital.onLeave(owner);
        }
        // Unloaded is not a recovery. Reconcile against the real worker at the next review.
        return town.roster.get(post.patient).profession.equals(post.role.key());
    }

    public void review(ServerLevel level) {
        for (var entry : Map.copyOf(shifts).entrySet()) {
            UUID id = entry.getKey();
            Cover post = entry.getValue();
            if (!(level.getEntity(id) instanceof TownsfolkEntity cover)) continue;
            var assignment = town.farms.get(id);
            if (cover.getProfession() != post.role
                    || assignment != null
                            && (assignment.building() != post.site || !assignment.hired())) {
                // A manual career change takes precedence.
                shifts.remove(id);
            } else {
                if (needed(level, post)
                        && assignment != null
                        && !Hospital.onLeave(cover)
                        && !cover.isJailed()
                        && !cover.isUnderArrest()
                        && cover.getVillage() == town) continue;
                shifts.remove(id);
                town.farms.remove(id);
                town.shifts.remove(id);
                cover.reliefShift(Profession.UNEMPLOYED);
                town.record(
                        Calendar.day(level),
                        VillageEvent.Kind.NOTE,
                        Text.t("village.leave.end", cover.getFullName()));
            }
            VillageSavedData.get(level).setDirty();
        }
        if (!TownsfolkConfig.sickCover()) return;
        for (TownsfolkEntity patient : town.residents()) {
            Profession role = patient.getProfession();
            if (!supported(role)
                    || Hospital.stage(patient) < 2
                    || !patient.isAlive()
                    || patient.isNoAi()
                    || isCover(patient.getUUID())
                    || ResidentRoutine.scheduled(patient) != Schedule.Activity.WORK) continue;
            var job = town.farms.get(patient.getUUID());
            if (job == null) continue;
            Cover post = new Cover(patient.getUUID(), job.building(), role);
            if (!needed(level, post) || shifts.containsValue(post)) continue;
            var b = town.buildings.get(job.building());
            if (!BuildingScanner.contentsLoaded(level, b) || !VillageHiring.equipped(level, b))
                continue;
            if (VillagePayroll.service(role)
                    && town.economy.publicCash(level) < VillagePayroll.rate(role)) continue;
            boolean covered =
                    town.residents().stream()
                            .anyMatch(
                                    f ->
                                            f != patient
                                                    && f.getProfession() == role
                                                    && !Hospital.onLeave(f)
                                                    && !f.isJailed()
                                                    && !f.isNoAi()
                                                    && ResidentRoutine.phase(f)
                                                            == Schedule.Activity.WORK
                                                    && town.farms.get(f.getUUID()) != null
                                                    && town.farms.get(f.getUUID()).building()
                                                            == job.building());
            if (covered) continue;
            TownsfolkEntity substitute =
                    town.residents().stream()
                            .filter(town.hiring::canCover)
                            .max(
                                    Comparator.comparingInt(
                                            f ->
                                                    2 * f.getStat(role.primary)
                                                            + f.getStat(role.secondary)))
                            .orElse(null);
            if (substitute == null) continue;
            shifts.put(substitute.getUUID(), post);
            town.farms.assignHire(substitute.getUUID(), job.building());
            substitute.reliefShift(role);
            town.record(
                    Calendar.day(level),
                    VillageEvent.Kind.NOTE,
                    Text.t(
                            "village.leave.begin",
                            substitute.getFullName(),
                            patient.getFullName(),
                            RentalLedger.name(b)));
            VillageSavedData.get(level).setDirty();
        }
    }

    public ListTag save() {
        var list = new ListTag();
        shifts.forEach(
                (id, post) -> {
                    var tag = new CompoundTag();
                    tag.putUUID("Cover", id);
                    tag.putUUID("Worker", post.patient);
                    tag.putLong("Site", post.site);
                    tag.putString("Role", post.role.key());
                    list.add(tag);
                });
        return list;
    }

    public void load(ListTag list) {
        shifts.clear();
        for (var raw : list) {
            var tag = (CompoundTag) raw;
            var role = Profession.byKey(tag.getString("Role"));
            if (supported(role) && tag.hasUUID("Cover") && tag.hasUUID("Worker"))
                shifts.put(
                        tag.getUUID("Cover"),
                        new Cover(tag.getUUID("Worker"), tag.getLong("Site"), role));
        }
    }
}
