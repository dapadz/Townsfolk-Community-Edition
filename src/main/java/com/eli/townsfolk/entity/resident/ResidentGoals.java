package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AttendPlayerGoal;
import com.eli.townsfolk.entity.ai.BreakGoal;
import com.eli.townsfolk.entity.ai.DutyGoal;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.EverydayGoal;
import com.eli.townsfolk.entity.ai.FaceTradingPlayerGoal;
import com.eli.townsfolk.entity.ai.OpenGateGoal;
import com.eli.townsfolk.entity.ai.ReturnToVillageGoal;
import com.eli.townsfolk.entity.ai.ShelterGoal;
import com.eli.townsfolk.entity.ai.SwingingOpenDoorGoal;
import com.eli.townsfolk.entity.ai.WeatherGoal;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.entity.ai.farming.HarvestJobGoal;
import com.eli.townsfolk.entity.ai.guard.ArmorySupplyGoal;
import com.eli.townsfolk.entity.ai.guard.GuardGoals;
import com.eli.townsfolk.entity.ai.guard.GuardLunchGoal;
import com.eli.townsfolk.entity.ai.health.CareVisitGoal;
import com.eli.townsfolk.entity.ai.health.OutpatientGoal;
import com.eli.townsfolk.entity.ai.health.SickInBedGoal;
import com.eli.townsfolk.entity.ai.household.BuyComfortGoodsGoal;
import com.eli.townsfolk.entity.ai.household.BuyPetGoal;
import com.eli.townsfolk.entity.ai.household.DecorateHomeGoal;
import com.eli.townsfolk.entity.ai.household.EveningAtHomeGoal;
import com.eli.townsfolk.entity.ai.household.HouseholdStorageGoal;
import com.eli.townsfolk.entity.ai.household.RentRoomGoal;
import com.eli.townsfolk.entity.ai.household.SleepGoal;
import com.eli.townsfolk.entity.ai.justice.ArrestGoal;
import com.eli.townsfolk.entity.ai.justice.CommunityServiceGoal;
import com.eli.townsfolk.entity.ai.justice.CrimeGoal;
import com.eli.townsfolk.entity.ai.justice.InvestigateGoal;
import com.eli.townsfolk.entity.ai.justice.JailGoal;
import com.eli.townsfolk.entity.ai.justice.JailerWorkGoal;
import com.eli.townsfolk.entity.ai.social.AttendSchoolGoal;
import com.eli.townsfolk.entity.ai.social.DonateGoal;
import com.eli.townsfolk.entity.ai.social.FollowNannyGoal;
import com.eli.townsfolk.entity.ai.social.GatherForEventGoal;
import com.eli.townsfolk.entity.ai.social.HobbyGoal;
import com.eli.townsfolk.entity.ai.social.LeisureVisitGoal;
import com.eli.townsfolk.entity.ai.social.MeetUpGoal;
import com.eli.townsfolk.entity.ai.social.NeighbourGoal;
import com.eli.townsfolk.entity.ai.social.ParishWorkGoal;
import com.eli.townsfolk.entity.ai.social.PastimeGoal;
import com.eli.townsfolk.entity.ai.social.PlayTagGoal;
import com.eli.townsfolk.entity.ai.social.RemembranceGoal;
import com.eli.townsfolk.entity.ai.social.SocialiseGoal;
import com.eli.townsfolk.entity.ai.social.StudyGoal;
import com.eli.townsfolk.entity.ai.trade.BankVisitGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.entity.ai.trade.LocalDeliveryGoal;
import com.eli.townsfolk.entity.ai.trade.MerchantBuyGoal;
import com.eli.townsfolk.entity.ai.trade.PublicDeliveryGoal;
import com.eli.townsfolk.entity.ai.trade.StockWorkplaceGoal;
import com.eli.townsfolk.entity.ai.trade.VisitVillageGoal;
import com.eli.townsfolk.entity.ai.work.AcquireToolGoal;
import com.eli.townsfolk.entity.ai.work.ApplyForWorkGoal;
import com.eli.townsfolk.entity.ai.work.ApprenticeGoal;
import com.eli.townsfolk.entity.ai.work.OddJobGoal;
import com.eli.townsfolk.entity.ai.work.RepairEquipmentGoal;
import com.eli.townsfolk.entity.ai.work.StayAtBuildingGoal;
import com.eli.townsfolk.entity.ai.work.TownCrierGoal;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.OddJobs;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import java.util.ArrayList;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;

/** Registers profession-specific AI and releases old goals when a resident changes jobs. */
public final class ResidentGoals {
    private ResidentGoals() {}

    private static void releaseGoals(GoalSelector goalSelector) {
        for (WrappedGoal wrappedGoal : new ArrayList<>(goalSelector.getAvailableGoals())) {
            if (wrappedGoal.isRunning()) {
                try {
                    wrappedGoal.stop();
                } catch (Exception exception) {
                    Townsfolk.LOGGER.warn("Error stopping goal: {}", exception.toString());
                }
            }
        }
    }

