import test from "node:test";
import assert from "node:assert/strict";
import {
    isFileTransfer,
    isLocalTextFilePath,
    readTextImportFiles,
    MAX_TEXT_IMPORT_FILE_BYTES
} from "../src/utils/textImportFile.js";
import { parseStageLessonImport } from "../src/utils/stageLessonImport.js";

test("reads the actual UTF-8 file content, preserving Polish text and code", async () => {
    const source = "LEKCJA 1 — Żółć i ścieżki\r\n\r\nKROK 1\r\nTyp bloku\r\nTekst\r\nPunkty\r\n0\r\nTytuł\r\nPolskie znaki\r\nTreść materiału\r\nZażółć gęślą jaźń. /Users/kubus/plik.txt\r\n\r\nKONIEC LEKCJI";
    const file = new File(["\uFEFF" + source], "lekcja.TXT", { type: "application/octet-stream" });
    const result = await readTextImportFiles([file]);
    assert.equal(result.text, source);
    assert.equal(result.name, "lekcja.TXT");
    const parsed = parseStageLessonImport(result.text);
    assert.deepEqual(parsed.errors, []);
    assert.equal(parsed.lessons[0].title, "Żółć i ścieżki");
    assert.equal(parsed.blockCount, 1);
});

test("accepts Markdown independently of the operating system MIME type", async () => {
    const source = "# Plan\nETAP 1 — Start\nLekcje: A; B";
    assert.equal((await readTextImportFiles([new File([source], "plan.MD")])).text, source);
});

test("rejects ZIP and unsupported extensions even when labelled text/plain", async () => {
    for (const name of ["kurs.zip", "lekcja.pdf", "lekcja.txt.exe", "folder"]) {
        await assert.rejects(readTextImportFiles([new File(["data"], name, { type: "text/plain" })]), /rozpakuj/);
    }
});

test("requires exactly one file so another file cannot silently be skipped", async () => {
    await assert.rejects(readTextImportFiles([]), /jeden plik/);
    await assert.rejects(readTextImportFiles([new File(["a"], "a.txt"), new File(["b"], "b.md")]), /jeden plik/);
});

test("rejects oversize input before reading its bytes", async () => {
    let reads = 0;
    const file = { name: "large.txt", size: MAX_TEXT_IMPORT_FILE_BYTES + 1, text: async () => { reads += 1; return "x"; } };
    await assert.rejects(readTextImportFiles([file]), /10 MB/);
    assert.equal(reads, 0);
});

test("reports empty and unreadable files without returning substitute content", async () => {
    await assert.rejects(readTextImportFiles([new File([" \n\t"], "empty.txt")]), /pusty/);
    await assert.rejects(readTextImportFiles([{ name: "broken.txt", size: 1, text: async () => { throw new Error("OS read failure"); } }]), /odczytać/);
});

test("recognizes files in protected dragover mode without blocking normal text drags", () => {
    assert.equal(isFileTransfer({ types: ["Files"], files: [] }), true);
    assert.equal(isFileTransfer({ items: [{ kind: "file" }] }), true);
    assert.equal(isFileTransfer({ files: [new File(["a"], "a.txt")] }), true);
    assert.equal(isFileTransfer({ types: ["text/plain", "text/uri-list"], items: [{ kind: "string" }] }), false);
    assert.equal(isFileTransfer(null), false);
});

test("distinguishes a pasted filesystem path from lesson content and normal filenames", () => {
    for (const path of ["/Users/kubus/My Course/etap-371.txt", "C:\\Users\\Kuba\\kurs.md", "file:///Users/kubus/etap.txt"]) {
        assert.equal(isLocalTextFilePath(path), true);
    }
    for (const text of ["etap-371.txt", "LEKCJA 1 — Ścieżki\n/Users/kubus/plik.txt", "const path = '/Users/kubus/plik.txt';"]) {
        assert.equal(isLocalTextFilePath(text), false);
    }
});
