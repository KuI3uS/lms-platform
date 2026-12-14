package com.twojlogin.lms.util;

import com.twojlogin.lms.dto.QuestionImportDto.*;
import java.util.*;
import java.util.regex.Pattern;

public final class QuestionTextParser {
    public static final int MAX_SOURCE_LENGTH = 1_000_000;
    public static final int MAX_QUESTIONS = 1000;
    private static final Pattern HEADER = Pattern.compile("^(?:PYTANIE|QUESTION)\\s+(\\d{1,9})\\s*(?:[:.\\-—]\\s*(.*))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPTION = Pattern.compile("^([A-D])[.)]\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern KEY = Pattern.compile("^(?:POPRAWNA(?: ODPOWIED[ŹZ])?|CORRECT(?: ANSWER)?)\\s*:\\s*([A-D])\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBJECT = Pattern.compile("^(?:DZIA[ŁL]|SUBJECT)\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private QuestionTextParser() {}

    public static Parsed parse(String source) {
        List<Item> items = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (source == null || source.isBlank()) return new Parsed(List.of(), List.of("Wczytaj plik TXT z pytaniami."));
        if (source.length() > MAX_SOURCE_LENGTH) return new Parsed(List.of(), List.of("Plik przekracza limit 1 000 000 znaków."));
        Builder current = null;
        String subject = "Ogólne";
        Set<Integer> numbers = new HashSet<>();
        Set<String> stems = new HashSet<>();
        int lineNumber = 0;
        for (String raw : source.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            lineNumber++;
            String line = raw.strip();
            if (line.isEmpty() || line.equals("```") || line.equals("```text") || line.startsWith("# ")) continue;
            var header = HEADER.matcher(line);
            var section = SUBJECT.matcher(line);
            if (header.matches() || section.matches()) {
                if (current != null) finish(current, items, errors, numbers, stems);
                current = null;
                if (section.matches()) {
                    subject = section.group(1).strip();
                    if (subject.length() > 160) errors.add("Wiersz " + lineNumber + ": nazwa działu może mieć do 160 znaków.");
                } else {
                    if (items.size() >= MAX_QUESTIONS) {
                        errors.add("Jeden plik może zawierać do 1000 pytań.");
                        return new Parsed(List.copyOf(items), List.copyOf(errors));
                    }
                    current = new Builder(Integer.parseInt(header.group(1)), subject);
                    if (header.group(2) != null) current.stem.append(header.group(2));
                }
                continue;
            }
            if (current == null) {
                errors.add("Wiersz " + lineNumber + ": oczekiwano nagłówka PYTANIE 1 lub DZIAŁ: nazwa.");
                if (errors.size() >= 30) break;
                continue;
            }
            var option = OPTION.matcher(line);
            var key = KEY.matcher(line);
            if (option.matches()) {
                int index = option.group(1).toUpperCase(Locale.ROOT).charAt(0) - 'A';
                if (current.options.containsKey(index)) errors.add("Pytanie " + current.number + ": odpowiedź " + option.group(1) + " występuje więcej niż raz.");
                current.options.put(index, new StringBuilder(option.group(2)));
                current.field = index;
            } else if (key.matches()) {
                if (current.correct != null) errors.add("Pytanie " + current.number + ": podano więcej niż jeden klucz poprawnej odpowiedzi.");
                current.correct = key.group(1).toUpperCase(Locale.ROOT).charAt(0) - 'A';
                current.field = -2;
            } else if (line.matches("(?i)^(?:POPRAWNA(?: ODPOWIED[ŹZ])?|CORRECT(?: ANSWER)?)\\s*:.*")) {
                errors.add("Pytanie " + current.number + ": użyj formatu POPRAWNA: A, B, C lub D.");
            } else if (current.field == -2) {
                errors.add("Pytanie " + current.number + ": nieoczekiwany tekst po kluczu odpowiedzi.");
            } else {
                StringBuilder target = current.field < 0 ? current.stem : current.options.get(current.field);
                if (!target.isEmpty()) target.append('\n');
                target.append(raw.stripTrailing());
            }
        }
        if (current != null) finish(current, items, errors, numbers, stems);
        if (items.isEmpty() && errors.isEmpty()) errors.add("Nie znaleziono pytań. Użyj nagłówków PYTANIE 1, PYTANIE 2 itd.");
        return new Parsed(List.copyOf(items), List.copyOf(errors));
    }

    public static String normalized(String text) {
        // Case and punctuation can be meaningful, e.g. TicketCard vs ticketcard.
        return java.text.Normalizer.normalize(text == null ? "" : text, java.text.Normalizer.Form.NFC).strip().replaceAll("\\s+", " ");
    }

    private static void finish(Builder b, List<Item> items, List<String> errors, Set<Integer> numbers, Set<String> stems) {
        String prefix = "Pytanie " + b.number + ": ";
        String stem = b.stem.toString().strip();
        if (b.number < 1 || !numbers.add(b.number)) errors.add(prefix + "numer musi być dodatni i niepowtarzalny.");
        if (stem.isEmpty() || stem.length() > 4000) errors.add(prefix + "treść musi mieć od 1 do 4000 znaków.");
        if (!stems.add(normalized(stem))) errors.add(prefix + "treść tego pytania występuje już w pliku.");
        if (b.options.size() != 4) errors.add(prefix + "wymagane są dokładnie cztery odpowiedzi: A, B, C i D.");
        if (b.correct == null) errors.add(prefix + "brakuje klucza POPRAWNA: A, B, C lub D.");
        List<Option> answers = new ArrayList<>();
        Set<String> unique = new HashSet<>();
        for (int index = 0; index < 4; index++) {
            String text = b.options.getOrDefault(index, new StringBuilder()).toString().strip();
            if (text.isEmpty() || text.length() > 1000) errors.add(prefix + "odpowiedź " + (char) ('A' + index) + " musi mieć od 1 do 1000 znaków.");
            if (!unique.add(normalized(text))) errors.add(prefix + "odpowiedzi muszą być różne.");
            answers.add(new Option(text, Objects.equals(b.correct, index)));
        }
        items.add(new Item(b.number, stem, List.copyOf(answers), b.subject));
    }

    private static final class Builder {
        final int number;
        final String subject;
        final StringBuilder stem = new StringBuilder();
        final Map<Integer, StringBuilder> options = new HashMap<>();
        Integer correct;
        int field = -1;
        Builder(int number, String subject) { this.number = number; this.subject = subject; }
    }
}
