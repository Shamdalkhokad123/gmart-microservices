package com.gmart.service;

import com.gmart.entity.Product;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds the products closest to a search text that matched nothing as typed: "tomatoe", "bananna",
 * "mikl", "ice creem", "pop corn", "tomatoes". Works word by word on the names (all four languages),
 * and gives back only the best group, so a clear match isn't followed by doubtful ones.
 *
 * <p>Short words are easy to turn into a different word (coke / cone), so the fewer the letters,
 * the smaller the mistake that is accepted.
 */
final class SpellingMatcher {

    private static final int MAX_QUERY_CHARS = 80;
    private static final int MAX_QUERY_WORDS = 6;

    private static final int TYPO = 10;
    private static final int UNFINISHED_WORD = 3;
    private static final int IN_DESCRIPTION = 15;
    private static final int IN_CATEGORY = 40;
    private static final int WORD_MISSING = 1000;
    private static final int NONE = Integer.MAX_VALUE;

    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern ACCENTS = Pattern.compile("[\\u0300-\\u036f\\u093c\\u0cbc]");
    private static final Pattern QUANTITY = Pattern.compile("\\d+(\\p{L}{1,3})?");

    /** Words that say nothing about which product is meant. */
    private static final Set<String> FILLER = Set.of(
            "a", "an", "the", "of", "and", "or", "with", "for", "in", "to", "some", "me", "i", "my",
            "buy", "need", "want", "best", "good", "cheap", "fresh", "organic", "new", "online", "price",
            "kg", "g", "gm", "gram", "grams", "kilo", "l", "ml", "litre", "liter", "ltr",
            "pack", "packet", "pcs", "piece", "pieces", "dozen", "box", "bottle");

    private static final Set<String> CATEGORY_WORDS = Set.of("vegetable", "fruit");

    /** Letters people mix up because they sound the same. */
    private static final List<String> SOUND_ALIKE = List.of("ckq", "csz", "iey", "vw", "gj", "ae", "ou");

    private SpellingMatcher() {
    }

    static List<Product> closest(Collection<Product> products, String query) {
        List<String> wanted = joinKnownPairs(queryWords(query));
        if (wanted.isEmpty()) return List.of();
        String joined = wanted.size() > 1 ? String.join("", wanted) : null;

        Map<String, Integer> seen = new HashMap<>();
        List<Product> best = new ArrayList<>();
        int bestCost = NONE;
        for (Product p : products) {
            int cost = cost(p, wanted, joined, seen);
            if (cost == NONE || cost > bestCost) continue;
            if (cost < bestCost) {
                best.clear();
                bestCost = cost;
            }
            best.add(p);
        }
        return best;
    }

    /**
     * Products meant by a search with a Hindi, Marathi or Kannada word in English letters ("pyaz 1 kg",
     * "basmati chawal"). Every word must fit exactly; empty when the text has no such word.
     */
    static List<Product> translated(Collection<Product> products, String query) {
        List<String> wanted = joinKnownPairs(queryWords(query));
        if (wanted.stream().allMatch(w -> GroceryWords.meanings(w).isEmpty())) return List.of();
        // "sabzi" and "phal" are whole categories; other words only count in the name ("anda" isn't all of the dairy)
        boolean category = wanted.size() == 1 && GroceryWords.meanings(wanted.get(0)).stream().anyMatch(CATEGORY_WORDS::contains);
        return products.stream().filter(p -> {
            Collection<String> words = category ? words(p.getProductCategory()) : nameWords(p);
            return wanted.stream().allMatch(w -> GroceryWords.meanings(w).isEmpty() ? words.contains(w) : means(w, words));
        }).toList();
    }

