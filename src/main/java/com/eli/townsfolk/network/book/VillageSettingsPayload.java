package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import net.minecraft.ChatFormatting;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Carries a request to change village settings through the management interface. */
public record VillageSettingsPayload(
        int entityId, int tax, int workStart, int workEnd, int exportLevel)
        implements CustomPacketPayload {
    public static final Type<VillageSettingsPayload> TYPE =
            new Type<>(Townsfolk.id("village_settings"));
    public static final StreamCodec<RegistryFriendlyByteBuf, VillageSettingsPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    VillageSettingsPayload::entityId,
                    ByteBufCodecs.VAR_INT,
                    VillageSettingsPayload::tax,
                    ByteBufCodecs.VAR_INT,
                    VillageSettingsPayload::workStart,
                    ByteBufCodecs.VAR_INT,
                    VillageSettingsPayload::workEnd,
                    ByteBufCodecs.VAR_INT,
                    VillageSettingsPayload::exportLevel,
                    VillageSettingsPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(VillageSettingsPayload payload, IPayloadContext context) {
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
                                        if (!village.mayGovern(player)) {
                                            player.displayClientMessage(
                                                    Text.literal(
                                                                    village.isOwned()
                                                                            ? Text.t(
                                                                                    "text.townsfolk.villagesettingspayload.s_answers_to_s_you_cannot_set_its_policy.45676e",
                                                                                    village.name,
                                                                                    village.ownerName)
                                                                            : Text.t(
                                                                                    "text.townsfolk.villagesettingspayload.s_governs_itself_take_the_charter_from_the.4a32e6",
                                                                                    village.name))
                                                            .withStyle(ChatFormatting.RED),
                                                    true);
                                            resident.refreshVillageSettings();
                                        } else {
                                            village.taxRate = payload.tax();
                                            village.workStart = payload.workStart();
                                            village.workEnd = payload.workEnd();
                                            village.exportLevel = payload.exportLevel();
                                            village.clampSettings();
                                            VillageSavedData.get(level).setDirty();
                                            resident.refreshVillageSettings();
                                            player.displayClientMessage(
                                                    Component.translatable(
                                                            "message.townsfolk.settings.saved",
                                                            village.name,
                                                            village.taxRate,
                                                            village.workStart,
                                                            village.workEnd),
                                                    true);
                                        }
                                    }
                                }
                            }
                        }
                    }
                });
    }
}