    /**
     * Install goals in their original order. Goals with equal priority compete in insertion order,
     * including emergency activities that can interrupt a normal shift.
     */
    public static void install(
            TownsfolkEntity folk,
            GoalSelector actions,
            GoalSelector targets,
            PathNavigation navigation) {
        releaseGoals(actions);
        releaseGoals(targets);
        actions.removeAllGoals(goal -> true);
        targets.removeAllGoals(goal2 -> true);
        navigation.stop();
        Profession profession = folk.getProfession();
        safety(folk, profession, actions, targets);
        if (profession != Profession.VISITOR && profession != Profession.MERCHANT) {
            dailyNeeds(folk, profession, actions);
            community(folk, profession, actions);
            actions.addGoal(7, new ReturnToVillageGoal(folk));
        } else {
            if (profession == Profession.MERCHANT) {
                actions.addGoal(2, new MerchantBuyGoal(folk));
            }

            actions.addGoal(1, new RentRoomGoal(folk));
            actions.addGoal(2, new LeisureVisitGoal(folk));
            actions.addGoal(3, new VisitVillageGoal(folk));
            actions.addGoal(2, new SocialiseGoal(folk));
        }

        actions.addGoal(8, new FaceTradingPlayerGoal(folk));
        actions.addGoal(9, new LookAtPlayerGoal(folk, Player.class, 6.0F));
        actions.addGoal(
                10,
                new WaterAvoidingRandomStrollGoal(folk, 0.6) {
                    @Override
                    public boolean canUse() {
                        return canStroll(folk) && super.canUse();
                    }

                    @Override
                    public boolean canContinueToUse() {
                        return canStroll(folk) && super.canContinueToUse();
                    }
                });
        actions.addGoal(11, new LookAtPlayerGoal(folk, TownsfolkEntity.class, 4.0F, 0.02F));
        actions.addGoal(12, new RandomLookAroundGoal(folk));
    }

    private static int workPriority(Profession profession) {
        return switch (profession) {
            case JAILER -> 1;
            case NURSE, PHYSICIAN, FIREFIGHTER -> 2;
            case NANNY, BOUNCER, JUDGE, TAVERN_KEEPER, DANCER -> 3;
            default -> 5;
        };
    }

    // A delayed route or work scan is not free time. Keep water escape available.
    private static boolean canStroll(TownsfolkEntity folk) {
        if (folk.isInWater()) return true;
        if (folk.isSleeping() || folk.isJailed() || folk.isUnderArrest() || folk.isLeaving())
            return false;
        if (!folk.isResident()) return true;
        if (folk.isHungry() || ResidentRoutine.goHome(folk)) return false;
        return folk.getProfession().workplace == null
                || ResidentRoutine.phase(folk) != Schedule.Activity.WORK
                        && !ResidentRoutine.essentialDuty(folk);
    }

    private static void safety(
            TownsfolkEntity folk,
            Profession profession,
            GoalSelector actions,
            GoalSelector targets) {
        actions.addGoal(0, new FloatGoal(folk));
        actions.addGoal(1, new JailGoal(folk));
        if (profession == Profession.GUARD) {
            actions.addGoal(1, new ArrestGoal(folk));
            actions.addGoal(1, new JailerWorkGoal(folk));
        }

        actions.addGoal(1, new SwingingOpenDoorGoal(folk));
        if (profession != Profession.GUARD) {
            actions.addGoal(1, new ShelterGoal(folk));
        }

        if (profession.isResidentRole()) actions.addGoal(1, new BankVisitGoal(folk, true));
        if (profession.isResidentRole()) actions.addGoal(2, new OutpatientGoal(folk));
        actions.addGoal(2, new SickInBedGoal(folk));
        actions.addGoal(2, new AttendPlayerGoal(folk));
        actions.addGoal(1, new OpenGateGoal(folk));
        if (profession == Profession.GUARD) {
            GuardGoals.registerCombat(folk, actions, targets);
        } else if (folk.isCaravanGuard()) {
            actions.addGoal(2, new MeleeAttackGoal(folk, 1.15, true));
            targets.addGoal(1, new HurtByTargetGoal(folk));
            targets.addGoal(
                    2,
                    new NearestAttackableTargetGoal<>(
                            folk,
                            Mob.class,
                            10,
                            true,
                            false,
                            target ->
                                    (TownsfolkTags.is(target, TownsfolkTags.GUARD_TARGETS)
                                                    || target instanceof Raider)
                                            && !(target instanceof Creeper)
                                            && target.distanceToSqr(folk) < 400.0));
        } else {
            actions.addGoal(
                    2,
                    new AvoidEntityGoal<>(
                            folk,
                            Mob.class,
                            destination -> TownsfolkTags.is(destination, TownsfolkTags.FRIGHTENING),
                            8.0F,
                            1.1,
                            1.3,
                            target2 -> true));
        }
    }

