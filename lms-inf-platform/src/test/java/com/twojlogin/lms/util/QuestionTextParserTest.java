package com.twojlogin.lms.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QuestionTextParserTest {
    static final String VALID = "DZIAŁ: Sieci\nPYTANIE 1\nDo czego służy DNS?\nA. Do rozwiązywania nazw\nB. Do drukowania\nC. Do formatowania\nD. Do edycji\nPOPRAWNA: A\n";
    @Test void parsesBomCrLfAndAllTwoHundredQuestions() {
        StringBuilder text = new StringBuilder("\uFEFFDZIAŁ: Sieci\r\n");
        for (int i = 1; i <= 200; i++) text.append("PYTANIE ").append(i).append("\r\nPytanie testowe ").append(i).append("?\r\nA. Pierwsza\r\nB. Druga\r\nC. Trzecia\r\nD. Czwarta\r\nPOPRAWNA: B\r\n\r\n");
        var parsed = QuestionTextParser.parse(text.toString());
        assertEquals(200, parsed.questions().size()); assertTrue(parsed.errors().isEmpty(), parsed.errors().toString());
        assertTrue(parsed.questions().get(199).answers().get(1).correct());
    }
    @Test void keepsMeaningfulCaseAndMultilineCode() {
        var parsed = QuestionTextParser.parse("PYTANIE 1: Wybierz nazwę klasy\nA. ticketcard\nB. ticket-card\nC. TicketCard\nD. ticket_card\nPOPRAWNA: C");
        assertTrue(parsed.errors().isEmpty());
        assertEquals("TicketCard", parsed.questions().get(0).answers().get(2).content());
    }
    @Test void rejectsMissingKeyDuplicateOptionsAndDuplicateNumbers() {
        for (String invalid : new String[]{ VALID.replace("POPRAWNA: A", ""), VALID.replace("B. Do drukowania", "A. Do drukowania"), VALID + VALID, VALID.replace("POPRAWNA: A", "POPRAWNA: A,B"), VALID.replace("D. Do edycji", "D. Do drukowania") })
            assertFalse(QuestionTextParser.parse(invalid).errors().isEmpty(), invalid);
    }
    @Test void rejectsEmptyOversizedAndUnrecognisedInputWithoutTruncating() {
        assertFalse(QuestionTextParser.parse(null).errors().isEmpty());
        assertFalse(QuestionTextParser.parse("x".repeat(1_000_001)).errors().isEmpty());
        assertFalse(QuestionTextParser.parse("Instrukcje poza formatem").errors().isEmpty());
        assertFalse(QuestionTextParser.parse(VALID.replace("Do czego służy DNS?", "x".repeat(4001))).errors().isEmpty());
    }
    @Test void changesSubjectWithoutInventingAQuestion() {
        var parsed = QuestionTextParser.parse(VALID + "\nDZIAŁ: Systemy\n" + VALID.substring(VALID.indexOf("PYTANIE")).replace("PYTANIE 1", "PYTANIE 2").replace("DNS?", "jądro?"));
        assertTrue(parsed.errors().isEmpty());
        assertEquals("Systemy", parsed.questions().get(1).subject());
    }
}
