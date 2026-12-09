import { cleanChatGptBlock } from "./chatGptReferences.js";
import { encodeLessonImport } from "./encodedLessonImport.js";
import { MAX_LESSON_BLOCKS } from "./lessonBlockLimits.js";
import { matchStageLessons, parseStageLessonImport } from "./stageLessonImport.js";
import { readTextImportFiles } from "./textImportFile.js";

export const MAX_COURSE_IMPORT_BYTES = 100 * 1024 * 1024;
const BATCH_LESSONS = 20;
const BATCH_BYTES = 512 * 1024;
const byteLength = value => new TextEncoder().encode(JSON.stringify(value)).length;
const sameId = (left, right) => String(left) === String(right);

export function courseImportStageNumber(name) {
    const matches = [...String(name || "").matchAll(/(?:^|[\s_-])etap[\s_-]*(\d+)(?=[\s_.-]|$)/gi)];
    if (matches.length !== 1) return null;
    const number = Number(matches[0][1]);
    return Number.isSafeInteger(number) && number > 0 ? number : null;
}

export async function readCourseLessonFiles(files, modules, {
    existingBytes = 0, variant = "PROGRAMMING", maxBlocks = MAX_LESSON_BLOCKS
} = {}) {
    const selected = Array.from(files || []);
    const bytes = selected.reduce((sum, file) => sum + file.size, existingBytes);
    if (!selected.length) throw new Error("Wybierz pliki TXT lub MD z materiałami etapów.");
    if (!Number.isFinite(bytes) || bytes > MAX_COURSE_IMPORT_BYTES) {
        throw new Error("Wybrane pliki przekraczają łącznie 100 MB. Wgraj kurs w kilku zestawach.");
    }
    const entries = [];
    for (const [index, file] of selected.entries()) {
        const stageNumber = courseImportStageNumber(file.name);
        const entry = {
            id: index, name: file.name, size: file.size,
            moduleId: modules[stageNumber - 1]?.id ?? "", stageNumber
        };
        try {
            const { text } = await readTextImportFiles([file]);
            entry.parsed = parseStageLessonImport(text, maxBlocks, variant);
        } catch (error) {
            entry.error = error.message || "Nie udało się odczytać pliku.";
        }
        entries.push(entry);
        // Let large sets update the browser between complete stage documents.
        await new Promise(resolve => setTimeout(resolve, 0));
    }
    return entries;
}

export function previewCourseLessonImport(entries, modules) {
    const usedLessons = new Map();
    const files = entries.map(entry => {
        const moduleIndex = modules.findIndex(module => sameId(module.id, entry.moduleId));
        const module = modules[moduleIndex];
        const errors = [...(entry.parsed?.errors || []), ...(entry.error ? [entry.error] : [])];
        let matches = [];
        if (!module) {
            errors.push(entry.stageNumber
                ? `Nie znaleziono etapu ${entry.stageNumber} w tym kursie. Wybierz etap z listy.`
                : "Nie rozpoznano numeru etapu w nazwie pliku. Wybierz etap z listy.");
        } else if (entry.parsed) {
            const matched = matchStageLessons(entry.parsed.lessons, module.lessons || []);
            matches = matched.matches;
            errors.push(...matched.errors);
            for (const match of matches) {
                const key = `${module.id}:${match.target.id}`;
                const previous = usedLessons.get(key);
                if (previous) {
                    errors.push(`Lekcja „${match.source.title}” występuje także w pliku „${previous}”. Usuń powtórzenie przed zapisem.`);
                } else usedLessons.set(key, entry.name);
            }
        }
        if (entry.parsed && !entry.parsed.lessonCount) errors.push("Plik nie zawiera lekcji do uzupełnienia.");
        return { ...entry, module, stageNumber: moduleIndex < 0 ? entry.stageNumber : moduleIndex + 1,
            matches, errors, warnings: entry.parsed?.warnings || [] };
    });
    const errors = files.flatMap(file => file.errors.map(message => `${file.name}: ${message}`));
    return {
        files, errors,
        ready: files.length > 0 && !errors.length,
        stageCount: new Set(files.filter(file => file.module).map(file => file.module.id)).size,
        lessonCount: files.reduce((sum, file) => sum + (file.parsed?.lessonCount || 0), 0),
        blockCount: files.reduce((sum, file) => sum + (file.parsed?.blockCount || 0), 0)
    };
}

function toBlockRequest(block) {
    const request = cleanChatGptBlock(block);
    delete request.id;
    delete request.lessonId;
    delete request.lesson;
    return request;
}

/** Validate and encode EVERY batch before the first write. Each request retains
 * the existing server-side locking, atomic validation and skip-filled behavior. */
