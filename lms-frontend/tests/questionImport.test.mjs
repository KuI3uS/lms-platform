import assert from "node:assert/strict";
import test from "node:test";
import { readFileSync } from "node:fs";
import { QUESTION_IMPORT_TEMPLATE, QUESTION_IMPORT_PROMPT } from "../src/utils/questionImport.js";
import { UI_MESSAGES } from "../src/utils/localization.js";
import messages from "../src/i18n/questionImportMessages.js";

test("the downloadable template uses the real TXT contract with exactly four labelled answers", () => {
    const questions = QUESTION_IMPORT_TEMPLATE.split(/(?=PYTANIE \d+\n)/).slice(1);
    assert.equal(questions.length, 2);
    for (const question of questions) {
        assert.equal((question.match(/^[A-D]\. /gm) || []).length, 4);
        assert.equal((question.match(/^POPRAWNA: [A-D]$/gm) || []).length, 1);
    }
    assert.match(QUESTION_IMPORT_TEMPLATE, /DZIAŁ: Sieci komputerowe/);
    assert.match(QUESTION_IMPORT_TEMPLATE, /DZIAŁ: Systemy operacyjne/);
    assert.match(QUESTION_IMPORT_PROMPT, /200/);
    assert.match(QUESTION_IMPORT_PROMPT, /Nie stosuj „wszystkie powyższe”/);
});

test("new import and assessment copy has complete EN/ES translations with matching parameters", () => {
    const params = value => [...value.matchAll(/\{(\w+)\}/g)].map(match => match[1]).sort();
    for (const [source, translations] of Object.entries(messages)) {
        for (const language of ["en", "es"]) {
            assert.ok(translations[language]);
            assert.deepEqual(params(source), params(translations[language]), source);
        }
    }
    for (const file of ["QuestionTextImport.jsx", "ClassTestAttemptAdmin.jsx", "ExamMistakeReview.jsx", "QuestionPoolActions.jsx"]) {
        const importer = readFileSync(new URL(`../src/components/${file}`, import.meta.url), "utf8");
        for (const [, source] of importer.matchAll(/\bt\("([^"\n]+)"/g)) assert.ok(UI_MESSAGES[source], source);
    }
});

test("existing test settings save independently of the TXT preview and the open/close control", () => {
    const page = readFileSync(new URL("../src/components/QuestionTextImport.jsx", import.meta.url), "utf8");
    const editor = page.slice(page.indexOf("function ExamSettings("), page.indexOf("export default function QuestionTextImport"));
    assert.match(editor, /\/questions\/module\/\$\{moduleId\}\/import\/settings/);
    assert.match(editor, /method: "PUT"/);
    assert.match(editor, /questionCount: Number\(count\), durationMinutes: Number\(minutes\)/);
    assert.match(editor, /Math.min\(200, settings.poolSize\)/);
    assert.match(editor, /name="durationMinutes" required min="5" max="180"/);
    assert.doesNotMatch(editor, /previewToken|settings\.open|\/availability/);
    assert.match(page, /<ExamSettings moduleId=\{moduleId\}/);
    assert.match(page, /onSaved=\{updated => \{ invalidate\(\); setSettings\(updated\); \}\}/);
});

test("bulk removal is visible outside the import and reset accordions", () => {
    const page = readFileSync(new URL("../src/pages/AdminQuestionsPage.jsx", import.meta.url), "utf8");
    const pool = readFileSync(new URL("../src/components/QuestionPoolActions.jsx", import.meta.url), "utf8");
    const reset = readFileSync(new URL("../src/components/ClassTestAttemptAdmin.jsx", import.meta.url), "utf8");
    assert.ok(page.indexOf("<QuestionPoolActions") < page.indexOf("<QuestionTextImport"));
    assert.match(pool, /aria-label=\{t\("Zarządzanie pulą pytań"\)\}/);
    assert.doesNotMatch(pool, /<details/);
    assert.match(pool, /confirmation !== "USUŃ"/);
    assert.match(pool, /settings\.activeAttempts > 0/);
    assert.match(pool, /poolToken: settings\.poolToken/);
    assert.match(pool, /if \(!approved \|\| !active\.current\) return/);
    assert.doesNotMatch(reset, /clearPool|clearConfirmation/);
});

test("closing hides cached scores as well as history without waiting for a reload", () => {
    const attempt = readFileSync(new URL("../src/pages/ExamAttemptPage.jsx", import.meta.url), "utf8");
    const list = readFileSync(new URL("../src/pages/ExamsPage.jsx", import.meta.url), "utf8");
    assert.match(attempt, /failure\?\.status !== 410/);
    assert.match(attempt, /setUnavailable\(true\)/);
    assert.match(attempt, /setAttempt\(null\)/);
    assert.match(attempt, /pollExamData\(/);
    assert.match(list, /setHistory\(results\)/);
    assert.match(list, /setHistory\(null\)/);
    assert.equal(list.match(/pollExamData\(/g).length, 2);
});

test("student page uses server-restored answers, an authoritative deadline and final confirmation", () => {
    const page = readFileSync(new URL("../src/pages/ExamAttemptPage.jsx", import.meta.url), "utf8");
    assert.match(page, /data\.savedAnswers/);
    assert.match(page, /data\.answerRevision/);
    assert.match(page, /attempt\.deadline \|\| attempt\.expiresAt/);
    assert.match(page, /method: "PUT"/);
    assert.match(page, /confirm\(\{ title: t\("Wyślij sprawdzian"\)/);
    assert.doesNotMatch(page, /answer\.correct|correctAnswerId|expectedAnswer/);
    assert.match(page, /if \(attempt.status !== "IN_PROGRESS"\)/);
});
