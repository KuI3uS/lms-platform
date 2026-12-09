import test from "node:test";
import assert from "node:assert/strict";
import {
    buildCourseImportBatches, courseImportStageNumber, MAX_COURSE_IMPORT_BYTES,
    previewCourseLessonImport, readCourseLessonFiles, runCourseLessonImport
} from "../src/utils/courseLessonImport.js";

const text = (titles, content = "Zażółć gęślą jaźń. <div>SQL & HTML</div>") => titles.map((title, index) =>
    `LEKCJA ${index + 1} — ${title}\n\nKROK 1\nTyp bloku\nTekst\nPunkty\n0\nTytuł\nMateriał\nTreść materiału\n${content}\n\nKONIEC LEKCJI`
).join("\n\n");
const file = (number, titles, content) => new File([text(titles, content)], `INF02-etap-${number}-import.txt`);

async function fixture({ count = 2, lessons = 2 } = {}) {
    const titles = Array.from({ length: lessons }, (_, i) => `Temat ${i + 1}`);
    const modules = Array.from({ length: count }, (_, i) => ({
        id: 100 + i, name: `Etap ${i + 1}`,
        lessons: titles.map((title, j) => ({ id: (100 + i) * 100 + j, title, blockCount: 0 }))
    }));
    const entries = await readCourseLessonFiles(modules.map((_, i) => file(i + 1, titles)), modules);
    return { modules, entries, preview: previewCourseLessonImport(entries, modules) };
}

function server(modules, { failPost = 0, loseResponse = false } = {}) {
    const calls = [];
    const data = structuredClone(modules);
    let posts = 0;
    return { calls, data, async apiFetch(path, options = {}) {
        calls.push({ path, ...options });
        if (path === "/modules/course/7/roadmap") return { id: 7, modules: structuredClone(data) };
        const get = path.match(/^\/lessons\/module\/(\d+)$/);
        if (get) return structuredClone(data.find(m => m.id === Number(get[1])).lessons);
        const post = path.match(/^\/lesson-blocks\/module\/(\d+)\/import-encoded$/);
        assert.ok(post, `Unexpected request ${path}`);
        assert.equal(options.method, "POST");
        posts += 1;
        if (posts === failPost && !loseResponse) throw new Error("Połączenie przerwane");
        const encoded = JSON.parse(options.body);
        assert.equal(encoded.encoding, "base64-utf8");
        const body = JSON.parse(Buffer.from(encoded.payload, "base64").toString("utf8"));
        const target = data.find(m => m.id === Number(post[1]));
        const result = { lessonsFilled: 0, lessonsSkipped: 0, lessonsPublished: 0, blocksCreated: 0 };
        for (const lesson of body.lessons) {
            const existing = target.lessons.find(item => item.id === lesson.lessonId);
            assert.equal(lesson.title, existing.title);
            if (existing.blockCount) result.lessonsSkipped += 1;
            else {
                result.lessonsFilled += 1;
                result.blocksCreated += lesson.blocks.length;
                existing.blockCount = lesson.blocks.length;
                existing.blocks = lesson.blocks;
            }
            if (body.publishLessons && !existing.published) { existing.published = true; result.lessonsPublished += 1; }
        }
        if (posts === failPost && loseResponse) throw new Error("Brak odpowiedzi po zapisie");
        return result;
    } };
}

test("recognizes existing INF02 and Java filenames, rejects ambiguous/no stage numbers", () => {
    for (const [name, number] of [["INF02-etap-19-import.txt", 19], ["EduHub-Java-etap-352-import.txt", 352], ["ETAP_001.md", 1]]) assert.equal(courseImportStageNumber(name), number);
    for (const name of ["lekcja-19.txt", "etap-0.txt", "etap-19-etap-20.txt", "etap-999999999999999999999.txt"]) assert.equal(courseImportStageNumber(name), null);
});

test("reads multiple files, preserves Unicode and scopes identical lesson titles to their stage", async () => {
    const { preview } = await fixture();
    assert.equal(preview.ready, true);
    assert.equal(preview.stageCount, 2);
    assert.equal(preview.lessonCount, 4);
    assert.equal(preview.blockCount, 4);
    assert.notEqual(preview.files[0].matches[0].target.id, preview.files[1].matches[0].target.id);
    assert.equal(preview.files[0].parsed.lessons[0].blocks[0].content, "Zażółć gęślą jaźń. <div>SQL & HTML</div>");
});

