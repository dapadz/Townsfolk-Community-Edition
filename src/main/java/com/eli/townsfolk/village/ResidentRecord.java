package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.WorkState;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Last known resident data survives chunk unloads; absence is never treated as death. */
public final class ResidentRecord {
    public UUID id;
    public String name, profession, status;
    public WorkState workState = WorkState.IDLE;
    public boolean female;
    public int skin, level, experience;
    public UUID spouse, mother, father;
    public int childPreference;
    public BlockPos position;
    public long birthDay = TownsfolkEntity.UNKNOWN_BIRTH;
    public long unemployedSince;
    public long roleSince = -1, reliefRestDay = -1;
    // Transient actions such as sleeping do not make someone unavailable for the next morning.
    public boolean unavailable;
    public boolean lacksServiceKit;
    private int[] skills = new int[0];

    public int aptitude(Profession role) {
        return skills.length > Math.max(role.primary.ordinal(), role.secondary.ordinal())
                ? 2 * skills[role.primary.ordinal()] + skills[role.secondary.ordinal()]
                : 0;
    }

    public static ResidentRecord of(TownsfolkEntity f) {
        ResidentRecord r = new ResidentRecord();
        r.id = f.getUUID();
        r.name = f.getFullName();
        r.profession = f.getProfession().key();
        r.female = f.isFemale();
        r.skin = f.getSkin();
        r.level = f.getLevel();
        r.experience = f.getXp();
        r.spouse = f.getSpouse();
        r.mother = f.getMotherId();
        r.father = f.getFatherId();
        r.unavailable =
                f.isChild()
                        || f.isNoAi()
                        || Hospital.onLeave(f)
                        || f.isJailed()
                        || f.isUnderArrest()
                        || f.isSworn()
                        || ResidentRoutine.criticalHunger(f)
                        || Hospital.needsAdmission(f);
        r.lacksServiceKit =
                switch (f.getProfession()) {
                    case GUARD, JAILER -> f.getMainHandItem().isEmpty() && !f.hasTool();
                    default -> false;
                };
        if (f.getProfession() == Profession.UNEMPLOYED || f.getProfession().assignable) {
            var stats = Stat.values();
            r.skills = new int[stats.length];
            for (var stat : stats) r.skills[stat.ordinal()] = f.getStat(stat);
        }
        if (f.isChild() && r.mother != null && r.father != null)
            r.childPreference =
                    f.friendship(r.father)
                            - f.grudge(r.father)
                            - f.friendship(r.mother)
                            + f.grudge(r.mother);
        r.position = f.blockPosition();
        r.birthDay = f.getBirthDay();
        r.status = Text.encode(f.getWorkStatus());
        r.workState = f.getWorkState();
        return r;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putString("name", name);
        t.putString("profession", profession);
        t.putBoolean("female", female);
        t.putInt("skin", skin);
        t.putInt("level", level);
        t.putInt("experience", experience);
        if (spouse != null) t.putUUID("spouse", spouse);
        if (mother != null) t.putUUID("mother", mother);
        if (father != null) t.putUUID("father", father);
        if (childPreference != 0) t.putInt("childPreference", childPreference);
        if (unavailable) t.putBoolean("Unavailable", true);
        if (lacksServiceKit) t.putBoolean("LacksServiceKit", true);
        if (skills.length != 0) t.putIntArray("Skills", skills);
        t.putLong("position", position.asLong());
        t.putLong("birthDay", birthDay);
        t.putBoolean("birthKnown", birthDay != TownsfolkEntity.UNKNOWN_BIRTH);
        t.putLong("unemployedSince", unemployedSince);
        t.putLong("roleSince", roleSince);
        if (reliefRestDay >= 0) t.putLong("reliefRestDay", reliefRestDay);
        t.putString("status", status);
        t.putString("workState", workState.name());
        return t;
    }

    public static ResidentRecord load(CompoundTag t) {
        ResidentRecord r = new ResidentRecord();
        r.id = t.getUUID("id");
        r.name = t.getString("name");
        r.profession = com.eli.townsfolk.entity.Profession.byKey(t.getString("profession")).key();
        r.female = t.getBoolean("female");
        r.skin = t.getInt("skin");
        r.level = t.getInt("level");
        r.experience = t.getInt("experience");
        if (t.hasUUID("spouse")) r.spouse = t.getUUID("spouse");
        if (t.hasUUID("mother")) r.mother = t.getUUID("mother");
        if (t.hasUUID("father")) r.father = t.getUUID("father");
        r.childPreference = t.getInt("childPreference");
        r.unavailable = t.getBoolean("Unavailable");
        r.lacksServiceKit = t.getBoolean("LacksServiceKit");
        r.skills = t.getIntArray("Skills");
        r.position = BlockPos.of(t.getLong("position"));
        r.birthDay = t.contains("birthDay") ? t.getLong("birthDay") : TownsfolkEntity.UNKNOWN_BIRTH;
        if (r.birthDay == -1L && !t.getBoolean("birthKnown"))
            r.birthDay = TownsfolkEntity.UNKNOWN_BIRTH;
        r.reliefRestDay = t.contains("reliefRestDay") ? t.getLong("reliefRestDay") : -1;
        r.roleSince = t.contains("roleSince") ? t.getLong("roleSince") : -1;
        r.unemployedSince = t.getLong("unemployedSince");
        r.status = t.getString("status");
        try {
            r.workState = WorkState.valueOf(t.getString("workState"));
        } catch (IllegalArgumentException ignored) {
        }
        return r;
    }
}
