package com.eli.townsfolk.item;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Associates a hiring contract with the profession it offers a resident. */
public class ContractItem extends Item {
    public final Profession profession;

    public ContractItem(Profession profession, Properties properties) {
        super(properties);
        this.profession = profession;
    }

    @Override
    public InteractionResult interactLivingEntity(
            ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (target instanceof TownsfolkEntity resident) {
            if (player.level().isClientSide) {
                return InteractionResult.SUCCESS;
            }

            if (!resident.isResident()) {
                player.displayClientMessage(
                        Component.translatable("message.townsfolk.contract.not_resident"), true);
                return InteractionResult.FAIL;
            }

            if (resident.getProfession() == Profession.PENSIONER) {
                player.displayClientMessage(Component.translatable("village.life.retired"), true);
                return InteractionResult.FAIL;
            }

            if (resident.isChild()) {
                player.displayClientMessage(
                        Component.translatable("message.townsfolk.contract.child"), true);
                return InteractionResult.FAIL;
            }

            if (this.profession == Profession.GUARD && resident.isMarried()) {
                player.displayClientMessage(
                        Component.translatable(
                                "message.townsfolk.contract.married_guard",
                                resident.getDisplayName()),
                        true);
                return InteractionResult.FAIL;
            }

            if (resident.getProfession() == Profession.MAYOR
                    || resident.getProfession() == Profession.TRADER) {
                player.displayClientMessage(
                        Component.translatable("message.townsfolk.contract.official"), true);
                return InteractionResult.FAIL;
            }

            if (resident.getProfession() == this.profession) {
                player.displayClientMessage(
                        Component.translatable(
                                "message.townsfolk.contract.already", resident.getDisplayName()),
                        true);
                return InteractionResult.FAIL;
            }

            var village = resident.getVillage();
            if (!(resident.level() instanceof net.minecraft.server.level.ServerLevel level)
                    || village == null
                    || !village.hiring.placeManual(level, resident, this.profession)) {
                resident.setProfession(this.profession);
            }
            if (village != null)
                village.hiring.cancel(resident.getUUID(), resident.level().getGameTime());
            player.displayClientMessage(
                    Component.translatable(
                            "message.townsfolk.contract.assigned",
                            resident.getDisplayName(),
                            Text.literal(this.profession.displayName(resident.isFemale()))
                                    .withStyle(ChatFormatting.GOLD)),
                    false);
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
            }

            return InteractionResult.CONSUME;
        } else {
            return InteractionResult.PASS;
        }
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext tooltipContext,
            List<Component> messages,
            TooltipFlag tooltipFlag) {
        messages.add(
                Component.translatable("tooltip.townsfolk.contract.use")
                        .withStyle(ChatFormatting.GRAY));
        messages.add(
                Component.translatable("tooltip.townsfolk.profession." + this.profession.key())
                        .withStyle(ChatFormatting.DARK_GREEN));
        messages.add(
                Text.literal(
                                Text.t(
                                        "text.townsfolk.contractitem.primary_stats_s_s.929073",
                                        this.profession.primary.displayName,
                                        this.profession.secondary.displayName))
                        .withStyle(ChatFormatting.BLUE));
        if (this.profession.workplace != null) {
            messages.add(
                    Text.literal(
                                    Text.t(
                                            "text.townsfolk.contractitem.workplace_s.ba4cba",
                                            java.util.Arrays.stream(
                                                            com.eli.townsfolk.village.building
                                                                    .BuildingType.values())
                                                    .filter(this.profession::worksAt)
                                                    .map(t -> t.displayName.copy())
                                                    .reduce((a, b) -> a.append(" / ").append(b))
                                                    .orElseThrow()))
                            .withStyle(ChatFormatting.AQUA));
        }
    }
}
