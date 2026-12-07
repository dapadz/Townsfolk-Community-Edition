package com.eli.townsfolk.village.health;

import com.eli.townsfolk.text.Text;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Stable save keys, enum ordinals are only sent to a matching client. */
public enum Diagnosis {
    NONE,
    COLD,
    FLU,
    POISONING,
    FATIGUE,
    EXHAUSTION,
    BRUISE,
    FRACTURE,
    WOUND,
    INFLAMMATION,
    HEATSTROKE,
    FRAILTY;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Component label() {
        return Text.t("village.health.disease." + key());
    }

    public boolean injury() {
        return this == BRUISE || this == WOUND || this == FRACTURE || this == INFLAMMATION;
    }

    public static Diagnosis byName(String key) {
        for (Diagnosis kind : values()) if (kind.name().equalsIgnoreCase(key)) return kind;
        return NONE;
    }

    static Diagnosis fromNetwork(int id) {
        return id >= 0 && id < values().length ? values()[id] : NONE;
    }
}