test("manual mapping works for an unknown filename without global fuzzy matching", async () => {
    const { modules } = await fixture();
    const entries = await readCourseLessonFiles([new File([text(["Temat 1"])], "moje-lekcje.txt")], modules);
    assert.equal(previewCourseLessonImport(entries, modules).ready, false);
    entries[0].moduleId = String(modules[1].id);
    const preview = previewCourseLessonImport(entries, modules);
    assert.equal(preview.ready, true);
    assert.equal(preview.files[0].stageNumber, 2);
});

test("missing stage, unknown/ambiguous lesson and duplicate file block the whole set", async () => {
    const { modules, entries } = await fixture();
    const missing = await readCourseLessonFiles([file(99, ["Temat 1"])], modules);
    assert.equal(previewCourseLessonImport(missing, modules).ready, false);
    const unknown = await readCourseLessonFiles([file(1, ["Nie ma takiej lekcji"])], modules);
    assert.equal(previewCourseLessonImport(unknown, modules).ready, false);
    const duplicate = previewCourseLessonImport([...entries, { ...entries[0], id: 99 }], modules);
    assert.equal(duplicate.ready, false);
    assert.match(duplicate.errors.join(" "), /powtórzenie/);
    modules[0].lessons.push({ id: 999, title: "Temat 1" });
    assert.equal(previewCourseLessonImport(entries, modules).ready, false);
});

test("disjoint partial files for one stage are merged without duplicate cards", async () => {
    const { modules } = await fixture({ count: 1 });
    const entries = await readCourseLessonFiles([file(1, ["Temat 1"]), file(1, ["Temat 2"])], modules);
    const preview = previewCourseLessonImport(entries, modules);
    assert.equal(preview.ready, true);
    assert.equal(buildCourseImportBatches(preview).length, 1);
    assert.deepEqual(buildCourseImportBatches(preview)[0].rows.map(row => row.fileId), [0, 1]);
});

test("one corrupt, empty or ZIP file is visible and prevents any write", async () => {
    const { modules } = await fixture();
    for (const bad of [new File(["x"], "etap-2.zip"), new File([""], "etap-2.txt"), new File(["KROK 1"], "etap-2.txt")]) {
        const entries = await readCourseLessonFiles([file(1, ["Temat 1"]), bad], modules);
        const preview = previewCourseLessonImport(entries, modules);
        assert.equal(preview.files.length, 2);
        assert.equal(preview.ready, false);
        let requests = 0;
        await assert.rejects(runCourseLessonImport({ courseId: 7, preview, apiFetch: async () => { requests++; } }));
        assert.equal(requests, 0);
    }
});

test("aggregate size is checked before reading; per-file limit remains in effect", async () => {
    let reads = 0;
    const huge = { name: "etap-1.txt", size: MAX_COURSE_IMPORT_BYTES + 1, text: async () => { reads++; return "x"; } };
    await assert.rejects(readCourseLessonFiles([huge], []), /100 MB/);
    assert.equal(reads, 0);
    const entries = await readCourseLessonFiles([{ ...huge, size: 11 * 1024 * 1024 }], []);
    assert.match(entries[0].error, /10 MB/);
    assert.equal(reads, 0);
});

test("a whole 110-stage course has no total 50-lesson cap and writes in stage order", async () => {
    const { preview } = await fixture({ count: 110, lessons: 1 });
    assert.equal(preview.ready, true);
    assert.equal(preview.lessonCount, 110);
    preview.files.reverse();
    assert.deepEqual(buildCourseImportBatches(preview).map(batch => batch.stageNumber), Array.from({ length: 110 }, (_, i) => i + 1));
});

test("large stages are chunked by lesson count and byte size before encoding", async () => {
    const { preview } = await fixture({ count: 1, lessons: 45 });
    const batches = buildCourseImportBatches(preview);
    assert.deepEqual(batches.map(batch => batch.rows.length), [20, 20, 5]);
    const { preview: large } = await fixture({ count: 1, lessons: 3 });
    large.files[0].matches.forEach(match => { match.source.blocks[0].content = "x".repeat(300 * 1024); });
    assert.equal(buildCourseImportBatches(large).length, 3);
    large.files[0].matches[2].source.blocks[0].content = "x".repeat(3 * 1024 * 1024);
    let requests = 0;
    await assert.rejects(runCourseLessonImport({ courseId: 7, preview: large, apiFetch: async () => { requests++; } }), /3 MB/);
    assert.equal(requests, 0);
});

