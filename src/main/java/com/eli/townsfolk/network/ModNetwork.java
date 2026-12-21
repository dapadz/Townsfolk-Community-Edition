package com.eli.townsfolk.network;

import com.eli.townsfolk.network.book.BookRefresh;
import com.eli.townsfolk.network.book.LedgerDataPayload;
import com.eli.townsfolk.network.book.LedgerPolicyPayload;
import com.eli.townsfolk.network.book.PatrolEdit;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.eli.townsfolk.network.book.VillageSettingsPayload;
import com.eli.townsfolk.network.book.VillageTerrainPayload;
import com.eli.townsfolk.network.book.VillageTerrainRequest;
import com.eli.townsfolk.network.book.VillageViewPayload;
import com.eli.townsfolk.network.debug.PerformanceReport;
import com.eli.townsfolk.network.debug.PerformanceRequest;
import com.eli.townsfolk.network.mission.MissionActionPayload;
import com.eli.townsfolk.network.mission.MissionDataPayload;
import com.eli.townsfolk.network.resident.ResidentRoutePayload;
import com.eli.townsfolk.network.resident.RetinuePayload;
import com.eli.townsfolk.network.resident.StreetTalkPayload;
import com.eli.townsfolk.network.resident.TalkPayload;
import com.eli.townsfolk.network.resident.TalkReplyPayload;
import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.network.survey.SurveySnapshot;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Registers the versioned payload codecs and handlers shared by the client and server. */
@EventBusSubscriber(modid = "townsfolk")
public class ModNetwork {
    @SubscribeEvent
    /**
     * Registers the codecs and delivery direction for this protocol revision. Both endpoints must
     * use a compatible payload layout.
     */
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar payloadRegistrar = event.registrar("26-town-life");
        payloadRegistrar.playToServer(PatrolEdit.TYPE, PatrolEdit.CODEC, PatrolEdit::handle);
        payloadRegistrar.playToServer(
                BookRefresh.TYPE, BookRefresh.STREAM_CODEC, BookRefresh::handle);
        payloadRegistrar.playToServer(
                PerformanceRequest.TYPE, PerformanceRequest.CODEC, PerformanceRequest::handle);
        payloadRegistrar.playToClient(
                PerformanceReport.TYPE, PerformanceReport.CODEC, PerformanceReport::handle);
        payloadRegistrar.playToClient(
                ResidentRoutePayload.TYPE,
                ResidentRoutePayload.STREAM_CODEC,
                ResidentRoutePayload::handle);
        payloadRegistrar.playToServer(SurveyEdit.TYPE, SurveyEdit.STREAM_CODEC, SurveyEdit::handle);
        payloadRegistrar.playToClient(
                SurveySnapshot.TYPE, SurveySnapshot.STREAM_CODEC, SurveySnapshot::handle);
        payloadRegistrar.playToServer(
                VillageTerrainRequest.TYPE,
                VillageTerrainRequest.STREAM_CODEC,
                VillageTerrainRequest::handle);
        payloadRegistrar.playToClient(
                VillageTerrainPayload.TYPE,
                VillageTerrainPayload.STREAM_CODEC,
                VillageTerrainPayload::handle);
        payloadRegistrar.playToClient(
                VillageViewPayload.TYPE,
                VillageViewPayload.STREAM_CODEC,
                VillageViewPayload::handle);
        payloadRegistrar.playToServer(
                VillageActionPayload.TYPE,
                VillageActionPayload.STREAM_CODEC,
                VillageActionPayload::handle);
        payloadRegistrar.playToServer(
                VillageSettingsPayload.TYPE,
                VillageSettingsPayload.STREAM_CODEC,
                VillageSettingsPayload::handle);
        payloadRegistrar.playToServer(
                ClaimVillagePayload.TYPE,
                ClaimVillagePayload.STREAM_CODEC,
                ClaimVillagePayload::handle);
        payloadRegistrar.playToServer(
                RetinuePayload.TYPE, RetinuePayload.STREAM_CODEC, RetinuePayload::handle);
        payloadRegistrar.playToClient(
                MayorDataPayload.TYPE, MayorDataPayload.STREAM_CODEC, MayorDataPayload::handle);
        payloadRegistrar.playToServer(
                LedgerPolicyPayload.TYPE,
                LedgerPolicyPayload.STREAM_CODEC,
                LedgerPolicyPayload::handle);
        payloadRegistrar.playToServer(
                JusticePayload.TYPE, JusticePayload.STREAM_CODEC, JusticePayload::handle);
        payloadRegistrar.playToServer(
                MissionActionPayload.TYPE,
                MissionActionPayload.STREAM_CODEC,
                MissionActionPayload::handle);
        payloadRegistrar.playToServer(
                OpenShopPayload.TYPE, OpenShopPayload.STREAM_CODEC, OpenShopPayload::handle);
        payloadRegistrar.playToServer(
                TalkPayload.TYPE, TalkPayload.STREAM_CODEC, TalkPayload::handle);
        payloadRegistrar.playToClient(
                TalkReplyPayload.TYPE, TalkReplyPayload.STREAM_CODEC, TalkReplyPayload::handle);
        payloadRegistrar.playToClient(
                StreetTalkPayload.TYPE, StreetTalkPayload.STREAM_CODEC, StreetTalkPayload::handle);
        payloadRegistrar.playToClient(
                LedgerDataPayload.TYPE, LedgerDataPayload.STREAM_CODEC, LedgerDataPayload::handle);
        payloadRegistrar.playToClient(
                MissionDataPayload.TYPE,
                MissionDataPayload.STREAM_CODEC,
                MissionDataPayload::handle);
    }
}
