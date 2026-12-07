package com.eli.townsfolk.text;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/**
 * One-time import of the mod's own English narrative saved by 1.8.1. Names and unknown/custom text
 * stay literal. Never applied to chat or live packets.
 */
final class LegacyText {
    private static final Map<String, String> EXACT = new HashMap<>();
    private static final List<Rule> RULES = new ArrayList<>();

    static {
        try (InputStream stream =
                LegacyText.class.getResourceAsStream(
                        "/assets/townsfolk/localization/legacy.json")) {
            if (stream == null) throw new IllegalStateException("Missing legacy localization data");
            JsonObject data =
                    JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                            .getAsJsonObject();
            for (var entry : data.getAsJsonObject("exact").entrySet())
                EXACT.put(entry.getKey(), entry.getValue().getAsString());
            for (JsonElement element : data.getAsJsonArray("rules")) {
                JsonObject rule = element.getAsJsonObject();
                String[] parts = rule.get("template").getAsString().split("%s", -1);
                StringBuilder regex = new StringBuilder("^");
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) regex.append("(.+?)");
                    regex.append(Pattern.quote(parts[i].replace("%%", "%")));
                }
                regex.append("$");
                boolean[] nested = new boolean[parts.length - 1];
                for (JsonElement index : rule.getAsJsonArray("nested"))
                    nested[index.getAsInt()] = true;
                RULES.add(
                        new Rule(
                                Pattern.compile(
                                        regex.toString(),
                                        Pattern.CASE_INSENSITIVE
                                                | Pattern.UNICODE_CASE
                                                | Pattern.DOTALL),
                                rule.get("key").getAsString(),
                                nested));
            }
        } catch (java.io.IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private LegacyText() {}

    static Component translate(String value) {
        return translate(value, 0);
    }

    private static Component translate(String value, int depth) {
        if (value.isEmpty()) return Component.empty();
        if (depth > 8 || value.length() > 8192) return Component.literal(value);
        String key = EXACT.get(value.toLowerCase(Locale.ROOT));
        if (key != null) return Text.t(key);
        for (Rule rule : RULES) {
            Matcher match = rule.pattern.matcher(value);
            if (!match.matches()) continue;
            Object[] args = new Object[rule.nested.length];
            for (int i = 0; i < args.length; i++) {
                String argument = match.group(i + 1);
                args[i] =
                        rule.nested[i]
                                ? translate(argument, depth + 1)
                                : Component.literal(argument);
            }
            return Text.t(rule.key, args);
        }
        return Component.literal(value);
    }

    private record Rule(Pattern pattern, String key, boolean[] nested) {}
}
