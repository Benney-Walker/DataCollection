package com.bynexlabs.datacollection;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A name reduced to what matters when looking for the same person typed twice: its words, in any order. */
record PersonName(String firstAndLast, String middle, String all) {
    static PersonName of(Map<String, String> data) {
        String first = data.getOrDefault("firstName", "");
        String middle = data.getOrDefault("middleName", "");
        String last = data.getOrDefault("lastName", "");
        return new PersonName(words(first, last), words(middle), words(first, middle, last));
    }

    boolean matches(PersonName other) {
        if (all.isEmpty() || other.all.isEmpty()) return false;
        boolean middleFits = middle.equals(other.middle) || middle.isEmpty() || other.middle.isEmpty();
        return all.equals(other.all) || (!firstAndLast.isEmpty() && firstAndLast.equals(other.firstAndLast) && middleFits);
    }

    /** Ignores case, accents and punctuation. An apostrophe joins (O'Brien is OBrien), anything else separates. */
    private static String words(String... parts) {
        return Stream.of(parts)
                .map(p -> Normalizer.normalize(p, Normalizer.Form.NFD).replaceAll("[\\p{M}'’‘`]", "").toUpperCase(Locale.ROOT))
                .flatMap(p -> Arrays.stream(p.split("[^\\p{L}\\p{N}]+")))
                .filter(w -> !w.isEmpty()).sorted().collect(Collectors.joining(" "));
    }
}
