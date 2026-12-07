package com.eli.townsfolk.network;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.community.VillageEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Requests a village ownership claim for server-side validation. */
public record ClaimVillagePayload(int entityId, boolean claim) implements CustomPacketPayload {
    public static final Type<ClaimVillagePayload> TYPE = new Type<>(Townsfolk.id("claim_village"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimVillagePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    ClaimVillagePayload::entityId,
                    ByteBufCodecs.BOOL,
                    ClaimVillagePayload::claim,
                    ClaimVillagePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void say(Player player, Component message, ChatFormatting chatFormatting) {
        player.displayClientMessage(Text.literal(message).withStyle(chatFormatting), false);
    }

    public static void handle(ClaimVillagePayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    Player player = context.player();
                    if (player.level() instanceof ServerLevel level) {
                        if (level.getEntity(payload.entityId())
                                instanceof TownsfolkEntity resident) {
                            if (resident.getProfession() == Profession.MAYOR) {
                                if (!(resident.distanceToSqr(player) > 64.0)) {
                                    Village village = resident.getVillage();
                                    if (village != null) {
                                        if (!payload.claim()) {
                                            if (!village.isOwner(player.getUUID())) {
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.s_is_not_yours_to_give_up.9d06bb",
                                                                village.name),
                                                        ChatFormatting.RED);
                                            } else {
                                                int count = village.releaseRetinue(level);
                                                village.unclaim();
                                                VillageSavedData.get(level).setDirty();
                                                resident.sendMayorSheet(player);
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.you_have_given_up_s_s.7897ac",
                                                                village.name,
                                                                (count > 0
                                                                        ? Text.t(
                                                                                "text.townsfolk.claimvillagepayload.its_guards_are_released_from_your_service.47fc44")
                                                                        : "")),
                                                        ChatFormatting.YELLOW);
                                                village.record(
                                                        Calendar.day(level),
                                                        VillageEvent.Kind.NOTE,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.s_gave_up_the_charter_of_s.9d885f",
                                                                player.getName().getString(),
                                                                village.name));
                                            }
                                        } else if (village.isOwned()) {
                                            say(
                                                    player,
                                                    village.isOwner(player.getUUID())
                                                            ? Text.t(
                                                                    "text.townsfolk.claimvillagepayload.s_is_already_yours.cdeabb",
                                                                    village.name)
                                                            : Text.t(
                                                                    "text.townsfolk.claimvillagepayload.s_already_answers_to_s.3a519d",
                                                                    village.name,
                                                                    village.ownerName),
                                                    ChatFormatting.RED);
                                        } else {
                                            int quantity = resident.regard(player.getUUID());
                                            if (!village.canClaim(player, quantity)) {
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.s_does_not_know_you_well_enough_to_hand_ov.1b607b",
                                                                resident.getFolkName(),
                                                                village.name),
                                                        ChatFormatting.RED);
                                            } else {
                                                village.claim(
                                                        player.getUUID(),
                                                        player.getName().getString());
                                                VillageSavedData.get(level).setDirty();
                                                resident.sendMayorSheet(player);
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.s_is_yours_its_purse_and_its_law_answer_to.c96e95",
                                                                village.name),
                                                        ChatFormatting.GREEN);
                                                village.record(
                                                        Calendar.day(level),
                                                        VillageEvent.Kind.NOTE,
                                                        Text.t(
                                                                "text.townsfolk.claimvillagepayload.s_was_granted_to_s_by_s.c5df17",
                                                                village.name,
                                                                player.getName().getString(),
                                                                resident.getFullName()));
                                                if (level instanceof ServerLevel worldLevel) {
                                                    worldLevel.sendParticles(
                                                            ParticleTypes.HAPPY_VILLAGER,
                                                            resident.getX(),
                                                            resident.getY() + 2.1,
                                                            resident.getZ(),
                                                            16,
                                                            0.5,
                                                            0.4,
                                                            0.5,
                                                            0.0);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                });
    }
}