    /** "kali mirch" is pepper, not a kind of chilli. */
    private static List<String> joinKnownPairs(List<String> words) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String pair = i + 1 < words.size() ? words.get(i) + words.get(i + 1) : "";
            if (GroceryWords.meanings(pair).isEmpty()) {
                result.add(words.get(i));
            } else {
                result.add(pair);
                i++;
            }
        }
        return result;
    }

    private static boolean means(String wanted, Collection<String> words) {
        Set<String> meanings = GroceryWords.meanings(wanted);
        return !meanings.isEmpty() && words.stream().anyMatch(w -> meanings.contains(w)
                || meanings.contains(singular(w)) || (w.endsWith("s") && meanings.contains(w.substring(0, w.length() - 1))));
    }

    private static Set<String> nameWords(Product p) {
        Set<String> names = new LinkedHashSet<>();
        for (String name : Arrays.asList(p.getProductName(), p.getNameHi(), p.getNameMr(), p.getNameKn())) {
            List<String> words = words(name);
            names.addAll(words);
            for (int i = 1; i < words.size(); i++) names.add(words.get(i - 1) + words.get(i)); // "icecream"
        }
        return names;
    }

    private static int cost(Product p, List<String> wanted, String joined, Map<String, Integer> seen) {
        Set<String> names = nameWords(p);
        List<String> category = null;
        List<String> description = null;

        int total = 0;
        int missing = 0;
        boolean named = false;
        for (String word : wanted) {
            int cost = means(word, names) ? 0 : cheapest(word, names, seen);
            if (cost != NONE) {
                named = true;
            } else {
                if (category == null) category = words(p.getProductCategory());
                cost = plus(cheapest(word, category, seen), IN_CATEGORY);
                if (cost == NONE) {
                    // the description only counts when the word is written the same way
                    if (description == null) description = words(p.getProductDesc());
                    if (description.contains(word)) cost = IN_DESCRIPTION;
                }
            }
            if (cost == NONE) missing++;
            else total += cost;
        }

        int result = NONE;
        if (missing == 0) {
            result = total;
        } else if (named && missing * 2 <= wanted.size()) { // "amul buttr": show the butter we do have
            result = total + missing * WORD_MISSING;
        }
        if (joined != null) { // "pop corn"
            result = Math.min(result, cheapest(joined, names, seen));
        }
        return result;
    }

    private static int cheapest(String wanted, Collection<String> words, Map<String, Integer> seen) {
        int best = NONE;
        for (String word : words) {
            best = Math.min(best, seen.computeIfAbsent(wanted + ' ' + word, k -> wordCost(wanted, word)));
            if (best == 0) break;
        }
        return best;
    }

    /** 0 = the same word, higher = a bigger mistake, NONE = a different word. */
    static int wordCost(String wanted, String word) {
        String q = singular(wanted);
        String w = singular(word);
        if (q.equals(w)) return 0;
        if (q.length() >= 3 && w.startsWith(q)) return 0;
        if (q.length() >= 4 && w.contains(q)) return 0;

        int allowed = q.length() < 4 ? 0 : q.length() < 8 ? 1 : 2;
        if (allowed == 0 || w.length() < 3 || !sameStart(q, w)) return NONE;

        int[] distance = distances(q, w);
        int whole = distance[w.length()];
        if (whole <= allowed && !(q.length() == 4 && w.length() == 4 && !soundsAlike(q, w))) return whole * TYPO;
        if (q.length() >= 5) { // still typing: compare with the beginning of the word
            int start = NONE;
            for (int i = 3; i < w.length(); i++) start = Math.min(start, distance[i]);
            if (start <= allowed) return start * TYPO + UNFINISHED_WORD;
        }
        return NONE;
    }

    /** The first letter is almost always typed right; without this "price" would find rice. */
    private static boolean sameStart(String a, String b) {
        return alike(a.charAt(0), b.charAt(0)) || (a.charAt(0) == b.charAt(1) && a.charAt(1) == b.charAt(0));
    }

    /** Four-letter words of equal length: letters swapped (mikl) or one that sounds the same (milc). */
    private static boolean soundsAlike(String a, String b) {
        for (int i = 0; i < a.length(); i++) {
            if (a.charAt(i) == b.charAt(i) || alike(a.charAt(i), b.charAt(i))) continue;
            if (i + 1 < a.length() && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)) {
                i++;
                continue;
            }
            return false;
        }
        return true;
    }

    private static boolean alike(char a, char b) {
        if (a == b) return true;
        if (isVowelSign(a) && isVowelSign(b)) return true;
        return SOUND_ALIKE.stream().anyMatch(group -> group.indexOf(a) >= 0 && group.indexOf(b) >= 0);
    }

    private static boolean isVowelSign(char c) {
        int type = Character.getType(c);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK;
    }

    /** Edits (add, drop, change a letter, swap two neighbours) from {@code a} to each beginning of {@code b}. */
    private static int[] distances(String a, String b) {
        int[] beforeLast = null;
        int[] last = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) last[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] row = new int[b.length() + 1];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int change = last[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                row[j] = Math.min(change, Math.min(last[j], row[j - 1]) + 1);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    row[j] = Math.min(row[j], beforeLast[j - 2] + 1);
                }
            }
            beforeLast = last;
            last = row;
        }
        return last;
    }

    private static String singular(String word) {
        int n = word.length();
        if (n < 4 || !word.endsWith("s") || word.endsWith("ss")) return word;
        if (n > 4 && word.endsWith("ies")) return word.substring(0, n - 3) + "y";
        if (n > 4 && (word.endsWith("oes") || word.endsWith("xes") || word.endsWith("ches") || word.endsWith("shes"))) {
            return word.substring(0, n - 2);
        }
        return word.substring(0, n - 1);
    }

    private static List<String> queryWords(String query) {
        if (query == null) return List.of();
        String text = query.length() > MAX_QUERY_CHARS ? query.substring(0, MAX_QUERY_CHARS) : query;
        return words(text).stream()
                .filter(w -> !FILLER.contains(w) && !QUANTITY.matcher(w).matches())
                .distinct()
                .limit(MAX_QUERY_WORDS)
                .toList();
    }

    private static List<String> words(String text) {
        if (text == null || text.isBlank()) return List.of();
        String plain = ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
        return NOT_A_WORD.splitAsStream(plain).filter(w -> !w.isEmpty()).toList();
    }

    private static int plus(int cost, int extra) {
        return cost == NONE ? NONE : cost + extra;
    }
}
