package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.venue.TableCompany;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Arranges a social visit to another member of the village. */
public final class NeighbourGoal extends TownsfolkGoal {
    private static final double SEARCH = 24.0;
    private static final int COOL = 12;
    private NeighbourGoal.Errand errand = NeighbourGoal.Errand.FEED;
    private @Nullable TownsfolkEntity other;
    private int retry;
    private int ticks;
    private boolean done;

    public NeighbourGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        this.retry = 80;
        if (this.folk.isChild()
                || this.folk.isSleeping()
                || this.folk.isChatting()
                || this.folk.isJailed()
                || this.folk.isUnderArrest()
                || this.folk.getTradingPlayer() != null) {
            return false;
        }

        if (this.folk.isIll()) {
            return false;
        }

        if (Events.current(this.folk) != null) {
            return false;
        }

        Village village = this.village();
        if (village != null && this.folk.isResident()) {
            var entitiesOfClass =
                    this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    this.folk.getBoundingBox().inflate(24.0),
                                    resident ->
                                            resident != this.folk
                                                    && resident.isAlive()
                                                    && resident.isResident()
                                                    && resident.getVillage() == village
                                                    && !resident.isChatting()
                                                    && (!resident.isSleeping() || resident.isIll())
                                                    && !resident.isJailed()
                                                    && !resident.isUnderArrest());
            if (entitiesOfClass.isEmpty()) {
                this.retry = 400;
                return false;
            }

            if (this.pickSick(village, entitiesOfClass)) {
                return true;
            }

            if (!this.phase().isSocial()) {
                return false;
            }

            entitiesOfClass.removeIf(LivingEntity::isSleeping);
            if (entitiesOfClass.isEmpty()) {
                this.retry = 400;
                return false;
            }

            if (this.pickFeed(entitiesOfClass)) {
                return true;
            }

            if (this.pickLend(entitiesOfClass)) {
                return true;
            }

            if (this.pickCondole(village, entitiesOfClass)) {
                return true;
            }

            if (this.pickTeach(entitiesOfClass)) {
                return true;
            }

            if (this.pickMakeUp(entitiesOfClass)) {
                return true;
            }

            if (this.pickArgue(entitiesOfClass)) {
                return true;
            }

