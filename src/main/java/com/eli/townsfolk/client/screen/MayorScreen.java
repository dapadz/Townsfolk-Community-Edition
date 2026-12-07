package com.eli.townsfolk.client.screen;

import com.eli.townsfolk.client.text.ReadableText;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.ClaimVillagePayload;
import com.eli.townsfolk.network.MayorDataPayload;
import com.eli.townsfolk.network.book.VillageSettingsPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.economy.Economy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.network.PacketDistributor;

/** Presents the mayor's hiring and management options. */
public class MayorScreen extends Screen {
    private final ReadableText readable = new ReadableText();
    private static final int W = 268;
    private static final int H = 236;
    private static final int CTRL = 190;
    private final int mayorId;
    private final String mayorName;
    private final String villageName;
    private int tax;
    private int workStart;
    private int workEnd;
    private final int coffers;
    private final int workers;
    private int exportLevel;
    private final int owned;
    private final int standing;
    private final int needed;
    private final int retinue;
    private final int retinueCap;
    private final String ownerName;
    private final boolean governs;
    private final boolean canClaim;
    private static final int ROW_TAX = 50;
    private static final int ROW_START = 78;
    private static final int ROW_END = 102;
    private static final int ROW_EXPORT = 126;
    private static final int ROW_CHARTER = 212;
    private static final int PAD_X = 8;

    public MayorScreen(MayorDataPayload payload) {
        super(Text.literal(Text.t("text.townsfolk.mayorscreen.village_policy.01604c").getString()));
        this.mayorId = payload.entityId();
        this.villageName = payload.villageName();
        this.mayorName = this.mayorLabel();
        this.tax = payload.tax();
        this.workStart = payload.workStart();
        this.workEnd = payload.workEnd();
        this.coffers = payload.purse();
        this.workers = payload.workers();
        this.exportLevel = payload.exportLevel();
        this.owned = payload.owned();
        this.standing = payload.standing();
        this.needed = payload.needed();
        this.retinue = payload.retinue();
        this.retinueCap = payload.retinueCap();
        this.ownerName = payload.ownerName();
        this.governs = payload.governs();
        this.canClaim = payload.canClaim();
    }

    private String mayorLabel() {
        ClientLevel level = Minecraft.getInstance().level;
        return (level == null ? null : level.getEntity(this.mayorId))
                        instanceof TownsfolkEntity resident
                ? resident.getFolkName()
                : Text.t("text.townsfolk.mayorscreen.the_mayor.5ce717").getString();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int count, int quantity, float factor) {
        graphics.fill(0, 0, this.width, this.height, -2146430960);
    }

    @Override
    protected void renderBlurredBackground(float factor) {}

    @Override
    protected void renderMenuBackground(GuiGraphics graphics) {}

    private int top() {
        return Math.max(4, (this.height - 236) / 2);
    }

    @Override
    protected void init() {
        int amount = (this.width - 268) / 2;
        int count = this.top();
        if (this.owned == 0) {
            Button build =
                    Button.builder(
                                    Text.literal(
                                            this.canClaim
                                                    ? Text.t(
                                                                    "text.townsfolk.mayorscreen.claim_s.ceb32f",
                                                                    this.villageName)
                                                            .getString()
                                                    : Text.t(
                                                                    "text.townsfolk.mayorscreen.not_trusted_enough_to_claim.c86504")
                                                            .getString()),
                                    button -> this.claim(true))
                            .bounds(amount + 8, count + 212, 164, 18)
                            .build();
            build.active = this.canClaim;
            this.addRenderableWidget(build);
        } else if (this.owned == 1) {
            this.addRenderableWidget(
                    Button.builder(
                                    Text.literal(
                                            Text.t(
                                                            "text.townsfolk.mayorscreen.give_up_the_charter.d6a6f2")
                                                    .getString()),
                                    button2 -> this.claim(false))
                            .bounds(amount + 8, count + 212, 164, 18)
                            .build());
        }

        if (this.governs) {
            this.addRenderableWidget(
                    Button.builder(Text.literal("-"), button3 -> this.adjustTax(-1))
                            .bounds(amount + 190, count + 50 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("+"), button4 -> this.adjustTax(1))
                            .bounds(amount + 190 + 56, count + 50 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("-"), button5 -> this.adjustStart(-500))
                            .bounds(amount + 190, count + 78 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("+"), button6 -> this.adjustStart(500))
                            .bounds(amount + 190 + 56, count + 78 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("-"), button7 -> this.adjustEnd(-500))
                            .bounds(amount + 190, count + 102 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("+"), button8 -> this.adjustEnd(500))
                            .bounds(amount + 190 + 56, count + 102 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("-"), button9 -> this.adjustExport(-1))
                            .bounds(amount + 190, count + 126 - 5, 18, 18)
                            .build());
            this.addRenderableWidget(
                    Button.builder(Text.literal("+"), button10 -> this.adjustExport(1))
                            .bounds(amount + 190 + 56, count + 126 - 5, 18, 18)
                            .build());
        }
        this.addRenderableWidget(
                Button.builder(
                                Text.literal(
                                        Text.t("text.townsfolk.mayorscreen.done.e9b450")
                                                .getString()),
                                button11 -> this.onClose())
                        .bounds(amount + 268 - 88, count + 212, 80, 18)
                        .build());
    }

