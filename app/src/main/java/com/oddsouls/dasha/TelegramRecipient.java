package com.oddsouls.dasha;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Search prefixes only locate local rows. Sending requires a full name match. */
final class TelegramRecipient {
    static final String NAME_WORD = "[\\p{L}][\\p{L}\\p{M}'’\\-]{1,44}";
    private static final Pattern NAME = Pattern.compile(NAME_WORD + "(?:\\s+" + NAME_WORD + ")?");
    private final String exact;
    private final String chatForm;
    private final Set<String> first, last;
    final String query;

    TelegramRecipient(String spoken, boolean inflect) { this(spoken, inflect, false); }

    static TelegramRecipient forChat(String spoken) { return new TelegramRecipient(spoken, false, true); }

    private TelegramRecipient(String spoken, boolean inflect, boolean chat) {
        exact = spoken;
        chatForm = chat ? normalizedChat(spoken) : null;
        if (chat) {
            first = last = null;
            query = chatForm.startsWith("хайтек") ? "хайт" : chatForm.endsWith("+")
                    ? chatForm.substring(0, chatForm.length() - 1).trim() : spoken;
            return;
        }
        if (!inflect || !NAME.matcher(spoken).matches()) {
            first = last = null;
            query = spoken;
            return;
        }
        String[] parts = normalized(spoken).split(" ");
        String firstName = parts[0];
        String known = firstName(firstName);
        first = known == null ? forms(firstName) : new LinkedHashSet<>(Arrays.asList(known));
        last = parts.length == 2 ? forms(parts[1]) : null;
        String head = prefix(first);
        query = first.size() == 1 && last != null ? head + " " + prefix(last) : head;
    }

    boolean matches(String title) {
        if (chatForm != null) return chatForm.equals(normalizedChat(title));
        if (first == null) return title.trim().equalsIgnoreCase(exact);
        String[] words = normalized(title).split(" ");
        return words.length == (last == null ? 1 : 2) && first.contains(words[0])
                && (last == null || last.contains(words[1]));
    }

    String visibleTitle(String label) {
        if (chatForm == null && first == null) return Order.searchTitle(exact, label) ? exact : null;
        String cleaned = label.trim();
        if (matches(cleaned)) return cleaned;
        int delimiter = cleaned.indexOf(", ");
        if (delimiter <= 0) return null;
        String title = cleaned.substring(0, delimiter);
        return matches(title) ? title : null;
    }

    private static String normalizedChat(String text) {
        return normalized(text).replaceAll("\\s+плюс$", "+").replaceAll("\\s+\\+$", "+")
                .replaceFirst("^хайтэк(?=\\W|$)", "хайтек");
    }

    private static String normalized(String text) {
        return text.trim().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[\\s\\u00a0\\u202f]+", " ");
    }

    private static String firstName(String dative) {
        switch (dative) {
            case "ирине": return "ирина";
            case "ире": return "ира";
            case "анне": return "анна";
            case "наталье": return "наталья";
            case "марии": return "мария";
            default: return null;
        }
    }

    private static Set<String> forms(String word) {
        Set<String> forms = new LinkedHashSet<>();
        forms.add(word);
        if (word.length() < 3) return forms;
        if (word.endsWith("ии")) {
            forms.add(word.substring(0, word.length() - 1) + "я");
            return forms;
        }
        if (word.endsWith("ому") && word.length() > 5) {
            String stem = word.substring(0, word.length() - 3);
            forms.add(stem + "ой");
            forms.add(stem + "ый");
            return forms;
        }
        String stem = word.substring(0, word.length() - 1);
        switch (word.charAt(word.length() - 1)) {
            case 'е': forms.add(stem + "а"); forms.add(stem + "я"); break;
            case 'у': forms.add(stem); break;
            case 'ю': forms.add(stem + "й"); forms.add(stem + "ь"); break;
            case 'й':
                if (word.endsWith("ой") && word.length() > 4) {
                    stem = word.substring(0, word.length() - 2);
                    forms.add(stem + "а");
                    forms.add(stem + "ая");
                }
                break;
            default: break;
        }
        return forms;
    }

    private static String prefix(Set<String> names) {
        String common = null;
        for (String name : names) {
            if (common == null) {
                common = name;
                continue;
            }
            int i = 0;
            while (i < common.length() && i < name.length() && common.charAt(i) == name.charAt(i)) i++;
            common = common.substring(0, i);
        }
        return common;
    }
}