            this.retry = 300;
            return false;
        } else {
            return false;
        }
    }

    private boolean pickFeed(List<TownsfolkEntity> residents) {
        if (this.folk.rationCount() <= 3) {
            return false;
        }

        Personality personality = this.folk.getPersonality();
        if (personality == Personality.THRIFTY && this.folk.getRandom().nextFloat() < 0.7F) {
            return false;
        }

        for (TownsfolkEntity other : residents) {
            if (other.isHungry()) {
                this.other = other;
                this.errand = NeighbourGoal.Errand.FEED;
                return true;
            }
        }

        return false;
    }

    private boolean pickSick(Village village, List<TownsfolkEntity> residents) {
        long day = Calendar.day(this.level());
        boolean enabled = this.folk.getProfession() == Profession.PRIEST;
        if (!enabled && !this.phase().isSocial()) {
            return false;
        }

        for (TownsfolkEntity other : residents) {
            if (other.isIll()
                    && other.getTendedToday(day) < (enabled ? 4 : 3)
                    && (enabled || Events.close(village, this.folk, other))
                    && !other.alreadyCalled(this.folk.getUUID(), day)) {
                this.other = other;
                this.errand = NeighbourGoal.Errand.CALL_ON_SICK;
                return true;
            }
        }

        return false;
    }

    private boolean pickLend(List<TownsfolkEntity> residents) {
        for (TownsfolkEntity other : residents) {
            if (other.getThought() == Thought.NEEDS_TOOL && !other.hasTool()) {
                ToolKind toolKind = WorkGoals.toolFor(other.getProfession());
                if (toolKind != ToolKind.NONE && this.folk.inventoryHas(toolKind::matches)) {
                    this.other = other;
                    this.errand = NeighbourGoal.Errand.LEND;
                    return true;
                }
            }
        }

        return false;
    }

    private boolean pickCondole(Village village, List<TownsfolkEntity> residents) {
        if (Text.isEmpty(village.funeralFor)) {
            return false;
        }

        long day = Calendar.day(this.level());
        if (day - village.funeralDay > 3L) {
            return false;
        }

        for (TownsfolkEntity other : residents) {
            if (village.funeralMourners.contains(other.getUUID()) && other.getHappiness() <= 50) {
                this.other = other;
                this.errand = NeighbourGoal.Errand.CONDOLE;
                return true;
            }
        }

        return false;
    }

    private boolean pickTeach(List<TownsfolkEntity> residents) {
        Profession profession = this.folk.getProfession();
        boolean enabled =
                profession == Profession.TEACHER
                        || profession == Profession.SCHOLAR
                        || profession == Profession.PRIEST;
        if (!enabled && this.folk.getStat(Stat.INTELLIGENCE) < 12) {
            return false;
        }

        for (TownsfolkEntity other : residents) {
            if (other.isChild()
                    && !(this.folk.getRandom().nextFloat() > (enabled ? 0.7F : 0.25F))) {
                this.other = other;
                this.errand = NeighbourGoal.Errand.TEACH;
                return true;
            }
        }

        return false;
    }

    private boolean pickMakeUp(List<TownsfolkEntity> residents) {
        Personality personality = this.folk.getPersonality();
        boolean enabled =
                personality == Personality.GENEROUS
                        || personality == Personality.CHEERFUL
                        || personality == Personality.DEVOUT;
        if (enabled && !(this.folk.getRandom().nextFloat() > 0.4F)) {
            for (TownsfolkEntity other : residents) {
                if (!other.isChild() && this.soured(other)) {
                    this.other = other;
                    this.errand = NeighbourGoal.Errand.MAKE_UP;
                    return true;
                }
            }

            return false;
        } else {
            return false;
        }
    }

    private boolean pickArgue(List<TownsfolkEntity> residents) {
        Personality personality = this.folk.getPersonality();
        float factor =
                personality == Personality.GRUMPY
                        ? 0.5F
                        : (personality == Personality.BOLD ? 0.25F : 0.08F);
        if (this.folk.getHappiness() < 40) {
            factor += 0.15F;
        }

        if (this.folk.getRandom().nextFloat() > factor) {
            return false;
        }

        for (TownsfolkEntity other : residents) {
            if (!other.isChild()
                    && this.soured(other)
                    && !other.getUUID().equals(this.folk.getSpouse())) {
                this.other = other;
                this.errand = NeighbourGoal.Errand.ARGUE;
                return true;
            }
        }

        return false;
    }

    private boolean soured(TownsfolkEntity resident) {
        int count = this.folk.friendship(resident.getUUID());
        int quantity = resident.friendship(this.folk.getUUID());
        return folk.grudge(resident.getUUID()) > 0
                || resident.grudge(folk.getUUID()) > 0
                || count < 12 && quantity < 12 && (count > 0 || quantity > 0);
    }

    @Override
    public boolean canContinueToUse() {
        return !this.done
                && this.other != null
                && this.other.isAlive()
                && !other.isChatting()
                && !other.isJailed()
                && !other.isUnderArrest()
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest()
                && (phase().isSocial()
                        || errand == Errand.CALL_ON_SICK
                                && folk.getProfession() == Profession.PRIEST)
                && !this.folk.isSleeping()
                && (this.errand == NeighbourGoal.Errand.CALL_ON_SICK || !this.other.isSleeping())
                && this.ticks < 600;
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.done = false;
        this.resetStuck();

        this.folk.setWorkStatus(
                switch (this.errand) {
                    case FEED ->
                            Text.t(
                                    "text.townsfolk.neighbourgoal.taking_food_to_a_neighbour.7275cf");
                    case LEND -> Text.t("text.townsfolk.neighbourgoal.lending_a_tool.2ca702");
                    case ARGUE -> Text.t("text.townsfolk.neighbourgoal.having_words.f80e7b");
                    case MAKE_UP -> Text.t("text.townsfolk.neighbourgoal.making_amends.6ad887");
                    case TEACH ->
                            Text.t("text.townsfolk.neighbourgoal.showing_a_child_something.b249ba");
                    case CONDOLE ->
                            Text.t("text.townsfolk.neighbourgoal.sitting_with_the_bereaved.2a2a6a");
                    case CALL_ON_SICK ->
                            this.folk.getProfession() == Profession.PRIEST
                                    ? Text.t(
                                            "text.townsfolk.neighbourgoal.visiting_the_sick.a4c3c0")
                                    : Text.t(
                                            "text.townsfolk.neighbourgoal.calling_on_a_sick_neighbour.753c00");
                });
        if (this.other != null) {
            this.folk.getNavigation().moveTo(this.other, 0.6);
        }
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.other != null) {
            this.folk.getLookControl().setLookAt(this.other, 30.0F, 30.0F);
            if (SocialiseGoal.together(folk, other, 3)) {
                this.folk.getNavigation().stop();
                if (!this.other.isSleeping()) {
                    this.other.getLookControl().setLookAt(this.folk, 30.0F, 30.0F);
                }

                if (this.ticks % 40 == 0) {
                    if (this.errand != NeighbourGoal.Errand.CALL_ON_SICK
                            && this.other.inRecentScene()) {
                        this.done = true;
                    } else {
                        this.folk.noteScene();
                        this.other.noteScene();
                        switch (this.errand) {
                            case FEED:
                                this.feed();
                                break;
                            case LEND:
                                this.lend();
                                break;
                            case ARGUE:
                                this.argue();
                                break;
                            case MAKE_UP:
                                this.makeUp();
                                break;
                            case TEACH:
                                this.teach();
                                break;
                            case CONDOLE:
                                this.condole();
                                break;
                            case CALL_ON_SICK:
                                this.callOnSick();
                        }

                        this.done = true;
                    }
                }
            } else {
                if (this.folk.getNavigation().isDone() || this.checkStuck(80)) {
                    if (!this.folk.getNavigation().moveTo(this.other, 0.6)
                            || this.stuckTicks > 240) {
                        this.done = true;
                    }

                    this.resetStuck();
                }
            }
        }
    }

    private void callOnSick() {
        if (this.other != null && this.other.isIll()) {
            long day = Calendar.day(this.level());
            boolean enabled = this.folk.getProfession() == Profession.PRIEST;
            int count = enabled ? 14 + this.folk.getStat(Stat.CHARISMA) / 2 : 8;
            if (this.folk.rationCount() > 3 && shareFood(folk, other, 1)) count += 6;

            boolean enabled2 = this.other.tend(count, day, this.folk.getUUID());
            if (enabled2) {
                this.other.addHappiness(8);
                this.folk.addHappiness(enabled ? 4 : 6);
                this.bond(5);
                this.other.remember(
                        Text.t(
                                "text.townsfolk.neighbourgoal.s_sat_with_me_while_i_was_ill.1c8c1f",
                                this.folk.getFullName()));
                if (enabled) {
                    this.folk.addXp(6);
                    this.cheerParticles(ParticleTypes.END_ROD, 8);
                    this.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.7F, 1.1F);
                } else {
                    this.cheerParticles(ParticleTypes.HEART, 5);
                    this.playSound(SoundEvents.VILLAGER_YES, 0.8F, 1.0F);
                }

                if (!this.other.isIll()) {
                    Village village = this.village();
                    if (village != null) {
                        village.record(
                                day,
                                VillageEvent.Kind.NOTE,
                                Text.t(
                                        "text.townsfolk.neighbourgoal.s_is_over_their_illness.7a6f51",
                                        this.other.getFullName()));
                    }
                }
            }
        }
    }

    public static boolean shareFood(TownsfolkEntity donor, TownsfolkEntity recipient, int limit) {
        if (!SocialiseGoal.together(donor, recipient, 3)) return false;
        ItemStack food =
                donor.takeFromInventory(
                        stack ->
                                com.eli.townsfolk.village.economy.VillageEconomy.meal(stack)
                                        && !com.eli.townsfolk.component.ModComponents.isMarked(
                                                stack)
                                        && !com.eli.townsfolk.village.family.HouseholdStorage
                                                .forRestock(stack),
                        limit);
        if (food.isEmpty()) return false;
        int count = food.getCount();
        ItemStack left = recipient.addToInventory(food);
        boolean received = left.getCount() < count;
        if (!left.isEmpty()) left = donor.addToInventory(left);
        if (!left.isEmpty()) donor.spawnAtLocation(left);
        return received;
    }

    private void feed() {
        if (this.other != null) {
            if (this.other.isHungry() && shareFood(folk, other, 2)) {
                this.other.addHappiness(14);
                this.folk.addHappiness(6);
                this.bond(4);
                this.other.remember(
                        Text.t(
                                "text.townsfolk.neighbourgoal.s_brought_me_food_when_i_had_none.59c23e",
                                this.folk.getFullName()));
                this.cheerParticles(ParticleTypes.HEART, 6);
                this.playSound(SoundEvents.VILLAGER_YES, 0.9F, 1.0F);
            }
        }
    }

    private void lend() {
        if (this.other != null) {
            if (!this.other.hasTool()) {
                ToolKind toolKind = WorkGoals.toolFor(this.other.getProfession());
                if (toolKind != ToolKind.NONE) {
                    ItemStack stack = this.folk.takeFromInventory(toolKind::matches, 1);
                    if (!stack.isEmpty()) {
                        this.other.setTool(stack);
                        this.other.clearThought(Thought.NEEDS_TOOL);
                        this.other.setWorkStatus(Component.empty());
                        this.other.addHappiness(16);
                        this.folk.addHappiness(8);
                        this.bond(6);
                        this.other.remember(
                                Text.t(
                                        "text.townsfolk.neighbourgoal.s_lent_me_a_tool_when_i_couldn_t_work.8250a1",
                                        this.folk.getFullName()));
                        this.cheerParticles(ParticleTypes.HAPPY_VILLAGER, 8);
                        this.playSound(SoundEvents.VILLAGER_YES, 0.9F, 1.1F);
                    }
                }
            }
        }
    }

    private void argue() {
        if (this.other != null) {
            this.folk.swing(InteractionHand.MAIN_HAND);
            this.other.swing(InteractionHand.MAIN_HAND);
            this.folk.addGrudge(other.getUUID(), 6);
            this.other.addGrudge(folk.getUUID(), 6);
            this.folk.addHappiness(-8);
            this.other.addHappiness(-10);
            this.folk.addFriendship(this.other.getUUID(), -6);
            this.other.addFriendship(this.folk.getUUID(), -6);
            this.cheerParticles(ParticleTypes.ANGRY_VILLAGER, 8);
            this.playSound(SoundEvents.VILLAGER_NO, 1.0F, 0.9F);
            var message =
                    Text.t(
                            "text.townsfolk.neighbourgoal.s_and_s_had_words_in_the_street.f7ec3e",
                            this.folk.getFullName(),
                            this.other.getFullName());
            this.folk.remember(
                    Text.t(
                            "text.townsfolk.neighbourgoal.i_had_words_with_s_i_m_not_sorry.1024ea",
                            this.other.getFullName()));
            this.other.remember(
                    Text.t(
                            "text.townsfolk.neighbourgoal.s_and_i_had_a_row_everyone_saw.4e8476",
                            this.folk.getFullName()));

            for (TownsfolkEntity resident :
                    this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    this.folk.getBoundingBox().inflate(12.0),
                                    currentResident ->
                                            currentResident != this.folk
                                                    && currentResident != this.other
                                                    && currentResident.isAlive()
                                                    && !currentResident.isSleeping()
                                                    && currentResident.hasLineOfSight(folk)
                                                    && currentResident.hasLineOfSight(other))) {
                resident.remember(
                        Text.t(
                                "text.townsfolk.neighbourgoal.i_saw_s_and_s_going_at_it.4608f9",
                                this.folk.getFolkName(),
                                this.other.getFolkName()));
            }

            Village village = this.village();
            if (village != null) {
                village.record(Calendar.day(this.level()), VillageEvent.Kind.NOTE, message);
            }
        }
    }

    private void makeUp() {
        if (this.other != null) {
            this.folk.addHappiness(6);
            this.other.addHappiness(8);
            this.bond(10);
            TableCompany.reconcile(folk, other);
            this.folk.remember(
                    Text.t(
                            "text.townsfolk.neighbourgoal.i_made_it_up_with_s_at_last.f30fe3",
                            this.other.getFullName()));
            this.other.remember(
                    Text.t(
                            "text.townsfolk.neighbourgoal.s_came_and_apologised_that_took_something.d0ace4",
                            this.folk.getFullName()));
            this.cheerParticles(ParticleTypes.HEART, 5);
            this.playSound(SoundEvents.VILLAGER_CELEBRATE, 0.8F, 1.0F);
        }
    }

    private void teach() {
        if (this.other != null) {
            int amount = 8 + this.folk.getStat(Stat.INTELLIGENCE) / 3;
            this.other.addXp(amount);
            this.other.addHappiness(5);
            this.folk.addHappiness(4);
            this.bond(3);
            this.cheerParticles(ParticleTypes.ENCHANT, 10);
            this.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.6F, 1.4F);
        }
    }

    private void condole() {
        if (this.other != null) {
            this.other.addHappiness(18);
            this.folk.addHappiness(3);
            this.bond(8);
            this.other.remember(
                    Text.t(
                            "text.townsfolk.neighbourgoal.s_sat_with_me_after_the_funeral_i_ll_not_f.810418",
                            this.folk.getFullName()));
            this.cheerParticles(ParticleTypes.HEART, 4);
            this.playSound(SoundEvents.VILLAGER_AMBIENT, 0.6F, 0.8F);
        }
    }

    private void bond(int count) {
        if (this.other != null) {
            this.folk.addFriendship(this.other.getUUID(), count);
            this.other.addFriendship(this.folk.getUUID(), count);
        }
    }

    private void cheerParticles(SimpleParticleType simpleParticleType, int count) {
        if (this.other != null) {
            this.level()
                    .sendParticles(
                            simpleParticleType,
                            this.other.getX(),
                            this.other.getY() + 2.0,
                            this.other.getZ(),
                            count,
                            0.3,
                            0.3,
                            0.3,
                            0.0);
            this.level()
                    .sendParticles(
                            simpleParticleType,
                            this.folk.getX(),
                            this.folk.getY() + 2.0,
                            this.folk.getZ(),
                            count,
                            0.3,
                            0.3,
                            0.3,
                            0.0);
        }
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.other = null;
        this.done = false;
        this.retry = 600 + this.folk.getRandom().nextInt(900);
    }

    private enum Errand {
        FEED,
        LEND,
        ARGUE,
        MAKE_UP,
        TEACH,
        CONDOLE,
        CALL_ON_SICK;
    }
}
