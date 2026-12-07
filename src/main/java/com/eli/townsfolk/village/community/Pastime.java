package com.eli.townsfolk.village.community;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Describes recreational activities available to residents outside their working hours. */
public final class Pastime {
    public final Pastime.Scene scene;
    public final BlockPos where;
    public final UUID host;
    public final long until;
    public int taking = 1;

    public Pastime(Pastime.Scene scene, BlockPos where, UUID host, long until) {
        this.scene = scene;
        this.where = where;
        this.host = host;
        this.until = until;
    }

    public boolean over(long time) {
        return time >= this.until;
    }

    public boolean hasRoom() {
        return this.taking < this.scene.room;
    }

    public static @Nullable Pastime current(Village village, long time) {
        if (village.pastime == null) {
            return null;
        } else if (village.pastime.over(time)) {
            village.pastime = null;
            return null;
        } else {
            return village.pastime;
        }
    }

    public enum Scene {
        BENCH_CHAT(Text.t("text.townsfolk.pastime.sitting_and_talking.19a8e8"), 2),
        SQUARE_GAME(Text.t("text.townsfolk.pastime.playing_a_game_in_the_square.784342"), 5),
        FISHING_TRIP(Text.t("text.townsfolk.pastime.gone_fishing.ca44c3"), 2),
        MARKET_WALK(Text.t("text.townsfolk.pastime.walking_through_the_market.40cd0a"), 3),
        WATCH_DRILL(Text.t("text.townsfolk.pastime.watching_the_guard_drill.42383b"), 4),
        GRAVE_VISIT(Text.t("text.townsfolk.pastime.visiting_a_grave.bbace3"), 2),
        COUNTRY_WALK(Text.t("text.townsfolk.pastime.out_for_a_walk.bdfcc5"), 2),
        BARD_CROWD(Text.t("text.townsfolk.pastime.listening_to_the_bard.e42d78"), 6);

        public final Component what;
        public final int room;

        Scene(Component what, int room) {
            this.what = what;
            this.room = room;
        }
    }
}
