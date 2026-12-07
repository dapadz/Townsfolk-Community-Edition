package com.eli.townsfolk.village.health;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Personal medical history is saved with the resident. Unfinished routes are never saved as
 * services rendered.
 */
public final class PatientRecord {
    private record Episode(Diagnosis diagnosis, long start, long end, int peak) {}

    private final ArrayDeque<Episode> history = new ArrayDeque<>();
    Diagnosis diagnosis = Diagnosis.NONE;
    long recuperatingUntil, dressingUntil, observedUntil;
    public boolean awaitingRound;

    public void observe(TownsfolkEntity patient) {
        if (patient.services.hospitalBed == null
                || !patient.getSleepingPos()
                        .filter(patient.services.hospitalBed::equals)
                        .isPresent()) return;
        observedUntil = patient.level().getGameTime() + 800;
        awaitingRound = true;
    }

    public boolean roundDue(long now) {
        return awaitingRound && now < observedUntil && now >= observedUntil - 520;
    }

    long onset = -1, examined = -1, wardDay = -1, lastDose = -1, followUp = -1;
    public long checkup = -1;
    private long reviewAt = -1;
    private int prescribedStage;
    private String administered = "";

    public boolean postReview(long now) {
        return reviewAt >= 0 && now >= reviewAt && now - reviewAt < 24000;
    }

    void prescribe(TownsfolkEntity patient) {
        prescribedStage = Hospital.stage(patient);
    }

    void reviewed(long day) {
        checkup = day;
        reviewAt = -1;
    }

    public void received(TownsfolkEntity patient, ItemStack dose) {
        lastDose = patient.level().getGameTime();
        administered = dose.getItem().getDescriptionId();
        if (Hospital.condition(patient).injury()) dressingUntil = lastDose + 4800;
    }

    public void reviewAfter(TownsfolkEntity patient) {
        if (Hospital.needsCare(patient) && !Hospital.urgent(patient))
            followUp = patient.level().getGameTime() + 1200;
    }

    private long nextSample, lastRest = -1, poorMeal = -1;
    private int peak, wet, heat;
    long employer = Long.MIN_VALUE;

    // Server-only assignments have bounded lifetimes and must be renewed after unloading.
    public BlockPos queue;
    public long waitingSince, retryAfter;

    public boolean quotePending() {
        return quote > 0;
    }

    public UUID attendant;
    public long claimUntil;
    public int quote;
    public long quoteUntil;
    private long requestedAt;

    public boolean reserve(TownsfolkEntity staff) {
        long now = staff.level().getGameTime();
        if (attendant != null && !attendant.equals(staff.getUUID()) && claimUntil > now)
            return false;
        attendant = staff.getUUID();
        claimUntil = now + 1000;
        return true;
    }

    public void release(TownsfolkEntity staff) {
        if (staff.getUUID().equals(attendant)) attendant = null;
    }

    public boolean requesting(long now) {
        return attendant != null && claimUntil > now;
    }

    public boolean examined() {
        return examined >= 0;
    }

    public boolean repeat(long now) {
        return followUp >= 0 && now >= followUp;
    }

    public boolean waitingForFunds(long now) {
        return quote > 0 && now < quoteUntil;
    }

    public boolean needsExam(long now) {
        return !examined() || repeat(now);
    }

    public boolean doctorFirst(long now) {
        if (!needsExam(now)) return false;
        if (requestedAt == 0) requestedAt = now;
        return now - requestedAt < 360;
    }

    public void meal(TownsfolkEntity patient, ItemStack food) {
        var properties = food.get(net.minecraft.core.component.DataComponents.FOOD);
        if (food.is(Items.SUSPICIOUS_STEW)
                || food.is(Items.ROTTEN_FLESH)
                || food.is(Items.POISONOUS_POTATO)
                || food.is(Items.CHICKEN)
                || properties != null
                        && properties.effects().stream()
                                .anyMatch(
                                        effect ->
                                                effect.effect().getEffect().value().getCategory()
                                                        == net.minecraft.world.effect
                                                                .MobEffectCategory.HARMFUL)
                || food.is(Items.PORKCHOP)
                || food.is(Items.BEEF)
                || food.is(Items.MUTTON)
                || food.is(Items.RABBIT)
                || food.is(Items.COD)
                || food.is(Items.SALMON)) poorMeal = patient.level().getGameTime();
    }

    private boolean poorFood(long now) {
        return poorMeal >= 0 && now - poorMeal < 24000;
    }

    private boolean sleepless(long now) {
        return lastRest >= 0 && now - lastRest > 24000;
    }

