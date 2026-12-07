package com.eli.townsfolk.network.resident;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries an instruction for guards escorting a player. */
public record RetinuePayload(int entityId, boolean swear) implements CustomPacketPayload {
    public static final Type<RetinuePayload> TYPE = new Type<>(Townsfolk.id("retinue"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RetinuePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    RetinuePayload::entityId,
                    ByteBufCodecs.BOOL,
                    RetinuePayload::swear,
                    RetinuePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void say(Player player, Component message, ChatFormatting chatFormatting) {
        player.displayClientMessage(Text.literal(message).withStyle(chatFormatting), false);
    }

    public static void handle(RetinuePayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    Player player = context.player();
                    if (player.level() instanceof ServerLevel level) {
                        if (level.getEntity(payload.entityId())
                                instanceof TownsfolkEntity resident) {
                            if (resident.getProfession() == Profession.GUARD
                                    && !resident.isChild()) {
                                if (!(resident.distanceToSqr(player) > 100.0)) {
                                    if (!payload.swear()) {
                                        if (!resident.isSworn()) {
                                            say(
                                                    player,
                                                    Text.t(
                                                            "text.townsfolk.retinuepayload.s_is_not_in_your_service.cb21d6",
                                                            resident.getFolkName()),
                                                    ChatFormatting.RED);
                                        } else if (!resident.isSwornTo(player.getUUID())
                                                && level.getPlayerByUUID(resident.getSwornTo())
                                                        != null) {
                                            say(
                                                    player,
                                                    Text.t(
                                                            "text.townsfolk.retinuepayload.s_answers_to_somebody_else.96c4c2",
                                                            resident.getFolkName()),
                                                    ChatFormatting.RED);
                                        } else {
                                            Village village = resident.getVillage();
                                            if (village != null) {
                                                village.noteReleased(resident.getUUID());
                                            }

                                            resident.dismiss();
                                            VillageSavedData.get(level).setDirty();
                                            say(
                                                    player,
                                                    Text.t(
                                                            "text.townsfolk.retinuepayload.s_is_released_and_is_making_their_way_home.a428dc",
                                                            resident.getFolkName()),
                                                    ChatFormatting.YELLOW);
                                        }
                                    } else if (resident.isSworn()) {
                                        say(
                                                player,
                                                resident.isSwornTo(player.getUUID())
                                                        ? Text.t(
                                                                "text.townsfolk.retinuepayload.s_is_already_in_your_service.697fc3",
                                                                resident.getFolkName())
                                                        : Text.t(
                                                                "text.townsfolk.retinuepayload.s_is_already_sworn_to_somebody_else.9129a8",
                                                                resident.getFolkName()),
                                                ChatFormatting.RED);
                                    } else {
                                        Village town = resident.getVillage();
                                        if (town == null || !resident.isResident()) {
                                            say(
                                                    player,
                                                    Text.t(
                                                            "text.townsfolk.retinuepayload.s_belongs_to_no_town_of_yours.c0c520",
                                                            resident.getFolkName()),
                                                    ChatFormatting.RED);
                                        } else if (!town.isOwner(player.getUUID())) {
                                            say(
                                                    player,
                                                    town.isOwned()
                                                            ? Text.t(
                                                                    "text.townsfolk.retinuepayload.s_answers_to_s_not_to_you.553c11",
                                                                    town.name,
                                                                    town.ownerName)
                                                            : Text.t(
                                                                    "text.townsfolk.retinuepayload.you_must_hold_s_before_its_guards_will_ans.b58334",
                                                                    town.name),
                                                    ChatFormatting.RED);
                                        } else {
                                            int count = town.retinueCap();
                                            town.reconcileRetinue(level, Calendar.day(level));
                                            if (town.retinueSize() >= count) {
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.retinue.capacity",
                                                                town.name,
                                                                count),
                                                        ChatFormatting.RED);
                                            } else if (resident.isJailed()
                                                    || resident.isUnderArrest()) {
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.retinuepayload.s_is_not_at_liberty.a70125",
                                                                resident.getFolkName()),
                                                        ChatFormatting.RED);
                                            } else if (resident.isIll()) {
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.retinuepayload.s_is_too_ill_to_march.e0ba39",
                                                                resident.getFolkName()),
                                                        ChatFormatting.RED);
                                            } else {
                                                resident.swearTo(player.getUUID(), town.charterEra);
                                                town.noteSworn(
                                                        resident.getUUID(), Calendar.day(level));
                                                VillageSavedData.get(level).setDirty();
                                                level.playSound(
                                                        (Player) null,
                                                        resident.blockPosition(),
                                                        SoundEvents.VILLAGER_YES,
                                                        SoundSource.NEUTRAL,
                                                        0.8F,
                                                        1.0F);
                                                level.sendParticles(
                                                        ParticleTypes.HAPPY_VILLAGER,
                                                        resident.getX(),
                                                        resident.getY() + 2.1,
                                                        resident.getZ(),
                                                        8,
                                                        0.4,
                                                        0.3,
                                                        0.4,
                                                        0.0);
                                                say(
                                                        player,
                                                        Text.t(
                                                                "text.townsfolk.retinuepayload.s_is_sworn_to_your_service.e01ee0",
                                                                resident.getFullName()),
                                                        ChatFormatting.GREEN);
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