    private static void work(TownsfolkEntity folk, Profession profession, GoalSelector actions) {
        if (profession.isWorker()) {
            ToolKind toolKind = WorkGoals.toolFor(profession);
            if (toolKind != ToolKind.NONE) {
                actions.addGoal(4, new AcquireToolGoal(folk, toolKind));
            }

            if (profession == Profession.GUARD || profession == Profession.JAILER) {
                actions.addGoal(3, new ArmorySupplyGoal(folk));
                actions.addGoal(3, new RepairEquipmentGoal(folk, true));
            } else if (toolKind != ToolKind.NONE) {
                actions.addGoal(4, new RepairEquipmentGoal(folk, false));
            }
            if (profession == Profession.CARRIER) actions.addGoal(4, new LocalDeliveryGoal(folk));
            actions.addGoal(4, new FetchSupplyGoal(folk));
            actions.addGoal(6, new DutyGoal(folk));
            actions.addGoal(workPriority(profession), WorkGoals.create(folk, profession));
        }
    }

    private static void dailyNeeds(
            TownsfolkEntity folk, Profession profession, GoalSelector actions) {
        actions.addGoal(1, new EatGoal(folk, true));
        actions.addGoal(2, new GatherForEventGoal(folk, true));
        actions.addGoal(3, new SleepGoal(folk));
        if (profession.isResidentRole()) actions.addGoal(3, new MeetUpGoal(folk));
        if (profession.isResidentRole()) actions.addGoal(3, new BankVisitGoal(folk, false));
        actions.addGoal(3, new RentRoomGoal(folk));
        if (profession.isResidentRole() && profession != Profession.CHILD)
            actions.addGoal(3, new CareVisitGoal(folk));
        if (profession == Profession.UNEMPLOYED
                || profession.assignable && profession.workplace != null) {
            actions.addGoal(3, new ApplyForWorkGoal(folk));
        }
        if (profession == Profession.GUARD) actions.addGoal(3, new GuardLunchGoal(folk));
        actions.addGoal(4, new EatGoal(folk));
        if (profession.isResidentRole() && profession != Profession.CHILD) {
            actions.addGoal(3, new CommunityServiceGoal(folk));
            actions.addGoal(4, new CrimeGoal(folk));
        }
        if (profession == Profession.GUARD) actions.addGoal(3, new InvestigateGoal(folk));
        if (profession == Profession.PRIEST) actions.addGoal(4, new ParishWorkGoal(folk));
        if (profession.isResidentRole()) actions.addGoal(4, new PublicDeliveryGoal(folk));
        actions.addGoal(4, new StockWorkplaceGoal(folk));
        actions.addGoal(4, new HouseholdStorageGoal(folk));
        if (profession.isResidentRole()) {
            actions.addGoal(3, new EverydayGoal(folk, true));
            actions.addGoal(4, new EverydayGoal(folk, false));
        }
        if (profession.isResidentRole()) actions.addGoal(4, new StudyGoal(folk));
        actions.addGoal(4, new LeisureVisitGoal(folk));
        if (profession != Profession.CHILD) actions.addGoal(5, new SocialiseGoal(folk));
        if (profession != Profession.MAYOR && profession != Profession.TRADER) {
            actions.addGoal(4, new BreakGoal(folk));
        }

        work(folk, profession, actions);
    }

    private static void community(
            TownsfolkEntity folk, Profession profession, GoalSelector actions) {
        if (OddJobs.eligible(profession)) {
            actions.addGoal(profession == Profession.UNEMPLOYED ? 5 : 6, new OddJobGoal(folk));
        }
        if (profession == Profession.UNEMPLOYED) actions.addGoal(5, new HarvestJobGoal(folk));
        if (profession == Profession.CHILD) {
            actions.addGoal(2, new FollowNannyGoal(folk));
            actions.addGoal(4, new PlayTagGoal(folk));
            actions.addGoal(4, new ApprenticeGoal(folk));
            actions.addGoal(5, new AttendSchoolGoal(folk));
        }

        if (profession != Profession.GUARD) {
            actions.addGoal(4, new WeatherGoal(folk));
        }

        if (profession == Profession.MAYOR) {
            actions.addGoal(3, new TownCrierGoal(folk));
        }

        if (profession == Profession.MAYOR || profession == Profession.TRADER) {
            actions.addGoal(6, new DutyGoal(folk));
            actions.addGoal(5, new StayAtBuildingGoal(folk, BuildingType.TOWN_HALL, 0.9));
        }

        actions.addGoal(3, new GatherForEventGoal(folk));
        if (profession.isResidentRole()) actions.addGoal(4, new RemembranceGoal(folk));
        if (profession != Profession.MAYOR && profession != Profession.TRADER) {
            actions.addGoal(3, new DonateGoal(folk));
            actions.addGoal(6, new BuyPetGoal(folk));
            actions.addGoal(6, new BuyComfortGoodsGoal(folk));
            actions.addGoal(6, new HobbyGoal(folk));
            actions.addGoal(7, new PastimeGoal(folk));
            actions.addGoal(profession == Profession.PRIEST ? 4 : 6, new NeighbourGoal(folk));
            actions.addGoal(7, new DecorateHomeGoal(folk));
            actions.addGoal(7, new EveningAtHomeGoal(folk));
        }
    }
}