    private void adjustTax(int count) {
        this.tax = Math.max(0, Math.min(5, this.tax + count));
        this.send();
    }

    private void adjustStart(int count) {
        this.workStart = Math.max(0, Math.min(6000, this.workStart + count));
        if (this.workEnd < this.workStart + 2000) {
            this.workEnd = this.workStart + 2000;
        }

        this.send();
    }

    private void adjustEnd(int count) {
        this.workEnd = Math.max(this.workStart + 2000, Math.min(12000, this.workEnd + count));
        this.send();
    }

    private void adjustExport(int count) {
        this.exportLevel = Math.max(0, Math.min(4, this.exportLevel + count));
        this.send();
    }

    private static String exportName(int count) {
        return switch (count) {
            case 0 -> Text.t("text.townsfolk.mayorscreen.none.6eef66").getString();
            case 1 -> Text.t("text.townsfolk.mayorscreen.cautious.d38713").getString();
            case 2 -> Text.t("text.townsfolk.mayorscreen.steady.b3012d").getString();
            case 3 -> Text.t("text.townsfolk.mayorscreen.brisk.5d0389").getString();
            default -> Text.t("text.townsfolk.mayorscreen.aggressive.b46eb2").getString();
        };
    }

    private static String exportHint(int count) {
        return switch (count) {
            case 0 ->
                    Text.t("text.townsfolk.mayorscreen.nothing_is_ever_sold_off.06ec48")
                            .getString();
            case 1 ->
                    Text.t("text.townsfolk.mayorscreen.sells_only_above_384_of_a_good.40f384")
                            .getString();
            case 2 ->
                    Text.t("text.townsfolk.mayorscreen.sells_above_192_of_a_good.e4a67e")
                            .getString();
            case 3 ->
                    Text.t("text.townsfolk.mayorscreen.sells_above_96_of_a_good.49c583")
                            .getString();
            default ->
                    Text.t("text.townsfolk.mayorscreen.keeps_only_48_of_each_good.3ff50a")
                            .getString();
        };
    }

    private void send() {
        PacketDistributor.sendToServer(
                new VillageSettingsPayload(
                        this.mayorId, this.tax, this.workStart, this.workEnd, this.exportLevel));
    }

    private void claim(boolean enabled) {
        PacketDistributor.sendToServer(new ClaimVillagePayload(this.mayorId, enabled));
        this.onClose();
    }

    private static String clock(int count) {
        int amount = (count + 6000) % 24000;
        int amount2 = amount / 1000;
        int amount3 = amount % 1000 * 60 / 1000;
        return String.format("%02d:%02d", amount2, amount3);
    }

    private static String fmt(int count) {
        return Economy.format(count);
    }

