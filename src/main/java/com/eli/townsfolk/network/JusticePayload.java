package com.eli.townsfolk.network;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Identifies the judicial action requested for a case in the selected town. */
public record JusticePayload(UUID village, UUID accused, boolean pardon)
        implements CustomPacketPayload {
    public static final Type<JusticePayload> TYPE = new Type<>(Townsfolk.id("justice"));
    public static final StreamCodec<RegistryFriendlyByteBuf, JusticePayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC,
                    JusticePayload::village,
                    UUIDUtil.STREAM_CODEC,
                    JusticePayload::accused,
                    ByteBufCodecs.BOOL,
                    JusticePayload::pardon,
                    JusticePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(JusticePayload payload, IPayloadContext context) {
        context.enqueueWork(
                () -> {
                    Player player = context.player();
                    if (player.level() instanceof ServerLevel level) {
                        boolean enabled =
                                player.getMainHandItem().is(ModItems.VILLAGE_LEDGER.get())
                                        || player.getOffhandItem()
                                                .is(ModItems.VILLAGE_LEDGER.get());
                        if (enabled) {
                            Village village = VillageManager.get(level).byId(payload.village());
                            if (village != null && village.isInside(player.blockPosition())) {
                                if (!village.mayGovern(player)) {
                                    player.displayClientMessage(
                                            Text.literal(
                                                            village.isOwned()
                                                                    ? Text.t(
                                                                            "text.townsfolk.justicepayload.the_law_of_s_is_s_s_to_rule_on.9d130c",
                                                                            village.name,
                                                                            village.ownerName)
                                                                    : Text.t(
                                                                            "text.townsfolk.justicepayload.the_law_of_s_is_its_own_take_the_charter_t.e46b07",
                                                                            village.name))
                                                    .withStyle(ChatFormatting.RED),
                                            true);
                                } else {
                                    if (!VillageManager.get(level)
                                            .judge(village, payload.accused(), payload.pardon())) {
                                        player.displayClientMessage(
                                                Text.literal(
                                                        Text.t(
                                                                "text.townsfolk.justicepayload.they_are_no_longer_being_held.015976")),
                                                true);
                                    } else if (player
                                            instanceof
                                            net.minecraft.server.level.ServerPlayer owner) {
                                        com.eli.townsfolk.server.BookSync.sendNow(
                                                owner, village, false);
                                    }
                                }
                            }
                        }
                    }
                });
    }
}