    /** Existing constitution includes age, vitality, nutrition and happiness. */
    public int resilience(TownsfolkEntity patient) {
        long now = patient.level().getGameTime();
        boolean sheltered =
                patient.getHomeBed() != null
                        || patient.getVillage() != null
                                && patient.getVillage().rentals.rents(patient.getUUID());
        return patient.constitution()
                - (sheltered ? 0 : 6)
                - (sleepless(now) ? 8 : 0)
                - (poorFood(now) ? 10 : 0)
                - Math.min(10, (wet + heat) / 3);
    }

    public void contract(TownsfolkEntity patient, long day) {
        long now = patient.level().getGameTime();
        Diagnosis cause;
        if (poorFood(now)) cause = Diagnosis.POISONING;
        else if (patient.getHunger() < 30) cause = Diagnosis.EXHAUSTION;
        else if (heat >= 10) cause = Diagnosis.HEATSTROKE;
        else if (sleepless(now)) cause = Diagnosis.FATIGUE;
        else if (wet >= 5) cause = Diagnosis.COLD;
        else if (patient.getProfession() == Profession.PENSIONER
                && patient.getRandom().nextBoolean()) cause = Diagnosis.FRAILTY;
        else cause = Calendar.dayOfYear(day) >= 72 ? Diagnosis.FLU : Diagnosis.COLD;
        int penalty = Math.clamp(15 - resilience(patient), 0, 30);
        int score =
                35 + patient.getRandom().nextInt(25) + penalty + (cause == Diagnosis.FLU ? 8 : 0);
        patient.fallIll(score, day);
        begin(patient, cause, day);
    }

    public void injury(TownsfolkEntity patient, DamageSource source) {
        if (!Hospital.needsCare(patient)
                || patient.healthForTriage() >= patient.getMaxHealth() * .65F) return;
        Diagnosis kind =
                source.is(DamageTypes.FALL)
                        ? (Hospital.severity(patient) >= 55 ? Diagnosis.FRACTURE : Diagnosis.BRUISE)
                        : Diagnosis.WOUND;
        if (diagnosis.injury() && kind != Diagnosis.FRACTURE) return;
        begin(patient, kind, Calendar.day(patient.level()));
        Village town = patient.getVillage();
        if (town != null) {
            var assignment = town.farms.get(patient.getUUID());
            var site = assignment == null ? null : town.buildings.get(assignment.building());
            if (site != null
                    && (patient.isWorking()
                            || site.contains(patient.blockPosition())
                                    && ResidentRoutine.scheduled(patient)
                                            == Schedule.Activity.WORK))
                employer = assignment.building();
        }
    }

    private void begin(TownsfolkEntity patient, Diagnosis kind, long day) {
        if (diagnosis != Diagnosis.NONE && diagnosis != kind) finish(day);
        diagnosis = kind;
        reviewAt = -1;
        onset = day;
        peak = Hospital.stage(patient);
    }

    private void finish(long day) {
        if (diagnosis != Diagnosis.NONE) {
            history.addFirst(new Episode(diagnosis, onset, day, peak));
            while (history.size() > 5) history.removeLast();
        }
        diagnosis = Diagnosis.NONE;
        onset = examined = wardDay = lastDose = followUp = -1;
        quote = peak = prescribedStage = 0;
        administered = "";
        requestedAt = 0;
        employer = Long.MIN_VALUE;
        attendant = null;
        queue = null;
    }

