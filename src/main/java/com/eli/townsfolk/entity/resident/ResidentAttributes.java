package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Maps persistent resident skills to vanilla base attributes. Equipment adds its own modifiers. */
public final class ResidentAttributes {
    private ResidentAttributes() {}

    /**
     * A well-trained guard approaches the cap; the weakest recruit still has a useful health pool.
     */
    public static double guardHealth(int vitality, int level, float experience, int baseline) {
        double physical = Math.clamp((vitality - 3) * .65, 0, 4);
        return Math.min(baseline + 12, (baseline + physical + level * .15) * experience);
    }

    /** Recalculating attributes never heals an injured resident. */
    public static void apply(TownsfolkEntity folk) {
        boolean guard = folk.getProfession() == Profession.GUARD;
        int level = folk.getLevel();
        int strength = folk.getStat(Stat.STRENGTH);
        int vitality = folk.getStat(Stat.VITALITY);
        float experience = folk.veterancy();
        double health =
                guard
                        ? guardHealth(vitality, level, experience, TownsfolkConfig.guardHealth())
                        : 14 + vitality * 1.2 + level * .4;
        double speed = .34 + folk.getStat(Stat.AGILITY) * .006;
        double attack =
                guard ? (3.4 + strength * .3 + level * .15) * experience : 1 + strength * .1;
        double armor =
                guard ? Math.min(12, 1 + level * .6 + Math.min(3, folk.getKills() * .03)) : 0;
        folk.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        if (folk.getHealth() > folk.getMaxHealth()) folk.setHealth(folk.getMaxHealth());
        folk.getAttribute(Attributes.MOVEMENT_SPEED)
                .setBaseValue(folk.isChild() ? speed * 1.1 : speed);
        folk.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(attack);
        folk.getAttribute(Attributes.ARMOR).setBaseValue(armor);
    }
}
