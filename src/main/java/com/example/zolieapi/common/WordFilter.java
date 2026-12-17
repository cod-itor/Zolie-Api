package com.example.zolieapi.common;

import java.text.Normalizer;
import java.util.Collection;
import java.util.Locale;
import lombok.experimental.UtilityClass;

@UtilityClass
public class WordFilter {

    public String normalize(String word) {
        String cleaned = Texts.clean(word);
        return cleaned == null ? null : cleaned.toLowerCase(Locale.ROOT);
    }

    public boolean containsAny(String text, Collection<String> words) {
        if (text == null || words.isEmpty()) {
            return false;
        }
        String haystack = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return words.stream().anyMatch(word -> word != null && !word.isEmpty() && matches(haystack, word));
    }

    private boolean matches(String text, String word) {
        if (!isLatinWord(word)) {
            return text.contains(word);
        }
        int from = 0;
        int found;
        while ((found = text.indexOf(word, from)) >= 0) {
            int end = found + word.length();
            boolean startsWord = found == 0 || !Character.isLetterOrDigit(text.codePointBefore(found));
            boolean endsWord = end == text.length() || !Character.isLetterOrDigit(text.codePointAt(end));
            if (startsWord && endsWord) {
                return true;
            }
            from = found + 1;
        }
        return false;
    }

    private boolean isLatinWord(String word) {
        return isLatinLetterOrDigit(word.charAt(0)) && isLatinLetterOrDigit(word.charAt(word.length() - 1));
    }

    private boolean isLatinLetterOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }
}
