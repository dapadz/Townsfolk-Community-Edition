package com.eli.townsfolk.entity.ai.trade;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.entity.ai.RiddenGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.VillageArrivals;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Stock;
import com.eli.townsfolk.village.logistics.CarrierCart;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.ServiceExpeditions;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Manages a work expedition, including the use of an available mount. */
public final class ServiceExpeditionGoal extends TownsfolkGoal {
    private Building workplace;
    private AbstractHorse horse;
    private net.minecraft.world.entity.Entity cart;
    private BlockPos edge;
    private int retry, ticks;
    private boolean delivering;

    public ServiceExpeditionGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (--retry > 0) return false;
        retry = 100;
        if (village() == null
                || folk.isIll()
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isSleeping()
                || phase() != Schedule.Activity.WORK) return false;
        if (folk.getProfession() == Profession.CARRIER && village().deliveries.hasWork(folk))
            return false;
        workplace = ProfessionBuildings.workplace(folk);
        if (!ProfessionBuildings.equipped(level(), workplace)) {
            folk.setWorkStatus(Text.t("text.townsfolk.services.no_supplies"));
            return false;
        }
        horse = null;
        cart = null;
        delivering = folk.services.returningCargo;
        if (delivering) {
            edge = Shops.chestPos(level(), workplace);
            return edge != null;
        }
        if (Calendar.day(level()) - folk.getLastExpeditionDay() < 2) {
            folk.setWorkStatus(Text.t("text.townsfolk.services.resting"));
            return false;
        }
        if (!WorkSupplies.obtain(folk, workplace, new WorkSupplies.Input(TradeTables::isEdible, 3)))
            return false;
        if (folk.getProfession() == Profession.HUNTER) {
            boolean ready =
                    WorkSupplies.obtain(folk, workplace, WorkSupplies.Input.of(Items.BOW, 1));
            ready &= WorkSupplies.obtain(folk, workplace, WorkSupplies.Input.of(Items.ARROW, 4));
            ready &=
                    WorkSupplies.obtain(
                            folk, workplace, new WorkSupplies.Input(s -> s.is(ItemTags.SWORDS), 1));
            if (!ready) return false;
        } else {
            if (folk.getMountId() != null
                    && level().getEntity(folk.getMountId()) instanceof AbstractHorse own
                    && own.isAlive()
                    && !own.isLeashed()
                    && !own.isVehicle()
                    && folk.getUUID().equals(own.getOwnerUUID())) horse = own;
            if (horse == null)
                horse =
                        Husbandry.herd(level(), workplace).stream()
                                .filter(AbstractHorse.class::isInstance)
                                .map(AbstractHorse.class::cast)
                                .filter(
                                        h ->
                                                !h.isBaby()
                                                        && !h.isLeashed()
                                                        && !h.isVehicle()
                                                        && !h.hasCustomName()
                                                        && Stock.unowned(h))
                                .filter(
                                        h ->
                                                village().residents().stream()
                                                        .noneMatch(
                                                                f ->
                                                                        f != folk
                                                                                && h.getUUID()
                                                                                        .equals(
                                                                                                f
                                                                                                        .getMountId())))
                                .min(
                                        java.util.Comparator.comparingDouble(
                                                h -> folk.distanceToSqr(h)))
                                .orElse(null);
            if (horse == null) {
                folk.setWorkStatus(Text.t("text.townsfolk.services.no_horse"));
                return false;
            }
            if (!horse.isSaddled()) {
                if (!WorkSupplies.obtain(folk, workplace, WorkSupplies.Input.of(Items.SADDLE, 1)))
                    return false;
                horse.equipSaddle(
                        WorkSupplies.take(folk.services.supplies, s -> s.is(Items.SADDLE), 1),
                        SoundSource.NEUTRAL);
            }
            cart = CarrierCart.find(level(), workplace, horse);
            if (folk.services.cargo.isEmpty()) {
                ItemStack cargo =
                        folk.buyForTrade(
                                village(), VillageEconomy::exportable, cart == null ? 16 : 32);
                if (cargo.isEmpty()) {
                    folk.setWorkStatus(Text.t("text.townsfolk.services.no_supplies"));
                    return false;
                }
                folk.services.cargo.addItem(cargo);
            }
        }
        BlockPos center = village().center();
        double angle = Math.floorMod(folk.getUUID().hashCode(), 360) * Math.PI / 180;
        edge = center.offset((int) (Math.cos(angle) * 104), 0, (int) (Math.sin(angle) * 104));
        edge = VillageArrivals.outdoors(level(), village(), edge);
        return true;
    }

    @Override
    public void start() {
        ticks = 0;
        if (horse != null) {
            Husbandry.release(level(), horse);
            horse.setTamed(true);
            horse.setOwnerUUID(folk.getUUID());
            folk.setMountId(horse.getUUID());
        }
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return !folk.isRemoved()
                && ticks < 1800
                && !folk.isIll()
                && !folk.isJailed()
                && !folk.isUnderArrest();
    }

    @Override
    public void tick() {
        ticks++;
        if (delivering) {
            if (isNear(edge, 3) && canUseContainer(edge)) {
                ServiceExpeditions.deliver(folk);
                ticks = 1800;
            } else if (ticks % 20 == 1) walkTo(edge, .7);
            return;
        }
        folk.setWorkStatus(Text.t("text.townsfolk.services.setting_out"));
        if (horse != null) {
            if (!horse.isAlive()) {
                ticks = 1800;
                return;
            }
            if (folk.getVehicle() != horse) {
                if (folk.distanceToSqr(horse) < 9) {
                    if (folk.startRiding(horse, true)) {
                        RiddenGoal.attach(horse);
                        if (cart != null && !CarrierCart.hitch(cart, horse, true)) cart = null;
                    }
                } else if (ticks % 20 == 1) walkTo(horse.blockPosition(), .8);
                return;
            }
        }
        if (edge == null || isNear(edge, 5) || ticks >= 1200) {
            ServiceExpeditions.depart(level(), village(), folk, horse, cart);
            ticks = 1800;
            return;
        }
        if (ticks % 20 == 1) {
            if (horse == null) walkTo(edge, .8);
            else horse.getNavigation().moveTo(edge.getX() + .5, edge.getY(), edge.getZ() + .5, 1.1);
        }
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        if (horse != null) {
            horse.getNavigation().stop();
            if (cart != null) CarrierCart.hitch(cart, horse, false);
            if (folk.getVehicle() == horse) folk.stopRiding();
        }
        cart = null;
        horse = null;
        retry = 200;
    }
}
