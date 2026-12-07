package com.eli.townsfolk.text;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;

/** Language-independent text. Resolve translations only when the client renders them. */
public final class Text {
    private Text() {}

    public static MutableComponent t(String key, Object... args) {
        return Component.translatable(key, args);
    }

    public static MutableComponent literal(Object value) {
        return value instanceof Component component
                ? component.copy()
                : Component.literal(String.valueOf(value));
    }

    public static MutableComponent join(Object... parts) {
        MutableComponent result = Component.empty();
        for (Object part : parts) result.append(literal(part));
        return result;
    }

    public static Component list(List<? extends Component> parts) {
        MutableComponent result = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0)
                result.append(
                        t(
                                i == parts.size() - 1
                                        ? "text.townsfolk.list.last"
                                        : "text.townsfolk.list.separator"));
            result.append(parts.get(i));
        }
        return result;
    }

    public static boolean isEmpty(Component value) {
        return value.equals(Component.empty());
    }

    public static JsonElement json(Component value) {
        return ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
    }

    public static Component fromJson(JsonElement value) {
        return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, value).getOrThrow();
    }

    public static String encode(Component value) {
        return json(value).toString();
    }

    public static JsonArray row(Object... values) {
        JsonArray row = new JsonArray();
        for (Object value : values) {
            if (value instanceof Component component) row.add(json(component));
            else if (value instanceof Number number) row.add(new JsonPrimitive(number));
            else if (value instanceof Boolean bool) row.add(new JsonPrimitive(bool));
            else row.add(String.valueOf(value));
        }
        return row;
    }

    public static Component decode(String value) {
        return fromJson(JsonParser.parseString(value));
    }

    public static void save(CompoundTag tag, String key, Component value) {
        tag.putString(key + "Component", encode(value));
    }

    public static Component legacy(String value) {
        return LegacyText.translate(value);
    }

    public static Component load(CompoundTag tag, String key) {
        if (tag.contains(key + "Component", 8)) return decode(tag.getString(key + "Component"));
        return key.equals("funeralFor")
                ? Component.literal(tag.getString(key))
                : legacy(tag.getString(key));
    }
}
