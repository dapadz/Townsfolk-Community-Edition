package com.eli.townsfolk.village.community;

import com.eli.townsfolk.text.Text;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** A dated entry in the settlement's history with a localized description. */
public class VillageEvent {
    public final long day;
    public final VillageEvent.Kind kind;
    public final Component text;

    public VillageEvent(long day, VillageEvent.Kind kind, Component text) {
        this.day = day;
        this.kind = kind;
        this.text = text;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Day", this.day);
        tag.putString("Kind", this.kind.name());
        Text.save(tag, "Text", this.text);
        return tag;
    }

    public static VillageEvent load(CompoundTag tag) {
        return new VillageEvent(
                tag.getLong("Day"),
                VillageEvent.Kind.byName(tag.getString("Kind")),
                Text.load(tag, "Text"));
    }

    public enum Kind {
        WEDDING(Text.t("text.townsfolk.villageevent.wedding.ee2bf9")),
        BIRTH(Text.t("text.townsfolk.villageevent.birth.7d79ee")),
        BIRTHDAY(Text.t("text.townsfolk.villageevent.birthday.a6b9d6")),
        DEATH(Text.t("text.townsfolk.villageevent.death.d8c7d8")),
        FESTIVAL(Text.t("text.townsfolk.villageevent.festival.9f8f3e")),
        BUILDING(Text.t("text.townsfolk.villageevent.building.9d914b")),
        CRIME(Text.t("text.townsfolk.villageevent.crime.1b5a20")),
        NOTE(Text.t("text.townsfolk.villageevent.note.2c924e"));

        public final Component displayName;

        Kind(Component displayName) {
            this.displayName = displayName;
        }

        static VillageEvent.Kind byName(String text) {
            for (VillageEvent.Kind kind : values()) {
                if (kind.name().equals(text)) {
                    return kind;
                }
            }

            return NOTE;
        }
    }
}
