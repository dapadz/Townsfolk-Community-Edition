package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.entity.ai.trade.FetchSupplyGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/** Coordinates the enchanter's workplace routine and available supplies. */
public class EnchanterWorkGoal extends AbstractWorkGoal {
    private static final int LAPIS_COST = 2;
    private EnchanterWorkGoal.Job job = EnchanterWorkGoal.Job.FETCH;

    public EnchanterWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.ENCHANTER);
        this.depositThreshold = 4;
    }

    @Override
    protected Component idleReason() {
        return Text.t("text.townsfolk.enchanterworkgoal.nothing_to_enchant_and_no_lapis.7bd434");
    }

    private static boolean enchantable(ItemStack stack) {
        if (stack.isEmpty() || stack.isEnchanted()) {
            return false;
        } else {
            return !ModComponents.isMarked(stack)
                    ? false
                    : stack.getItem() instanceof SwordItem
                            || stack.getItem() instanceof DiggerItem
                            || stack.getItem() instanceof ArmorItem
                            || stack.is(Items.BOW)
                            || stack.is(Items.FISHING_ROD)
                            || stack.is(Items.SHEARS);
        }
    }

    private @Nullable BlockPos table() {
        if (this.workplace != null && !this.workplace.workstations.isEmpty()) {
            BlockPos pos = null;

            for (BlockPos position : this.workplace.workstations) {
                if (this.state(position).is(Blocks.ENCHANTING_TABLE)) {
                    return position;
                }

                if (pos == null) {
                    pos = position;
                }
            }

            return pos;
        } else {
            return null;
        }
    }

    private boolean hasRealTable() {
        if (this.workplace == null) {
            return false;
        }

        for (BlockPos pos : this.workplace.workstations) {
            if (this.state(pos).is(Blocks.ENCHANTING_TABLE)) {
                return true;
            }
        }

        return false;
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace == null) {
            return null;
        }

        Village village = this.requireVillage();
        if (this.carrying()) {
            this.job = EnchanterWorkGoal.Job.ENCHANT;
            return this.table();
        }

        if (this.hasRealTable()
                && village.countForSale(this.level(), stack -> stack.is(Items.LAPIS_LAZULI)) >= 2
                && village.countForSale(this.level(), EnchanterWorkGoal::enchantable) > 0) {
            FetchSupplyGoal.request(this.folk, EnchanterWorkGoal::enchantable, 1, false);
            return null;
        }

        if (village.countForSale(this.level(), s -> s.is(Items.SUGAR_CANE)) >= 3
                || folk.inventoryHas(s -> s.is(Items.SUGAR_CANE))) {
            this.job = EnchanterWorkGoal.Job.MAKE_PAPER;
            return this.table();
        }

        if (village.countForSale(this.level(), s -> s.is(Items.PAPER)) >= 3
                || folk.inventoryHas(s -> s.is(Items.PAPER))) {
            this.job = EnchanterWorkGoal.Job.MAKE_BOOK;
            return this.table();
        }

        if (!this.hasRealTable()) {
            this.folk.setWorkStatus(
                    Text.t(
                            "text.townsfolk.enchanterworkgoal.no_enchanting_table_in_the_library.d25509"));
        }

        return null;
    }

    @Override
    protected int duration() {
        return switch (this.job) {
            case FETCH -> 15;
            case ENCHANT -> 180;
            case MAKE_PAPER, MAKE_BOOK -> 60;
        };
    }

    @Override
    protected int xpPerAction() {
        return this.job == EnchanterWorkGoal.Job.ENCHANT ? 16 : 5;
    }

    private boolean carrying() {
        return this.folk.inventoryHas(EnchanterWorkGoal::enchantable);
    }

    @Override
    protected boolean needDeposit() {
        return !this.carrying()
                && (this.folk.inventoryCount() >= this.depositThreshold
                        || this.folk.inventoryFull());
    }

    @Override
    public void tick() {
        super.tick();
        if (this.phase == AbstractWorkGoal.Phase.ACT) {
            this.folk.setAction(TownsfolkEntity.Action.CRAFT);
            if (this.job == EnchanterWorkGoal.Job.ENCHANT && this.folk.tickCount % 8 == 0) {
                this.level()
                        .sendParticles(
                                ParticleTypes.ENCHANT,
                                this.folk.getX(),
                                this.folk.getY() + 2.1,
                                this.folk.getZ(),
                                4,
                                0.45,
                                0.35,
                                0.45,
                                0.6);
            }
        }
    }

    @Override
    protected void performAction(BlockPos pos) {
        Village village = this.requireVillage();
        switch (this.job) {
            case FETCH:
                ItemStack stack =
                        this.folk.buyFromStorage(village, EnchanterWorkGoal::enchantable, 1, false);
                if (!stack.isEmpty()) {
                    ItemStack currentStack = this.folk.addToInventory(stack);
                    if (!currentStack.isEmpty()) {
                        this.folk.refundTrade(village, currentStack);
                    } else {
                        this.job = EnchanterWorkGoal.Job.ENCHANT;
                    }
                }
                break;
            case ENCHANT:
                this.enchant(village);
                break;
            case MAKE_PAPER:
                ItemStack stack2 =
                        this.folk.buyFromStorage(
                                village, stack3 -> stack3.is(Items.SUGAR_CANE), 3, false);
                if (stack2.getCount() >= 3) {
                    ItemStack stack4 =
                            new ItemStack(Items.PAPER, 3 + this.bonus(Stat.INTELLIGENCE));
                    ModComponents.mark(stack4);
                    this.collect(stack4);
                } else {
                    this.collect(stack2);
                }
                break;
            case MAKE_BOOK:
                ItemStack stack5 =
                        this.folk.buyFromStorage(
                                village, stack6 -> stack6.is(Items.PAPER), 3, false);
                ItemStack stack7 =
                        stack5.getCount() >= 3
                                ? this.folk.buyFromStorage(
                                        village, stack8 -> stack8.is(Items.LEATHER), 1, false)
                                : ItemStack.EMPTY;
                if (stack5.getCount() >= 3 && !stack7.isEmpty()) {
                    ItemStack stack9 = new ItemStack(Items.BOOK, 1 + this.bonus(Stat.INTELLIGENCE));
                    ModComponents.mark(stack9);
                    this.collect(stack9);
                } else {
                    this.collect(stack5);
                    this.collect(stack7);
                }
        }
    }

    private void enchant(Village village) {
        ItemStack stack = this.folk.takeFromInventory(EnchanterWorkGoal::enchantable, 1);
        if (stack.isEmpty()) {
            this.job = EnchanterWorkGoal.Job.FETCH;
        } else {
            ItemStack currentStack =
                    this.folk.buyFromStorage(
                            village, stack2 -> stack2.is(Items.LAPIS_LAZULI), 2, false);
            if (currentStack.getCount() < 2) {
                this.collect(currentStack);
                this.collect(stack);
                this.job = EnchanterWorkGoal.Job.FETCH;
                this.folk.setWorkStatus(
                        Text.t("text.townsfolk.enchanterworkgoal.out_of_lapis.2acad7"));
            } else {
                int amount = 3 + this.folk.getLevel() * 2 + this.folk.getStat(Stat.INTELLIGENCE);
                if (this.folk.getRandom().nextFloat() < this.folk.bonusChance(Stat.LUCK)) {
                    amount += 6;
                }

                amount = Math.min(30, amount);
                ItemStack stack3 = stack;

                try {
                    var registryLookup =
                            this.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                    var holders =
                            registryLookup
                                    .get(EnchantmentTags.IN_ENCHANTING_TABLE)
                                    .map(named -> named.stream().map(holder -> holder))
                                    .orElseGet(
                                            () ->
                                                    registryLookup
                                                            .listElements()
                                                            .map(
                                                                    reference ->
                                                                            (Holder<
                                                                                            net
                                                                                                    .minecraft
                                                                                                    .world
                                                                                                    .item
                                                                                                    .enchantment
                                                                                                    .Enchantment>)
                                                                                    reference));
                    var enchantmentInstances =
                            EnchantmentHelper.selectEnchantment(
                                    this.folk.getRandom(), stack3, amount, holders);
                    if (enchantmentInstances.isEmpty()) {
                        this.collect(stack3);
                        this.collect(new ItemStack(Items.LAPIS_LAZULI, 2));
                        this.job = EnchanterWorkGoal.Job.FETCH;
                        return;
                    }

                    for (EnchantmentInstance enchantmentInstance : enchantmentInstances) {
                        stack3.enchant(enchantmentInstance.enchantment, enchantmentInstance.level);
                    }
                } catch (Exception exception) {
                    Townsfolk.LOGGER.warn("Enchanting failed: {}", exception.toString());
                    this.collect(stack3);
                    this.job = EnchanterWorkGoal.Job.FETCH;
                    return;
                }

                ModComponents.mark(stack3);
                this.collect(stack3);
                this.job = EnchanterWorkGoal.Job.FETCH;
                this.folk.addHappiness(3);
                this.playSound(SoundEvents.ENCHANTMENT_TABLE_USE, 0.8F, 1.0F);
                this.level()
                        .sendParticles(
                                ParticleTypes.ENCHANT,
                                this.folk.getX(),
                                this.folk.getY() + 1.6,
                                this.folk.getZ(),
                                30,
                                0.5,
                                0.6,
                                0.5,
                                1.0);
            }
        }
    }

    @Override
    public void stop() {
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        super.stop();
        this.job = EnchanterWorkGoal.Job.FETCH;
    }

    private enum Job {
        FETCH,
        ENCHANT,
        MAKE_PAPER,
        MAKE_BOOK;
    }
}
