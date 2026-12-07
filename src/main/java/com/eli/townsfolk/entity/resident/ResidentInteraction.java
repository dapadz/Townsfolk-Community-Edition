package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.client.ClientHooks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.item.ContractItem;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.health.Pharmacy;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffers;

/** Handles direct player interactions, including gifts, medicine, sales and dialogue. */
public final class ResidentInteraction {
    private ResidentInteraction() {}

    /** Admit a visitor after checking exile, cost and the availability of a bed or lodging. */
    public static InteractionResult tryRecruit(
            TownsfolkEntity folk, Player player, ItemStack stack) {
        if (!(folk.level() instanceof ServerLevel level)) return InteractionResult.PASS;
        Village village = VillageManager.get(level).byId(folk.getVisitVillageId());
        if (village == null) {
            village = VillageManager.get(level).nearestVillage(folk.blockPosition(), 96.0);
        }

        if (village == null) {
            player.displayClientMessage(
                    Component.translatable("message.townsfolk.recruit.no_village"), true);
            return InteractionResult.FAIL;
        }

        if (folk.isExiledFrom(village.id)) {
            player.displayClientMessage(Text.t("village.justice.exiled", folk.getFullName()), true);
            return InteractionResult.FAIL;
        }

        if (stack.getCount() < TownsfolkEntity.RECRUIT_COST && !player.getAbilities().instabuild) {
            player.displayClientMessage(
                    Component.translatable(
                            "message.townsfolk.recruit.cost", TownsfolkEntity.RECRUIT_COST),
                    true);
            folk.playSound(SoundEvents.VILLAGER_NO, 1.0F, 1.0F);
            return InteractionResult.FAIL;
        }

        boolean needsLodging = village.freeHouseBeds() <= 0;
        if (needsLodging
                && (!folk.getExplorerFrom().isEmpty()
                        || !village.hiring.recruitWithLodging(level, folk))) {
            player.displayClientMessage(
                    Component.translatable("message.townsfolk.recruit.no_bed", folk.getFolkName()),
                    true);
            folk.playSound(SoundEvents.VILLAGER_NO, 1.0F, 1.0F);
            return InteractionResult.FAIL;
        }

        if (!player.getAbilities().instabuild) {
            stack.shrink(TownsfolkEntity.RECRUIT_COST);
        }

        folk.setVisitTarget(null, 0);
        folk.setCaravanId(null);
        boolean returningExplorer = !folk.getExplorerFrom().isEmpty();
        folk.setExplorerFrom("");
        folk.setCostume(0);
        if (!needsLodging) {
            folk.setProfession(returningExplorer ? Profession.EXPLORER : Profession.UNEMPLOYED);
            folk.setVillageId(village.id);
        }
        village.emeraldsEarned += TownsfolkEntity.RECRUIT_COST;
        folk.addHappiness(75 - folk.getHappiness());
        folk.playSound(SoundEvents.VILLAGER_YES, 1.0F, 1.0F);
        level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                folk.getX(),
                folk.getY() + 1.0,
                folk.getZ(),
                10,
                0.4,
                0.5,
                0.4,
                0.02);
        player.displayClientMessage(
                Component.translatable(
                        "message.townsfolk.recruit.success", folk.getFolkName(), village.name),
                false);
        return InteractionResult.CONSUME;
    }

    /** Recruitment has already been checked before dispatching ordinary interactions. */
    public static InteractionResult interact(
            TownsfolkEntity folk,
            Player player,
            InteractionHand hand,
            ItemStack itemInHand,
            Profession profession,
            Runnable inventoryChanged) {

        if (itemInHand.getItem() instanceof ContractItem) {
            return InteractionResult.PASS;
        }

        if (hand == InteractionHand.MAIN_HAND
                && player.isSecondaryUseActive()
                && !player.getAbilities().instabuild
                && VillageEconomy.wantsPlayerSupply(profession, itemInHand)
                && folk.getVillage() != null) {
            if (folk.level() instanceof ServerLevel level)
                folk.getVillage().economy.buyFromPlayer(level, folk, player, itemInHand);
            return InteractionResult.sidedSuccess(folk.level().isClientSide);
        }

        if (!itemInHand.isEmpty()
                && (folk.isIll() || Hospital.stage(folk) > 0 && Hospital.medicine(itemInHand))) {
            int count = TownsfolkEntity.remedyValue(itemInHand);
            if (count > 0) {
                if (folk.level().isClientSide) {
                    return InteractionResult.SUCCESS;
                }

                if (!Pharmacy.aid(folk, itemInHand, player.getUUID())) {
                    player.displayClientMessage(
                            Text.literal(
                                    Text.t(
                                            "text.townsfolk.townsfolkentity.s_has_had_all_the_nursing_they_can_take_to.74cf9f",
                                            folk.getFolkName())),
                            true);
                    return InteractionResult.CONSUME;
                }

                if (!player.getAbilities().instabuild) {
                    ItemStack bottle = Pharmacy.empty(itemInHand);
                    itemInHand.shrink(1);
                    if (!bottle.isEmpty()) {
                        if (!player.getInventory().add(bottle)) player.drop(bottle, false);
                    }
                }

                folk.addFriendship(player.getUUID(), 4);
                if (folk.level() instanceof ServerLevel worldLevel) {
                    worldLevel.sendParticles(
                            ParticleTypes.HEART,
                            folk.getX(),
                            folk.getY() + 1.6,
                            folk.getZ(),
                            6,
                            0.3,
                            0.3,
                            0.3,
                            0.0);
                }

                player.displayClientMessage(
                        Text.literal(
                                Hospital.needsCare(folk)
                                        ? Text.t(
                                                "text.townsfolk.townsfolkentity.s_looks_a_little_better.44c492",
                                                folk.getFolkName())
                                        : Text.t(
                                                "text.townsfolk.townsfolkentity.s_is_over_it_thanks_to_you.4db19a",
                                                folk.getFolkName())),
                        true);
                return InteractionResult.CONSUME;
            }
        }

        if (profession == Profession.MAYOR && player.isSecondaryUseActive()) {
            if (folk.level().isClientSide) {
                return InteractionResult.SUCCESS;
            } else if (folk.getVillage() == null) {
                player.displayClientMessage(
                        Text.literal(
                                Text.t(
                                        "text.townsfolk.townsfolkentity.s_has_no_town_to_govern.dadb3b",
                                        folk.getFolkName())),
                        true);
                return InteractionResult.CONSUME;
            } else {
                folk.refreshVillageSettings();
                folk.sendMayorSheet(player);
                return InteractionResult.CONSUME;
            }
        } else if (profession != Profession.MAYOR
                && profession != Profession.TRADER
                && profession != Profession.MERCHANT) {
            if (player.isSecondaryUseActive()
                    && !itemInHand.isEmpty()
                    && profession.isResidentRole()) {
                if (folk.level().isClientSide) {
                    return InteractionResult.SUCCESS;
                } else if (!folk.isResident()) {
                    player.displayClientMessage(
                            Text.literal(
                                    Text.t(
                                            "text.townsfolk.townsfolkentity.s_does_not_live_here.7c564c",
                                            folk.getFolkName())),
                            true);
                    return InteractionResult.FAIL;
                } else {
                    return acceptGift(folk, player, hand, itemInHand, inventoryChanged);
                }
            } else if (folk.isSleeping()) {
                return InteractionResult.PASS;
            } else if (folk.level().isClientSide) {
                ClientHooks.openInfoScreen(folk);
                return InteractionResult.SUCCESS;
            } else {
                return InteractionResult.CONSUME;
            }
        } else {
            if (folk.level().isClientSide) {
                return InteractionResult.SUCCESS;
            }

            if (folk.getTradingPlayer() != null) {
                return InteractionResult.FAIL;
            }

            MerchantOffers offers = folk.getOffers();
            if (offers.isEmpty()) {
                return InteractionResult.PASS;
            }

            folk.setTradingPlayer(player);
            folk.openTradingScreen(
                    player,
                    Text.literal(
                            Text.t(
                                    "text.townsfolk.townsfolkentity.s_the_s.4dae4d",
                                    folk.getFolkName(),
                                    profession.displayName(folk.isFemale()))),
                    folk.getLevel());
            return InteractionResult.CONSUME;
        }
    }

    private static InteractionResult acceptGift(
            TownsfolkEntity folk,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Runnable inventoryChanged) {
        boolean instabuild = player.getAbilities().instabuild;
        ToolKind toolKind = WorkGoals.toolFor(folk.getProfession());
        var hoverName = stack.getHoverName();
        if (toolKind != ToolKind.NONE && toolKind.matches(stack) && !folk.isChild()) {
            ItemStack currentStack = instabuild ? stack.copyWithCount(1) : stack.split(1);
            if (folk.hasTool()) {
                ItemStack tool = folk.getTool();
                folk.setTool(ItemStack.EMPTY);
                ItemStack unusedTool = folk.addToInventory(tool);
                if (!unusedTool.isEmpty()) {
                    folk.spawnAtLocation(unusedTool);
                }
            }

            folk.setTool(currentStack);
            folk.clearThought(Thought.NEEDS_TOOL);
            folk.setWorkStatus(Component.empty());
            player.displayClientMessage(
                    Text.literal(
                            Text.t(
                                    "text.townsfolk.townsfolkentity.s_takes_the_s_gratefully_and_gets_back_to.3310e0",
                                    folk.getFolkName(),
                                    hoverName)),
                    true);
        } else {
            ItemStack offered = instabuild ? stack.copy() : stack;
            int count = offered.getCount();
            ItemStack remainder = folk.addToInventory(instabuild ? offered : offered.copy());
            int amount = count - remainder.getCount();
            if (amount <= 0) {
                player.displayClientMessage(
                        Text.literal(
                                Text.t(
                                        "text.townsfolk.townsfolkentity.s_s_pack_is_full.7fd737",
                                        folk.getFolkName())),
                        true);
                folk.playSound(SoundEvents.VILLAGER_NO, 1.0F, 1.0F);
                return InteractionResult.FAIL;
            }

            if (!instabuild) {
                stack.shrink(amount);
            }

            player.displayClientMessage(
                    Text.literal(
                            Text.t(
                                    "text.townsfolk.gift.thanks",
                                    folk.getFolkName(),
                                    amount,
                                    hoverName)),
                    true);
        }

        if (!instabuild && stack.isEmpty()) {
            player.setItemInHand(hand, ItemStack.EMPTY);
        }

        folk.addHappiness(3);
        if (!folk.level().isClientSide) {
            int quantity = Economy.worth(stack.isEmpty() ? new ItemStack(Items.WHEAT) : stack);
            int regard = 3 + Math.min(12, quantity / 60);
            boolean birthday =
                    folk.getBirthDay() != TownsfolkEntity.UNKNOWN_BIRTH
                            && Calendar.day(folk.level()) > folk.getBirthDay()
                            && (Calendar.day(folk.level()) - folk.getBirthDay()) % 96L == 0L;
            if (birthday) {
                regard *= 2;
                folk.addHappiness(20);
                folk.remember(
                        Text.t(
                                "text.townsfolk.townsfolkentity.on_my_birthday_s_brought_me_a_s.f91b64",
                                player.getName().getString(),
                                hoverName));
                player.displayClientMessage(
                        Text.literal(
                                Text.t(
                                        "text.townsfolk.townsfolkentity.s_beams_on_my_birthday_too_you_remembered.095179",
                                        folk.getFolkName())),
                        false);
            } else {
                folk.remember(
                        Text.t(
                                "text.townsfolk.townsfolkentity.s_gave_me_a_s.c590be",
                                player.getName().getString(),
                                hoverName));
            }

            folk.addRegard(player.getUUID(), regard);
        }

        folk.playSound(SoundEvents.VILLAGER_YES, 1.0F, 1.0F);
        if (folk.level() instanceof ServerLevel level) {
            level.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    folk.getX(),
                    folk.getY() + 1.8,
                    folk.getZ(),
                    6,
                    0.3,
                    0.3,
                    0.3,
                    0.0);
        }

        inventoryChanged.run();
        return InteractionResult.CONSUME;
    }
}
