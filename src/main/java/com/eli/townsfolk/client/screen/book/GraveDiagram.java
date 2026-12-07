package com.eli.townsfolk.client.screen.book;

import static com.eli.townsfolk.client.screen.book.BookUi.*;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** North is up. The diagram and the world projection number the same server-supplied footprints. */
final class GraveDiagram {
    private GraveDiagram() {}

    private record Marker(JsonObject data, BlockPos head, BlockPos foot, String group) {}

    static void draw(BookUi u, Box area, JsonObject report) {
        var markers = new ArrayList<Marker>();
        int minX = Integer.MAX_VALUE,
                minZ = Integer.MAX_VALUE,
                maxX = Integer.MIN_VALUE,
                maxZ = Integer.MIN_VALUE;
        for (String key : new String[] {"graves", "vacant", "obstacles"})
            for (var item : array(report, key)) {
                var data = item.getAsJsonObject();
                var head = BlockPos.of(data.get("pos").getAsLong());
                var foot =
                        yes(data, "legacy")
                                ? head
                                : head.relative(Direction.from2DDataValue(n(data, "facing")));
                markers.add(new Marker(data, head, foot, key));
                minX = Math.min(minX, Math.min(head.getX(), foot.getX()));
                minZ = Math.min(minZ, Math.min(head.getZ(), foot.getZ()));
                maxX = Math.max(maxX, Math.max(head.getX(), foot.getX()));
                maxZ = Math.max(maxZ, Math.max(head.getZ(), foot.getZ()));
            }
        if (markers.isEmpty()) return;
        var panel = area.inset(2);
        u.fill(panel, 0xff1a3636);
        int width = 1 + maxX - minX, height = 1 + maxZ - minZ;
        double scale =
                Math.min(12.0, Math.min((panel.w() - 8.0) / width, (panel.h() - 8.0) / height));
        int size = Math.max(2, (int) scale);
        int left = panel.x() + (int) ((panel.w() - width * scale) / 2);
        int top = panel.y() + (int) ((panel.h() - height * scale) / 2);
        int number = 0;
        for (var marker : markers) {
            number++;
            var data = marker.data;
            boolean vacant = marker.group.equals("vacant"), blocked = data.has("reason");
            boolean marked = yes(report, "marked") || n(report, "markedGraves") > 0;
            int color =
                    blocked
                            ? RED
                            : data.has("from")
                                    ? 0xffff8c30
                                    : vacant
                                            ? marked ? 0xffd697ff : GREEN
                                            : yes(data, "reserved") ? GOLD : 0xff63caff;
            String label =
                    data.has("name")
                            ? str(data, "name")
                            : tr(
                                    "village.graves."
                                            + (blocked
                                                    ? str(data, "reason")
                                                    : vacant
                                                            ? "vacant"
                                                            : yes(data, "legacy")
                                                                    ? "protected"
                                                                    : yes(data, "reserved")
                                                                            ? "reserved"
                                                                            : "occupied"));
            if (data.has("model")) label += " · " + tr("village.parish.style" + n(data, "model"));
            if (data.has("from"))
                label += " · " + BlockPos.of(data.get("from").getAsLong()).toShortString() + " →";
            for (var p :
                    marker.head == marker.foot
                            ? new BlockPos[] {marker.head}
                            : new BlockPos[] {marker.head, marker.foot}) {
                int x = left + (int) ((p.getX() - minX) * scale),
                        z = top + (int) ((p.getZ() - minZ) * scale);
                var cell = new Box(x, z, size, size);
                u.fill(
                        cell,
                        p == marker.head || blocked ? color : vacant ? 0xff417357 : 0xff846b54);
                if (size >= 5 && vacant) u.fill(cell.inset(1), 0xff1a3636);
                if (size >= 6 && !vacant && !blocked && p == marker.foot)
                    u.fill(cell.inset(size / 3), yes(data, "reserved") ? GOLD : 0xffeda28b);
                u.tip(cell, "#" + number + "  " + label + "  ·  " + marker.head.toShortString());
                if (data.has("id"))
                    u.hit(cell, () -> u.send("grave_card", UUID.fromString(str(data, "id")), 0));
            }
        }
    }
}
