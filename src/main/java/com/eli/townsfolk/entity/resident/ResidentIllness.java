package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.health.Hospital;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import org.jspecify.annotations.Nullable;

/** Tracks illness severity, daily visits, immunity after recovery and medicine effectiveness. */
public final class ResidentIllness {

    private int sickness;
    private long illSince = Long.MIN_VALUE;
    private long lastTendedDay = Long.MIN_VALUE;
    private int tendedToday;
    private long lastWellDay = Long.MIN_VALUE;
    private final Set<UUID> callers = new HashSet<>();

    public int getSickness() {
        return this.sickness;
    }

    public boolean isIll(TownsfolkEntity folk) {
        return this.sickness >= TownsfolkEntity.ILL_THRESHOLD;
    }

    public boolean isGravelyIll(TownsfolkEntity folk) {
        return this.sickness >= TownsfolkEntity.GRAVE_THRESHOLD;
    }

    public long getIllSince() {
        return this.illSince;
    }

    public int getDaysIll(long time) {
        return this.illSince == Long.MIN_VALUE ? 0 : (int) Math.max(0L, time - this.illSince);
    }

    public void fallIll(TownsfolkEntity folk, int count, long illSince) {
        if (!folk.isIll()) {
            this.sickness = Math.max(30, Math.min(100, count));
            this.illSince = illSince;
            this.tendedToday = 0;
            this.lastTendedDay = Long.MIN_VALUE;
            folk.setWorkStatus(Text.t("text.townsfolk.townsfolkentity.taken_ill.e6916d"));
            folk.think(Thought.SICK, 200);
        }
    }

    public boolean tend(TownsfolkEntity folk, int count, long time) {
        return folk.tend(count, time, null);
    }

    /** Each visitor can help once a day. Later visits have diminishing returns. */
    public boolean tend(TownsfolkEntity folk, int count, long lastTendedDay, @Nullable UUID id) {
        if (!folk.isIll()) {
            return false;
        }

        if (this.lastTendedDay != lastTendedDay) {
            this.lastTendedDay = lastTendedDay;
            this.tendedToday = 0;
            this.callers.clear();
        }

        if (id != null && this.callers.contains(id)) {
            return false;
        }

        if (this.tendedToday >= 4) {
            return false;
        }

        if (id != null) {
            this.callers.add(id);
        }

        int quantity = Math.max(1, count >> this.tendedToday);
        this.tendedToday++;
        this.sickness = Math.max(0, this.sickness - quantity);
        folk.addHappiness(3);
        if (this.sickness < TownsfolkEntity.ILL_THRESHOLD) {
            folk.recover();
        }

        return true;
    }

    public int getTendedToday(long time) {
        return this.lastTendedDay == time ? this.tendedToday : 0;
    }

    public boolean alreadyCalled(UUID id, long time) {
        return this.lastTendedDay == time && this.callers.contains(id);
    }

    public void recover(TownsfolkEntity folk) {
        boolean hadSymptoms = this.illSince != Long.MIN_VALUE;
        this.sickness = 0;
        if (!Hospital.needsAdmission(folk)) Hospital.release(folk);
        this.illSince = Long.MIN_VALUE;
        this.tendedToday = 0;
        this.callers.clear();
        if (hadSymptoms) {
            folk.clearThought(Thought.SICK);
            folk.setWorkStatus(Component.empty());
            folk.addHappiness(8);
            this.lastWellDay = Calendar.day(folk.level());
        }
    }

    public void mend(TownsfolkEntity folk, int count) {
        if (folk.isIll()) {
            this.sickness = Math.max(0, this.sickness - Math.max(1, count));
            if (this.sickness < TownsfolkEntity.ILL_THRESHOLD) {
                folk.recover();
            }
        }
    }

    public boolean worsen(TownsfolkEntity folk, int count) {
        if (!folk.isIll()) {
            return false;
        }

        this.sickness = Math.min(100, this.sickness + Math.max(1, count));
        return this.sickness >= 100;
    }

    public int constitution(TownsfolkEntity folk) {
        int amount = folk.getStat(Stat.VITALITY) * 3;
        if (folk.getHunger() < 35) {
            amount -= 12;
        }

        if (folk.getHappiness() < 30) {
            amount -= 8;
        }

        if (folk.isChild()) {
            amount -= 6;
        }

        if (folk.getAgeDays() > 96) {
            amount -= 6;
        }

        return amount;
    }

    public boolean canCatchSomething(TownsfolkEntity folk, long time) {
        return !folk.isIll()
                && (this.lastWellDay == Long.MIN_VALUE || time - this.lastWellDay >= 6L);
    }

    public static int remedyValue(ItemStack stack) {
        if (stack.is(ModItems.HERBAL_REMEDY.get())) return 45;
        if (stack.is(ModItems.HERBAL_TEA.get())) return 24;
        if (stack.is(ModItems.FEVER_TONIC.get())) return 48;
        if (stack.is(ModItems.BANDAGE.get())) return 28;
        if (stack.is(ModItems.HEALING_SALVE.get())) return 32;
        if (stack.is(ModItems.SPLINT.get())) return 39;
        if (stack.is(ModItems.RECOVERY_BROTH.get())) return 37;
        if (stack.is(ModItems.POTENT_REMEDY.get())) return 72;
        if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            return 100;
        }

        if (stack.is(Items.GOLDEN_APPLE)) {
            return 60;
        }

        if (stack.is(Items.HONEY_BOTTLE)) {
            return 22;
        }

        if (stack.is(Items.GOLDEN_CARROT)) {
            return 20;
        }

        if (stack.is(Items.MILK_BUCKET)) {
            return 18;
        }

        if (stack.is(Items.POTION)
                || stack.is(Items.SPLASH_POTION)
                || stack.is(Items.LINGERING_POTION)) {
            PotionContents potionContents = stack.get(DataComponents.POTION_CONTENTS);
            if (potionContents == null) {
                return 12;
            }

            for (MobEffectInstance mobEffectInstance : potionContents.getAllEffects()) {
                if (mobEffectInstance.getEffect() == MobEffects.HEAL
                        || mobEffectInstance.getEffect() == MobEffects.REGENERATION) {
                    return 70;
                }
            }

            return 12;
        } else if (stack.is(Items.SUSPICIOUS_STEW)) {
            return 16;
        } else {
            return TradeTables.isEdible(stack) ? 8 : 0;
        }
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(TownsfolkEntity folk, CompoundTag tag) {
        tag.putInt("Sickness", this.sickness);
        tag.put("MedicalRecord", folk.patientRecord.save());
        tag.putLong("IllSince", this.illSince);
        tag.putLong("LastTended", this.lastTendedDay);
        tag.putInt("TendedToday", this.tendedToday);
        tag.putLong("LastWell", this.lastWellDay);
    }

    public void load(TownsfolkEntity folk, CompoundTag tag) {
        this.sickness = tag.getInt("Sickness");
        folk.patientRecord.load(tag.getCompound("MedicalRecord"));
        this.illSince = tag.contains("IllSince") ? tag.getLong("IllSince") : Long.MIN_VALUE;
        this.lastTendedDay =
                tag.contains("LastTended") ? tag.getLong("LastTended") : Long.MIN_VALUE;
        this.tendedToday = tag.getInt("TendedToday");
        this.lastWellDay = tag.contains("LastWell") ? tag.getLong("LastWell") : Long.MIN_VALUE;
    }
}