    private String trim(String text, int count) {
        return this.font.width(text) <= count
                ? text
                : this.font.plainSubstrByWidth(text, count - this.font.width("...")) + "...";
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.readable.begin(mouseX, mouseY);
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        int amount = (this.width - 268) / 2;
        int count = this.top();
        graphics.fill(amount - 2, count - 2, amount + 268 + 2, count + 236 + 2, -13950696);
        graphics.fill(amount, count, amount + 268, count + 236, -12701146);
        graphics.fill(amount, count, amount + 268, count + 22, -11123409);
        graphics.drawCenteredString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.s_mayor.ca64ea", this.mayorName).getString(),
                amount + 134,
                count + 7,
                -1457046);
        graphics.drawString(this.font, this.villageName, amount + 8, count + 28, -6307702);
        short value = 174;
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.tax.9be70f").getString(),
                amount + 8,
                count + 50,
                -3161168);
        this.readable.draw(
                graphics,
                this.font,
                Text.t("text.townsfolk.mayorscreen.emeralds_per_worker_per_day.c79a11").getString(),
                amount + 50,
                count + 50,
                -11930,
                value - 46);
        graphics.drawCenteredString(
                this.font,
                com.eli.townsfolk.village.economy.VillageEconomy.taxPercent(this.tax) + "%",
                amount + 190 + 37,
                count + 50,
                -1);
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.shift_start.2b2cd4").getString(),
                amount + 8,
                count + 78,
                -3161168);
        graphics.drawCenteredString(
                this.font, clock(this.workStart), amount + 190 + 37, count + 78, -8400416);
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.shift_end.fdd11e").getString(),
                amount + 8,
                count + 102,
                -3161168);
        graphics.drawCenteredString(
                this.font, clock(this.workEnd), amount + 190 + 37, count + 102, -8400416);
        int amount2 = this.workEnd - this.workStart;
        this.readable.draw(
                graphics,
                this.font,
                Text.t("text.townsfolk.mayorscreen.sh_day_incl_a_75m_break.bb1e35", amount2 / 1000)
                        .getString(),
                amount + 8,
                count + 114,
                -4214630,
                value);
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.exports.0e1653").getString(),
                amount + 8,
                count + 126,
                -3161168);
        graphics.drawCenteredString(
                this.font, exportName(this.exportLevel), amount + 190 + 37, count + 126, -2047654);
        this.readable.draw(
                graphics,
                this.font,
                exportHint(this.exportLevel),
                amount + 8,
                count + 126 + 12,
                -4214630,
                value);
        graphics.fill(amount + 8, count + 148, amount + 268 - 8, count + 149, -11123409);
        this.readable.draw(
                graphics,
                this.font,
                Text.t(
                                "text.townsfolk.mayorscreen.village_purse_s_emeralds.e2c897",
                                fmt(this.coffers))
                        .getString(),
                amount + 8,
                count + 154,
                -7353969,
                252);
        this.readable.draw(
                graphics,
                this.font,
                Text.t(
                                "text.townsfolk.mayorscreen.workers_s_tax_takes_s_of_earnings_s_of_sav.55bf15",
                                this.workers,
                                com.eli.townsfolk.village.economy.VillageEconomy.taxPercent(
                                        this.tax))
                        .getString(),
                amount + 8,
                count + 165,
                -4214630,
                252);
        var text =
                this.tax <= 1
                        ? Text.t(
                                        "text.townsfolk.mayorscreen.a_light_purse_the_village_is_content.11dd34")
                                .getString()
                        : (this.tax <= 3
                                ? Text.t("text.townsfolk.mayorscreen.a_fair_levy.eb316e")
                                        .getString()
                                : Text.t(
                                                "text.townsfolk.mayorscreen.a_heavy_levy_resentment_grows.659dce")
                                        .getString());
        this.readable.draw(
                graphics,
                this.font,
                text,
                amount + 8,
                count + 176,
                this.tax <= 1 ? -7353969 : (this.tax <= 3 ? -4214630 : -3110294),
                252);
        graphics.fill(amount + 8, count + 186, amount + 268 - 8, count + 187, -11123409);
        graphics.drawString(
                this.font,
                Text.t("text.townsfolk.mayorscreen.charter.b260c4").getString(),
                amount + 8,
                count + 192,
                -3161168);

        var label =
                switch (this.owned) {
                    case 1 ->
                            this.retinueCap > 0
                                    ? Text.t(
                                                    "text.townsfolk.mayorscreen.held_by_you_s_s_guards_sworn.3c014f",
                                                    this.retinue,
                                                    this.retinueCap)
                                            .getString()
                                    : Text.t("text.townsfolk.mayorscreen.held_by_you.108f04")
                                            .getString();
                    case 2 ->
                            Text.t(
                                            "text.townsfolk.mayorscreen.held_by_s.82a60e",
                                            (this.ownerName.isEmpty()
                                                    ? Text.t(
                                                                    "text.townsfolk.mayorscreen.another.b7c8ff")
                                                            .getString()
                                                    : this.ownerName))
                                    .getString();
                    default ->
                            Text.t("text.townsfolk.mayorscreen.free_town_governs_itself.51d5c9")
                                    .getString();
                };
        this.readable.draw(
                graphics,
                this.font,
                label,
                amount + 62,
                count + 192,
                this.owned == 1 ? -7348086 : (this.owned == 2 ? -3110294 : -4214630),
                192);

        var text2 =
                switch (this.owned) {
                    case 1 ->
                            this.retinueCap > 0
                                    ? Text.t(
                                                    "text.townsfolk.mayorscreen.its_purse_law_and_guards_answer_to_you.831190")
                                            .getString()
                                    : Text.t(
                                                    "text.townsfolk.mayorscreen.yours_build_a_barracks_to_raise_a_retinue.98b20e")
                                            .getString();
                    case 2 ->
                            this.governs
                                    ? Text.t("village.mayor.creative_guest").getString()
                                    : Text.t(
                                                    "text.townsfolk.mayorscreen.only_s_may_set_policy_or_open_its_chests.e27b17",
                                                    (this.ownerName.isEmpty()
                                                            ? Text.t(
                                                                            "text.townsfolk.mayorscreen.its_holder.4d5f39")
                                                                    .getString()
                                                            : this.ownerName))
                                            .getString();
                    default ->
                            this.canClaim
                                    ? Text.t(
                                                    "text.townsfolk.mayorscreen.s_would_hand_the_town_to_you.f81ace",
                                                    this.mayorName)
                                            .getString()
                                    : Text.t(
                                                    "text.townsfolk.mayorscreen.s_s_regard_do_the_notices_on_the_board.3f16d9",
                                                    this.standing,
                                                    this.needed)
                                            .getString();
                };
        this.readable.draw(graphics, this.font, text2, amount + 8, count + 200, -7700882, 252);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.readable.tooltip(graphics, this.font, this.width);
    }

    private void bar(
            GuiGraphics graphics,
            int count,
            int quantity,
            int count2,
            int count3,
            float factor,
            int count4) {
        factor = Math.max(0.0F, Math.min(1.0F, factor));
        graphics.fill(count, quantity, count + count2, quantity + count3, -14476524);
        graphics.fill(count, quantity, count + (int) (count2 * factor), quantity + count3, count4);
    }
}
