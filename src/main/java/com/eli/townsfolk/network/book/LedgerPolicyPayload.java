package com.eli.townsfolk.network.book;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Requests a change to the financial rules administered through the ledger. */
public record LedgerPolicyPayload(
        UUID village, int tax, int workStart, int workEnd, int exportLevel)
        implements CustomPacketPayload {
    public static final Type<LedgerPolicyPayload> TYPE = new Type<>(Townsfolk.id("ledger_policy"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LedgerPolicyPayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC,
                    LedgerPolicyPayload::village,
                    ByteBufCodecs.VAR_INT,
                    LedgerPolicyPayload::tax,
                    ByteBufCodecs.VAR_INT,
                    LedgerPolicyPayload::workStart,
                    ByteBufCodecs.VAR_INT,
                    LedgerPolicyPayload::workEnd,
                    ByteBufCodecs.VAR_INT,
                    LedgerPolicyPayload::exportLevel,
                    LedgerPolicyPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static boolean holdingLedger(Player player) {
        return player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())
                || player.getOffhandItem().is(ModItems.VILLAGE_LEDGER.get());
    }

    public static void handle(LedgerPolicyPayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    Player player = context.player();
                    if (player.level() instanceof ServerLevel level) {
                        if (holdingLedger(player)) {
                            Village village = VillageManager.get(level).byId(payload.village());
                            if (village != null && village.isInside(player.blockPosition())) {
                                if (!village.mayGovern(player)) {
                                    player.displayClientMessage(
                                            Text.literal(
                                                            village.isOwned()
                                                                    ? Text.t(
                                                                            "text.townsfolk.ledgerpolicypayload.s_answers_to_s.89287a",
                                                                            village.name,
                                                                            village.ownerName)
                                                                    : Text.t(
                                                                            "text.townsfolk.ledgerpolicypayload.s_governs_itself_you_hold_no_charter_here.fad9d8",
                                                                            village.name))
                                                    .withStyle(ChatFormatting.RED),
                                            true);
                                } else {
                                    village.taxRate = Math.max(0, Math.min(5, payload.tax()));
                                    village.workStart = payload.workStart();
                                    village.workEnd = payload.workEnd();
                                    village.exportLevel =
                                            Math.max(0, Math.min(4, payload.exportLevel()));
                                    village.clampSettings();
                                    VillageSavedData.get(level).setDirty();

                                    for (TownsfolkEntity resident : village.residents()) {
                                        resident.refreshVillageSettings();
                                    }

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
                });
    }
}