export function buildCourseImportBatches(preview, publishLessons = false) {
    if (!preview.ready) throw new Error("Popraw dopasowanie wszystkich plików przed importem.");
    const groups = new Map();
    for (const file of preview.files) {
        const id = file.module.id;
        if (!groups.has(id)) groups.set(id, { moduleId: id, stageNumber: file.stageNumber, rows: [] });
        groups.get(id).rows.push(...file.matches.map(({ source, target }) => ({
            fileId: file.id,
            lesson: { lessonId: target.id, title: target.title, blocks: source.blocks.map(toBlockRequest) }
        })));
    }
    const batches = [];
    for (const group of [...groups.values()].sort((a, b) => a.stageNumber - b.stageNumber)) {
        let rows = [];
        const flush = () => {
            if (!rows.length) return;
            const document = { publishLessons, lessons: rows.map(row => row.lesson) };
            batches.push({ moduleId: group.moduleId, stageNumber: group.stageNumber,
                rows, body: JSON.stringify(encodeLessonImport(document)) });
            rows = [];
        };
        for (const row of group.rows) {
            const candidate = { publishLessons, lessons: [...rows, row].map(item => item.lesson) };
            if (rows.length && (rows.length >= BATCH_LESSONS || byteLength(candidate) > BATCH_BYTES)) flush();
            rows.push(row);
            // A single oversized lesson is rejected by encodeLessonImport too.
            encodeLessonImport({ publishLessons, lessons: [row.lesson] });
        }
        flush();
    }
    return batches;
}

function assertUnchangedTargets(original, fresh) {
    if (!fresh.ready) throw new Error(fresh.errors.join("\n"));
    for (const file of original.files) {
        const now = fresh.files.find(item => item.id === file.id);
        if (!now || now.stageNumber !== file.stageNumber || now.module.name !== file.module.name
            || now.matches.length !== file.matches.length
            || now.matches.some((match, index) => !sameId(match.target.id, file.matches[index].target.id))) {
            throw new Error("Układ kursu lub lekcje zmieniły się od podglądu. Odśwież kurs i sprawdź pliki ponownie.");
        }
    }
}

const copyResult = result => ({ ...result, files: result.files.map(file => ({ ...file })) });

export async function runCourseLessonImport({
    courseId, preview, apiFetch, publishLessons = false,
    onProgress = () => {}, shouldStop = () => false
}) {
    // Fail on all local validation/size errors before making a request.
    let batches = buildCourseImportBatches(preview, publishLessons);
    const result = {
        status: "checking", totalBatches: batches.length, batchesCompleted: 0,
        lessonsFilled: 0, lessonsSkipped: 0, lessonsPublished: 0, blocksCreated: 0,
        writeAttempted: false, stageNumber: null, message: "",
        files: preview.files.map(file => ({ id: file.id, name: file.name, status: "pending",
            lessons: file.parsed.lessonCount, completed: 0 }))
    };
    const emit = () => onProgress(copyResult(result));
    const stop = () => { result.status = "stopped"; emit(); return copyResult(result); };
    emit();
    try {
        if (shouldStop()) return stop();
        const roadmap = await apiFetch(`/modules/course/${courseId}/roadmap`, { cache: "no-store" });
        if (!sameId(roadmap?.id, courseId) || !Array.isArray(roadmap.modules)) {
            throw new Error("Nie udało się potwierdzić aktualnej listy etapów tego kursu.");
        }
        const freshModules = roadmap.modules.map(module => ({ ...module }));
        for (const moduleId of new Set(preview.files.map(file => file.module.id))) {
            if (shouldStop()) return stop();
            const module = freshModules.find(item => sameId(item.id, moduleId));
            if (!module) throw new Error("Wybrany etap nie należy już do tego kursu. Odśwież listę przed importem.");
            module.lessons = await apiFetch(`/lessons/module/${moduleId}`, { cache: "no-store" });
            if (!Array.isArray(module.lessons)) throw new Error("Nie udało się potwierdzić aktualnych lekcji etapu.");
        }
        const fresh = previewCourseLessonImport(preview.files, freshModules);
        assertUnchangedTargets(preview, fresh);
        batches = buildCourseImportBatches(fresh, publishLessons);
        result.totalBatches = batches.length;
        for (const batch of batches) {
            if (shouldStop()) return stop();
            result.status = "saving";
            result.stageNumber = batch.stageNumber;
            const activeIds = new Set(batch.rows.map(row => row.fileId));
            result.files.forEach(file => { if (activeIds.has(file.id)) file.status = "saving"; });
            emit();
            result.writeAttempted = true;
            const saved = await apiFetch(`/lesson-blocks/module/${batch.moduleId}/import-encoded`, {
                method: "POST", body: batch.body
            });
            const keys = ["lessonsFilled", "lessonsSkipped", "lessonsPublished", "blocksCreated"];
            if (!saved || keys.some(key => !Number.isSafeInteger(saved[key]) || saved[key] < 0)
                || saved.lessonsFilled + saved.lessonsSkipped !== batch.rows.length
                || saved.lessonsPublished > batch.rows.length
                || saved.blocksCreated > batch.rows.reduce((sum, row) => sum + row.lesson.blocks.length, 0)) {
                throw new Error("Serwer nie potwierdził wyniku bieżącej partii. Ponów import po odświeżeniu — zapisane lekcje zostaną pominięte.");
            }
            keys.forEach(key => { result[key] += saved[key]; });
            result.batchesCompleted += 1;
            for (const row of batch.rows) result.files.find(file => file.id === row.fileId).completed += 1;
            result.files.forEach(file => { file.status = file.completed === file.lessons ? "done" : "pending"; });
            emit();
        }
        result.status = "complete";
        emit();
        return copyResult(result);
    } catch (error) {
        result.status = "error";
        result.message = error.message || "Nie udało się potwierdzić importu.";
        result.files.forEach(file => { if (file.status === "saving") file.status = "unconfirmed"; });
        emit();
        error.importResult = copyResult(result);
        throw error;
    }
}
