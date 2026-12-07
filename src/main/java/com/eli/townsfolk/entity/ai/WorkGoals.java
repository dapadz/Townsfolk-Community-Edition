package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.farming.FarmerWorkGoal;
import com.eli.townsfolk.entity.ai.farming.HusbandryWorkGoal;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.entity.ai.health.NurseWorkGoal;
import com.eli.townsfolk.entity.ai.justice.JailerWorkGoal;
import com.eli.townsfolk.entity.ai.justice.JudgeWorkGoal;
import com.eli.townsfolk.entity.ai.social.DancerWorkGoal;
import com.eli.townsfolk.entity.ai.social.NannyWorkGoal;
import com.eli.townsfolk.entity.ai.social.ParishWorkGoal;
import com.eli.townsfolk.entity.ai.social.PriestWorkGoal;
import com.eli.townsfolk.entity.ai.social.TeacherWorkGoal;
import com.eli.townsfolk.entity.ai.trade.LocalDeliveryGoal;
import com.eli.townsfolk.entity.ai.trade.ServiceExpeditionGoal;
import com.eli.townsfolk.entity.ai.venue.BardWorkGoal;
import com.eli.townsfolk.entity.ai.venue.BathAttendantWorkGoal;
import com.eli.townsfolk.entity.ai.venue.BouncerWorkGoal;
import com.eli.townsfolk.entity.ai.venue.ChefWorkGoal;
import com.eli.townsfolk.entity.ai.venue.TavernKeeperWorkGoal;
import com.eli.townsfolk.entity.ai.work.ArtistWorkGoal;
import com.eli.townsfolk.entity.ai.work.ButcherWorkGoal;
import com.eli.townsfolk.entity.ai.work.EnchanterWorkGoal;
import com.eli.townsfolk.entity.ai.work.ExplorerGoal;
import com.eli.townsfolk.entity.ai.work.FirefighterWorkGoal;
import com.eli.townsfolk.entity.ai.work.FishermanWorkGoal;
import com.eli.townsfolk.entity.ai.work.LumberjackWorkGoal;
import com.eli.townsfolk.entity.ai.work.MinerWorkGoal;
import com.eli.townsfolk.entity.ai.work.ProfessionWorkGoal;
import com.eli.townsfolk.entity.ai.work.ScholarWorkGoal;
import net.minecraft.world.entity.ai.goal.Goal;

/** Selects the work goals associated with each profession when a resident's goals are rebuilt. */
public final class WorkGoals {
    private WorkGoals() {}

    public static Goal create(TownsfolkEntity resident, Profession profession) {
        return switch (profession) {
            case BATH_ATTENDANT -> new BathAttendantWorkGoal(resident);
            case FIREFIGHTER -> new FirefighterWorkGoal(resident);
            case NANNY -> new NannyWorkGoal(resident);
            case DANCER -> new DancerWorkGoal(resident);
            case JUDGE -> new JudgeWorkGoal(resident);
            case BOUNCER -> new BouncerWorkGoal(resident);
            case JAILER -> new JailerWorkGoal(resident);
            case COURIER -> new LocalDeliveryGoal(resident);
            case CARRIER, HUNTER -> new ServiceExpeditionGoal(resident);
            case NURSE, PHYSICIAN -> new NurseWorkGoal(resident);
            case BAKER,
                    VINE_GROWER,
                    CHEESEMAKER,
                    BREWER,
                    GARDENER,
                    APOTHECARY,
                    HERBALIST,
                    BEEKEEPER,
                    TAILOR,
                    MILLER,
                    JEWELER,
                    SHOPKEEPER,
                    BANKER,
                    WRITER,
                    WINEMAKER,
                    DAIRYMAN,
                    BLACKSMITH,
                    TOOLMAKER,
                    ARMORER ->
                    new ProfessionWorkGoal(resident);
            case FARMER -> new FarmerWorkGoal(resident);
            case LUMBERJACK -> new LumberjackWorkGoal(resident);
            case BUTCHER -> new ButcherWorkGoal(resident);
            case MINER -> new MinerWorkGoal(resident);
            case TAVERN_KEEPER -> new TavernKeeperWorkGoal(resident);
            case BARD -> new BardWorkGoal(resident);
            case GUARD -> new GuardPatrolGoal(resident);
            case CHEF, GUARD_COOK -> new ChefWorkGoal(resident, profession);
            case FISHERMAN -> new FishermanWorkGoal(resident);
            case TEACHER -> new TeacherWorkGoal(resident);
            case TAMER,
                    SHEPHERD,
                    POULTRY_KEEPER,
                    CATTLE_KEEPER,
                    SWINEHERD,
                    RABBIT_KEEPER,
                    GOATHERD,
                    GROOM ->
                    new HusbandryWorkGoal(resident, profession);
            case SCHOLAR -> new ScholarWorkGoal(resident);
            case PRIEST -> new PriestWorkGoal(resident);
            case CHURCH_ATTENDANT, GROUNDSKEEPER -> new ParishWorkGoal(resident);
            case ENCHANTER -> new EnchanterWorkGoal(resident);
            case ARTIST -> new ArtistWorkGoal(resident);
            case EXPLORER -> new ExplorerGoal(resident);
            default -> new WorkGoals.IdleGoal(resident);
        };
    }

    public static ToolKind toolFor(Profession profession) {
        return switch (profession) {
            case FARMER -> ToolKind.HOE;
            case LUMBERJACK -> ToolKind.AXE;
            case BUTCHER -> ToolKind.SWORD;
            case MINER -> ToolKind.PICKAXE;
            default -> ToolKind.NONE;
            case BARD -> ToolKind.FLUTE;
            case FISHERMAN -> ToolKind.ROD;
            case SHEPHERD -> ToolKind.SHEARS;
            case PRIEST -> ToolKind.CROSS;
            case TAMER -> ToolKind.LEAD;
        };
    }

    static class IdleGoal extends TownsfolkGoal {
        IdleGoal(TownsfolkEntity resident) {
            super(resident);
        }

        @Override
        public boolean canUse() {
            return false;
        }
    }
}
