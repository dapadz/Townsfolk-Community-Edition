package com.eli.townsfolk.resources;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Checks local Markdown links and screenshot usage without fetching external resources. */
class DocumentationTest {
    private static final Path ROOT = Path.of(System.getProperty("townsfolk.projectDir"));
    private static final Path IMAGES = ROOT.resolve("docs/assets");
    private static final Pattern LINK =
            Pattern.compile("(?m)(?:\\]\\(|^ {0,3}\\[[^\\]]+\\]:)\\s*(?:<([^>]+)>|([^\\s)]+))");
    private static final Pattern HTML =
            Pattern.compile("(?i)\\b(?:src|href)=[\\\"']([^\\\"']+)[\\\"']");
    private static final Pattern EXTERNAL = Pattern.compile("^(?:[a-zA-Z][a-zA-Z0-9+.-]*:|//)");
    private static final Pattern IMAGE = Pattern.compile("(?i)\\.(?:png|jpe?g|gif|webp|avif|svg)$");

    private static List<String> links(String body) {
        var result = new ArrayList<String>();
        var markdown = LINK.matcher(body);
        while (markdown.find())
            result.add(markdown.group(1) != null ? markdown.group(1) : markdown.group(2));
        var html = HTML.matcher(body);
        while (html.find()) result.add(html.group(1));
        return result;
    }

    private static void checkTranslation(Path page, TreeSet<String> problems) {
        if (!page.startsWith(ROOT.resolve("docs"))
                || page.startsWith(ROOT.resolve("docs/updates/archive"))) return;
        String name = page.getFileName().toString();
        String other =
                name.endsWith(".ru.md")
                        ? name.replace(".ru.md", ".md")
                        : name.replace(".md", ".ru.md");
        if (!Files.isRegularFile(page.resolveSibling(other)))
            problems.add("Missing translation for " + ROOT.relativize(page));
    }

    @Test
    void localLinksResolveAndEveryScreenshotIsReferenced() throws IOException {
        var linked = new HashSet<Path>();
        var problems = new TreeSet<String>();
        try (var root = Files.list(ROOT);
                var github = Files.walk(ROOT.resolve(".github"));
                var docs = Files.walk(ROOT.resolve("docs"))) {
            var files =
                    Stream.concat(Stream.concat(root, github), docs)
                            .filter(Files::isRegularFile)
                            .toList();
            for (var page : files) {
                if (!page.toString().endsWith(".md")) continue;
                String body = Files.readString(page);
                if (page.equals(ROOT.resolve("README.md"))
                        || page.equals(ROOT.resolve("README_RU.md"))) {
                    if (!body.contains(System.getProperty("townsfolk.jarName")))
                        problems.add("Outdated build name in " + page.getFileName());
                }
                checkTranslation(page, problems);
                for (String target : links(body)) {
                    String path = target.split("[?#]", 2)[0];
                    if (path.isEmpty() || EXTERNAL.matcher(path).find()) continue;
                    String decoded =
                            URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
                    Path file = page.resolveSibling(decoded).normalize();
                    if (!file.startsWith(ROOT)
                            || !Files.exists(file)
                            || !ROOT.toRealPath()
                                    .relativize(file.toRealPath())
                                    .toString()
                                    .equals(ROOT.relativize(file).toString())) {
                        problems.add(ROOT.relativize(page) + " -> " + target);
                    }
                    linked.add(file);
                }
            }
            for (var file : files) {
                if (file.startsWith(IMAGES)
                        && IMAGE.matcher(file.toString()).find()
                        && !linked.contains(file)) {
                    problems.add("Unused image: " + ROOT.relativize(file));
                }
            }
        }
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }
}