    public void sync(TownsfolkEntity patient) {
        if (!(patient.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        long day = Calendar.day(level);
        if (lastRest < 0 || patient.isSleeping()) lastRest = now;
        if (now >= nextSample) {
            nextSample = now + 100;
            var pos = patient.blockPosition();
            float temp = level.getBiome(pos).value().getBaseTemperature();
            boolean outside = level.canSeeSky(pos);
            wet =
                    Math.clamp(
                            wet + (outside && (level.isRainingAt(pos) || temp < .15F) ? 2 : -1),
                            0,
                            120);
            heat = Math.clamp(heat + (outside && level.isDay() && temp > 1.0F ? 2 : -1), 0, 120);
        }
        if (Hospital.needsCare(patient)) {
            if (diagnosis == Diagnosis.NONE) begin(patient, Hospital.condition(patient), day);
            peak = Math.max(peak, Hospital.stage(patient));
            if (day > onset
                    && diagnosis.injury()
                    && diagnosis != Diagnosis.INFLAMMATION
                    && lastDose < 0
                    && !Hospital.bandaged(patient)
                    && com.eli.townsfolk.TownsfolkConfig.illnessEnabled()) {
                diagnosis = Diagnosis.INFLAMMATION;
                patient.fallIll(65, day);
                examined = -1;
            }
        } else if (diagnosis != Diagnosis.NONE) {
            recuperatingUntil = now + (peak >= 3 ? 2400 : 1200);
            if (peak >= 2 && examined() && lastDose >= 0) reviewAt = recuperatingUntil;
            finish(day);
        }
        patient.showHealth(
                Hospital.condition(patient).ordinal()
                        | (Hospital.stage(patient) << 8)
                        | (Hospital.bandaged(patient) ? 1024 : 0)
                        | (Hospital.onLeave(patient) ? 2048 : 0));
        patient.showChart(chart(patient, now));
    }

    private Component chart(TownsfolkEntity patient, long now) {
        var lines = Component.empty();
        if (diagnosis != Diagnosis.NONE) {
            lines.append(
                    Text.t(
                            "village.health.current",
                            diagnosis.label(),
                            Hospital.stage(patient),
                            onset));
            if (examined())
                lines.append("\n")
                        .append(
                                Text.t(
                                        "village.health.prescription",
                                        Pharmacy.indicated(diagnosis, prescribedStage)
                                                .getDescription()));
            if (!administered.isEmpty())
                lines.append("\n")
                        .append(
                                Text.t(
                                        "village.health.received",
                                        Component.translatable(administered)));
            if (followUp >= 0) lines.append("\n").append(Text.t("village.health.followup"));
            if (waitingForFunds(now))
                lines.append("\n").append(Text.t("village.health.needed", Economy.format(quote)));
        } else
            lines.append(
                    recuperatingUntil > now
                            ? Text.t("village.health.recovery")
                            : diagnosis.label());
        int paid = SickLeave.paidToday(patient);
        if (paid > 0) lines.append("\n").append(Text.t("village.leave.paid", Economy.format(paid)));
        if (postReview(now)) lines.append("\n").append(Text.t("village.health.followup"));
        if (Hospital.underObservation(patient))
            lines.append("\n").append(Text.t("village.health.observation"));
        for (var entry : history)
            lines.append("\n")
                    .append(
                            Text.t(
                                    "village.health.previous",
                                    entry.start,
                                    entry.end,
                                    entry.diagnosis.label(),
                                    entry.peak));
        return lines;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("Kind", diagnosis.key());
        tag.putLong("Since", onset);
        tag.putInt("Peak", peak);
        tag.putLong("Rest", lastRest);
        tag.putLong("Food", poorMeal);
        tag.putInt("Heat", heat);
        tag.putInt("Wet", wet);
        tag.putLong("Exam", examined);
        tag.putLong("Dose", lastDose);
        tag.putLong("Follow", followUp);
        tag.putLong("Ward", wardDay);
        tag.putLong("Employer", employer);
        tag.putLong("Recovery", recuperatingUntil);
        tag.putLong("Dressing", dressingUntil);
        tag.putLong("Checkup", checkup);
        tag.putLong("ReviewAt", reviewAt);
        tag.putInt("Prescription", prescribedStage);
        tag.putString("Administered", administered);
        tag.putLong("ObservedUntil", observedUntil);
        tag.putBoolean("Round", awaitingRound);
        var episodes = new ListTag();
        for (var episode : history) {
            var row = new CompoundTag();
            row.putString("Kind", episode.diagnosis.key());
            row.putLong("Since", episode.start);
            row.putLong("Until", episode.end);
            row.putInt("Peak", episode.peak);
            episodes.add(row);
        }
        tag.put("History", episodes);
        return tag;
    }

    public void load(CompoundTag tag) {
        if (!tag.contains("Kind")) return;
        diagnosis = Diagnosis.byName(tag.getString("Kind"));
        onset = tag.getLong("Since");
        peak = tag.getInt("Peak");
        lastRest = tag.getLong("Rest");
        poorMeal = tag.getLong("Food");
        wet = tag.getInt("Wet");
        heat = tag.getInt("Heat");
        examined = tag.getLong("Exam");
        lastDose = tag.getLong("Dose");
        followUp = tag.getLong("Follow");
        wardDay = tag.getLong("Ward");
        employer = tag.getLong("Employer");
        recuperatingUntil = tag.getLong("Recovery");
        dressingUntil = tag.getLong("Dressing");
        checkup = tag.contains("Checkup") ? tag.getLong("Checkup") : -1;
        reviewAt = tag.contains("ReviewAt") ? tag.getLong("ReviewAt") : -1;
        prescribedStage = tag.getInt("Prescription");
        administered = tag.getString("Administered");
        observedUntil = tag.getLong("ObservedUntil");
        awaitingRound = tag.getBoolean("Round");
        history.clear();
        for (var element : tag.getList("History", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) element;
            history.addLast(
                    new Episode(
                            Diagnosis.byName(row.getString("Kind")),
                            row.getLong("Since"),
                            row.getLong("Until"),
                            row.getInt("Peak")));
            if (history.size() == 5) break;
        }
    }
}
