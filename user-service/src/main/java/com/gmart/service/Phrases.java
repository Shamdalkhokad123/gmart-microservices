package com.gmart.service;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hindi, Marathi and Kannada for alerts and emails, from i18n/phrases.txt. Works like i18n-phrases.ts of the website,
 * which translates the same messages in the bell. A text that isn't listed stays in English.
 *
 * <p>Marks in a text: {n} and {m} are numbers, {s} is a delivery slot, {a} and {b} are anything else.
 */
final class Phrases {

    static final String ENGLISH = "en";
    private static final List<String> LANGUAGES = List.of("hi", "mr", "kn");
    /** How the profile stores them. */
    static final Map<String, String> CODES = Map.of("English", ENGLISH, "Hindi", "hi", "Marathi", "mr", "Kannada", "kn");

    private static final Pattern MARK = Pattern.compile("\\{([nmsab])}");
    /** What order-service's DeliverySlots.label writes: "Sat 26 Dec, 5 PM to 7 PM". */
    private static final String SLOT = "[A-Z][a-z]{2} \\d{1,2} [A-Z][a-z]{2}, [\\d:]+ [AP]M to [\\d:]+ [AP]M";
    private static final Pattern SLOT_PARTS = Pattern.compile("([A-Z][a-z]{2}) (\\d{1,2}) ([A-Z][a-z]{2}), (.+) to (.+)");

    private record Template(String text, List<String> marks, Pattern pattern) {
    }

    private static final Map<String, String[]> ROWS = read();
    /** Those with the most fixed text first, so the closest one wins. */
    private static final List<Template> TEMPLATES = ROWS.keySet().stream().filter(t -> MARK.matcher(t).find())
            .sorted(Comparator.comparingInt((String t) -> MARK.matcher(t).replaceAll("").length()).reversed())
            .map(Phrases::template).toList();

    private Phrases() {
    }

    /** The code of a language as the profile stores it ("Hindi"); English when unknown. */
    static String code(String profileLanguage) {
        return profileLanguage == null ? ENGLISH : CODES.getOrDefault(profileLanguage.trim(), ENGLISH);
    }

    /** A listed text with its marks filled in, in order of first appearance. */
    static String fill(String lang, String text, Object... args) {
        Map<String, String> values = new HashMap<>();
        Matcher m = MARK.matcher(text);
        int i = 0;
        while (m.find()) {
            if (!values.containsKey(m.group(1))) values.put(m.group(1), String.valueOf(args[i++]));
        }
        return fillMarks(in(lang, text), values);
    }

    /** A finished English message, such as an alert from order-service. Never half translated. */
    static String translate(String lang, String text) {
        int column = LANGUAGES.indexOf(lang);
        if (column < 0 || text == null || text.isBlank()) return text;
        if (ROWS.containsKey(text)) return in(lang, text);
        if (text.matches(SLOT)) return slot(column, text);
        for (Template t : TEMPLATES) {
            Matcher m = t.pattern().matcher(text);
            if (!m.matches()) continue;
            Map<String, String> values = new HashMap<>();
            for (int i = 0; i < t.marks().size(); i++) values.put(t.marks().get(i), translate(lang, m.group(i + 1)));
            return fillMarks(in(lang, t.text()), values);
        }
        String[] sentences = text.split("(?<=[.!?])\\s+");
        if (sentences.length < 2) return text;
        List<String> done = new ArrayList<>();
        for (String s : sentences) {
            String translated = translate(lang, s);
            if (translated.equals(s)) return text;
            done.add(translated);
        }
        return String.join(" ", done);
    }

    private static String in(String lang, String text) {
        int column = LANGUAGES.indexOf(lang);
        String[] row = column < 0 ? null : ROWS.get(text);
        return row == null ? text : row[column];
    }

    private static String fillMarks(String text, Map<String, String> values) {
        return MARK.matcher(text).replaceAll(m -> Matcher.quoteReplacement(values.getOrDefault(m.group(1), m.group())));
    }

    private static String slot(int column, String text) {
        Matcher m = SLOT_PARTS.matcher(text);
        String lang = LANGUAGES.get(column);
        return m.matches() ? in(lang, m.group(1)) + ", " + m.group(2) + " " + in(lang, m.group(3)) + ", " + m.group(4) + " – " + m.group(5) : text;
    }

    private static Template template(String text) {
        List<String> marks = new ArrayList<>();
        StringBuilder regex = new StringBuilder();
        Matcher m = MARK.matcher(text);
        int from = 0;
        while (m.find()) {
            regex.append(Pattern.quote(text.substring(from, m.start())));
            marks.add(m.group(1));
            regex.append(switch (m.group(1)) {
                case "n", "m" -> "(\\d[\\d.,]*)";
                case "s" -> "(" + SLOT + ")";
                default -> "(.+?)";
            });
            from = m.end();
        }
        regex.append(Pattern.quote(text.substring(from)));
        return new Template(text, marks, Pattern.compile(regex.toString(), Pattern.DOTALL));
    }

    /** Blocks of four lines: English, Hindi, Marathi, Kannada. Lines with # at the start are notes. */
    private static Map<String, String[]> read() {
        String file;
        try {
            file = new ClassPathResource("i18n/phrases.txt").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> lines = file.lines().filter(l -> !l.isBlank() && !l.startsWith("# ")).toList();
        if (lines.size() % 4 != 0) throw new IllegalStateException("i18n/phrases.txt: a translation is missing");
        Map<String, String[]> rows = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i += 4) {
            if (rows.put(lines.get(i), new String[]{lines.get(i + 1), lines.get(i + 2), lines.get(i + 3)}) != null) {
                throw new IllegalStateException("i18n/phrases.txt: twice in the list: " + lines.get(i));
            }
        }
        return rows;
    }

    /** For tests. */
    static Map<String, String[]> rows() {
        return ROWS;
    }
}