test("all fresh reads precede writes; requests preserve content and strip database identifiers", async () => {
    const { preview, modules } = await fixture();
    const block = preview.files[0].matches[0].source.blocks[0];
    Object.assign(block, { id: 91, lessonId: 123, lesson: { id: 123 } });
    const api = server(modules), snapshots = [];
    const result = await runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch, onProgress: update => snapshots.push(update) });
    assert.equal(result.status, "complete");
    assert.equal(result.lessonsFilled, 4);
    assert.equal(result.blocksCreated, 4);
    assert.equal(result.lessonsPublished, 0);
    assert.ok(result.files.every(f => f.status === "done" && f.completed === 2));
    assert.deepEqual(api.calls.slice(0, 3).map(c => c.path), ["/modules/course/7/roadmap", "/lessons/module/100", "/lessons/module/101"]);
    assert.ok(api.calls.slice(0, 3).every(call => call.cache === "no-store"));
    assert.equal(snapshots[0].batchesCompleted, 0);
    assert.equal(snapshots[0].files[0].completed, 0);
    const saved = api.data[0].lessons[0].blocks[0];
    assert.equal(saved.content, block.content);
    for (const key of ["id", "lessonId", "lesson"]) assert.equal(Object.hasOwn(saved, key), false);
});

test("changed IDs, duplicate titles and reordered stages abort before the first POST", async () => {
    for (const change of [data => { data[1].lessons[0].id = 9999; }, data => { data[1].lessons.push({ id: 9999, title: "Temat 1" }); }, data => data.reverse(), data => data.pop()]) {
        const { preview, modules } = await fixture();
        const api = server(modules); change(api.data);
        await assert.rejects(runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch }));
        assert.equal(api.calls.filter(c => c.method === "POST").length, 0);
    }
});

test("retry after failure preserves completed work and skips existing lessons", async () => {
    const { preview, modules } = await fixture({ count: 1, lessons: 23 });
    const api = server(modules, { failPost: 2 });
    await assert.rejects(runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch }), error => {
        assert.equal(error.importResult.batchesCompleted, 1);
        assert.equal(error.importResult.lessonsFilled, 20);
        assert.equal(error.importResult.files[0].status, "unconfirmed");
        return true;
    });
    const result = await runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch });
    assert.equal(result.lessonsSkipped, 20);
    assert.equal(result.lessonsFilled, 3);
    assert.equal(api.data[0].lessons.reduce((sum, lesson) => sum + lesson.blockCount, 0), 23);
});

test("a committed request with a lost response is not duplicated on retry", async () => {
    const { preview, modules } = await fixture();
    const api = server(modules, { failPost: 1, loseResponse: true });
    await assert.rejects(runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch }));
    const result = await runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch });
    assert.equal(result.lessonsSkipped, 2);
    assert.equal(result.lessonsFilled, 2);
    assert.equal(api.data.flatMap(m => m.lessons).reduce((sum, lesson) => sum + lesson.blockCount, 0), 4);
});

test("stop waits for the current transaction and never starts the next batch", async () => {
    const { preview, modules } = await fixture();
    const api = server(modules);
    let stop = false;
    const result = await runCourseLessonImport({ courseId: 7, preview, apiFetch: async (path, options) => {
        const response = await api.apiFetch(path, options);
        if (options?.method === "POST") stop = true;
        return response;
    }, shouldStop: () => stop });
    assert.equal(result.status, "stopped");
    assert.equal(result.batchesCompleted, 1);
    assert.equal(result.files[0].status, "done");
    assert.equal(result.files[1].status, "pending");
    assert.equal(api.calls.filter(c => c.method === "POST").length, 1);
});

test("stop during preflight writes nothing and publication is opt-in", async () => {
    const { preview, modules } = await fixture();
    const api = server(modules);
    const stopped = await runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch, shouldStop: () => true });
    assert.equal(stopped.status, "stopped");
    assert.equal(api.calls.length, 0);
    const done = await runCourseLessonImport({ courseId: 7, preview, apiFetch: api.apiFetch, publishLessons: true });
    assert.equal(done.lessonsPublished, 4);
});

test("invalid success responses remain unconfirmed instead of reporting a false success", async () => {
    const { preview, modules } = await fixture();
    const api = server(modules);
    await assert.rejects(runCourseLessonImport({ courseId: 7, preview, apiFetch: (path, options) => options?.method === "POST" ? Promise.resolve(null) : api.apiFetch(path, options) }), error => {
        assert.equal(error.importResult.status, "error");
        assert.equal(error.importResult.batchesCompleted, 0);
        assert.equal(error.importResult.writeAttempted, true);
        assert.equal(error.importResult.files[0].status, "unconfirmed");
        return true;
    });
});
