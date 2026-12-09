import { useEffect, useId, useMemo, useRef, useState } from "react";
import { BsCheckCircle, BsCloudArrowUp, BsDownload, BsExclamationTriangle, BsTrash, BsX } from "react-icons/bs";
import { apiFetch } from "../api/api.js";
import { useFeedback } from "../context/FeedbackContext.jsx";
import { useLocale } from "../context/LocaleContext.jsx";
import { buildCourseImportBatches, previewCourseLessonImport, readCourseLessonFiles, runCourseLessonImport } from "../utils/courseLessonImport.js";
import { isFileTransfer, TEXT_IMPORT_FILE_ACCEPT } from "../utils/textImportFile.js";

const STATUS_LABELS = {
    pending: "Oczekuje", saving: "Zapisywanie…", done: "Zakończono", unconfirmed: "Wynik niepotwierdzony"
};

export default function CourseLessonPackageImport({ courseId, modules = [], variant = "PROGRAMMING", onImported }) {
    const { t } = useLocale();
    const { confirm, showToast } = useFeedback();
    const id = useId();
    const picker = useRef(null);
    const sequence = useRef(0);
    const request = useRef(0);
    const dragDepth = useRef(0);
    const mounted = useRef(true);
    const working = useRef(false);
    const stopRequested = useRef(false);
    const [open, setOpen] = useState(false);
    const [entries, setEntries] = useState([]);
    const [reading, setReading] = useState(false);
    const [importing, setImporting] = useState(false);
    const [confirming, setConfirming] = useState(false);
    const [dragging, setDragging] = useState(false);
    const [readError, setReadError] = useState("");
    const [publishLessons, setPublishLessons] = useState(false);
    const [result, setResult] = useState(null);
    const [stopping, setStopping] = useState(false);
    const busy = reading || importing || confirming;
    const preview = useMemo(() => previewCourseLessonImport(entries, modules), [entries, modules]);
    const batchError = useMemo(() => {
        if (!preview.ready) return "";
        try { buildCourseImportBatches(preview, publishLessons); return ""; }
        catch (error) { return error.message; }
    }, [preview, publishLessons]);
    const canImport = preview.ready && !batchError && !readError && !busy;

    useEffect(() => {
        mounted.current = true;
        return () => {
            mounted.current = false;
            stopRequested.current = true;
            request.current += 1;
        };
    }, []);

    const loadFiles = async files => {
        if (busy || !modules.length) return;
        const current = ++request.current;
        setReading(true);
        setReadError("");
        setResult(null);
        try {
            const added = await readCourseLessonFiles(files, modules, {
                existingBytes: entries.reduce((sum, entry) => sum + entry.size, 0), variant
            });
            if (!mounted.current || request.current !== current) return;
            setEntries(previous => [...previous, ...added.map(entry => ({ ...entry, id: ++sequence.current }))]);
        } catch (error) {
            if (mounted.current && request.current === current) setReadError(error.message);
        } finally {
            if (mounted.current && request.current === current) setReading(false);
        }
    };

    const importFiles = async () => {
        if (!canImport || working.current) return;
        working.current = true;
        setConfirming(true);
        let attempted = false;
        try {
            const accepted = await confirm({
                title: "Importuj materiały do kursu",
                message: t("Sprawdzić {value0} lekcji i zapisać ich bloki w {value1} etapach? Lekcje mające już bloki nie zostaną nadpisane. Zapis odbywa się partiami; zakończone partie pozostaną zapisane po przerwaniu.", {
                    value0: preview.lessonCount, value1: preview.stageCount
                }),
                confirmLabel: "Rozpocznij import", danger: false
            });
            if (!accepted || !mounted.current) return;
            setConfirming(false);
            setImporting(true);
            setStopping(false);
            stopRequested.current = false;
            const saved = await runCourseLessonImport({
                courseId, preview, publishLessons, apiFetch,
                shouldStop: () => stopRequested.current,
                onProgress: update => {
                    attempted ||= update.writeAttempted;
                    if (mounted.current) setResult(update);
                }
            });
            if (mounted.current) showToast(t(saved.status === "complete" ? "Import materiałów został zakończony." : "Import zatrzymano. Zapisane partie pozostają w kursie."), saved.status === "complete" ? "success" : "warning");
        } catch (error) {
            attempted ||= Boolean(error.importResult?.writeAttempted);
            if (mounted.current) {
                setResult(error.importResult || { status: "error", message: error.message, files: [] });
                showToast(error.message || t("Nie udało się potwierdzić importu."), "error");
            }
        } finally {
            // Even a lost response may follow a committed server transaction.
            if (attempted) {
                try { await onImported?.({ refresh: mounted.current }); }
                catch { if (mounted.current) showToast(t("Odśwież kurs, aby zobaczyć aktualny stan zapisanych lekcji."), "warning"); }
            }
            working.current = false;
            if (mounted.current) { setImporting(false); setConfirming(false); }
        }
    };

    const downloadReport = () => {
        const url = URL.createObjectURL(new Blob([JSON.stringify({ courseId, ...result }, null, 2)], { type: "application/json;charset=utf-8" }));
        const anchor = document.createElement("a");
        anchor.href = url;
        anchor.download = `eduhub-import-kurs-${String(courseId).replace(/[^\w-]/g, "_")}.json`;
        anchor.click();
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    };

    const fileDrag = event => {
        if (!isFileTransfer(event.dataTransfer)) return false;
        event.preventDefault();
        event.stopPropagation();
        return true;
    };

    if (!open) return <button type="button" onClick={() => setOpen(true)} className="mx-auto flex w-full max-w-5xl items-center justify-center gap-3 rounded-2xl border border-teal-300 bg-teal-50 px-5 py-4 font-bold text-teal-900 transition hover:bg-teal-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal-700">
        <BsCloudArrowUp aria-hidden="true" className="text-xl" />{t("Importuj wiele etapów naraz")}
    </button>;

    return <section aria-labelledby={`${id}-title`} aria-busy={busy} className="mx-auto max-w-5xl space-y-5 rounded-3xl border border-teal-200 bg-white p-5 text-slate-900 shadow-sm sm:p-7">
        <header className="flex items-start justify-between gap-4">
            <div>
                <p className="text-xs font-bold uppercase tracking-widest text-teal-700">{t("Materiały całego kursu")}</p>
                <h2 id={`${id}-title`} className="mt-2 text-2xl font-black">{t("Wgraj bloki do wielu etapów")}</h2>
                <p className="mt-2 max-w-3xl text-sm leading-6 text-slate-600">{t("Wybierz wszystkie pliki TXT lub przeciągnij je tutaj. Numer w nazwie, np. INF02-etap-19-import.txt, wskaże etap kursu. Sprawdź dopasowanie i zatwierdź jeden import.")}</p>
            </div>
            <button type="button" disabled={busy} onClick={() => setOpen(false)} aria-label={t("Zamknij import wielu etapów")} className="grid h-10 w-10 shrink-0 place-items-center rounded-full border border-slate-200 text-slate-600 hover:bg-slate-100 disabled:opacity-40"><BsX className="text-xl" /></button>
        </header>

        {!modules.length && <p role="status" className="rounded-xl bg-amber-50 p-4 text-sm text-amber-900">{t("Najpierw utwórz etapy i szkielety lekcji za pomocą importu planu. Ten import uzupełnia bloki istniejących kart.")}</p>}
        <div
            onDragEnter={event => { if (!fileDrag(event)) return; dragDepth.current += 1; if (!busy) setDragging(true); }}
            onDragOver={event => { if (fileDrag(event)) event.dataTransfer.dropEffect = busy ? "none" : "copy"; }}
            onDragLeave={event => { if (!fileDrag(event)) return; dragDepth.current = Math.max(0, dragDepth.current - 1); if (!dragDepth.current) setDragging(false); }}
            onDrop={event => { if (!fileDrag(event)) return; dragDepth.current = 0; setDragging(false); if (!busy) void loadFiles(event.dataTransfer.files); }}
            className={`rounded-2xl border-2 border-dashed p-6 text-center transition ${dragging ? "border-teal-500 bg-teal-100" : "border-slate-300 bg-slate-50"}`}
        >
            <BsCloudArrowUp aria-hidden="true" className="mx-auto text-3xl text-teal-700" />
            <p className="mt-3 font-bold">{t(dragging ? "Upuść pliki etapów tutaj" : "Przeciągnij wszystkie pliki etapów")}</p>
            <p className="mt-2 text-sm leading-6 text-slate-600">{t("TXT lub MD, do 10 MB na plik i 100 MB łącznie. Archiwum ZIP najpierw rozpakuj.")}</p>
            <button type="button" disabled={busy || !modules.length} onClick={() => picker.current?.click()} className="mt-4 rounded-xl bg-teal-800 px-5 py-3 text-sm font-bold text-white hover:bg-teal-900 disabled:opacity-40">{t(reading ? "Odczytywanie plików…" : "Wybierz pliki etapów")}</button>
            <input ref={picker} type="file" multiple accept={TEXT_IMPORT_FILE_ACCEPT} aria-label={t("Wybierz wiele plików TXT lub MD")} className="sr-only" tabIndex={-1} disabled={busy || !modules.length} onChange={event => {
                const files = Array.from(event.target.files || []);
                event.target.value = "";
                if (files.length) void loadFiles(files);
            }} />
        </div>

        {readError && <div role="alert" className="rounded-xl bg-amber-50 p-4 text-sm text-amber-900">
            <p>{t(readError)}</p>
            {!!entries.length && <button type="button" disabled={busy} onClick={() => setReadError("")} className="mt-2 font-bold underline">{t("Zachowaj dotychczasową listę")}</button>}
        </div>}
        {!!entries.length && <>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                <Summary value={entries.length} label={t("plików")} />
                <Summary value={preview.stageCount} label={t("etapów")} />
                <Summary value={preview.lessonCount} label={t("lekcji w plikach")} />
                <Summary value={preview.blockCount} label={t("bloków w plikach")} />
            </div>
            <div className="flex flex-wrap items-center justify-between gap-3">
                <p className="text-sm text-slate-600">{t("Numery etapów odpowiadają ich kolejności na stronie kursu. Zmienisz dopasowanie na liście poniżej.")}</p>
                <button type="button" disabled={busy} onClick={() => { setEntries([]); setResult(null); setReadError(""); }} className="text-sm font-bold text-slate-600 underline disabled:opacity-40">{t("Wyczyść listę")}</button>
            </div>
            <ul className="max-h-[36rem] space-y-3 overflow-y-auto pr-1">
                {preview.files.map(file => {
                    const state = result?.files?.find(item => item.id === file.id);
                    return <li key={file.id} className={`rounded-2xl border p-4 ${file.errors.length ? "border-red-300 bg-red-50/50" : "border-slate-200"}`}>
                        <div className="flex items-start justify-between gap-3">
                            <div className="min-w-0 flex-1">
                                <p className="break-words font-bold">{file.name}</p>
                                <p className="mt-1 text-xs text-slate-600">{t("{value0} lekcji / {value1} bloków", { value0: file.parsed?.lessonCount || 0, value1: file.parsed?.blockCount || 0 })}</p>
                            </div>
                            {state && <span className={`shrink-0 text-xs font-bold ${state.status === "done" ? "text-teal-800" : "text-slate-600"}`}>{t(STATUS_LABELS[state.status])} {state.completed}/{state.lessons}</span>}
                            <button type="button" disabled={busy} aria-label={t("Usuń plik {value0}", { value0: file.name })} onClick={() => { setEntries(previous => previous.filter(item => item.id !== file.id)); setResult(null); }} className="rounded-lg p-2 text-slate-500 hover:bg-red-50 hover:text-red-700 disabled:opacity-40"><BsTrash aria-hidden="true" /></button>
                        </div>
                        <label className="mt-3 block text-xs font-bold text-slate-600">{t("Docelowy etap")}
                            <select disabled={busy} value={file.moduleId} onChange={event => { const moduleId = event.target.value; setEntries(previous => previous.map(item => item.id === file.id ? { ...item, moduleId } : item)); setResult(null); }} className="mt-1 w-full rounded-lg border border-slate-300 bg-white p-2.5 text-sm text-slate-900 disabled:opacity-60">
                                <option value="">{t("Wybierz etap…")}</option>
                                {modules.map((module, index) => <option key={module.id} value={module.id}>{t("Etap {value0}: {value1}", { value0: index + 1, value1: module.name })}</option>)}
                            </select>
                        </label>
                        {!!file.errors.length && <ul role="alert" className="mt-3 space-y-1 text-sm leading-6 text-red-800">{file.errors.map((error, index) => <li key={index}>{t(error)}</li>)}</ul>}
                        {!!file.warnings.length && <ul className="mt-3 text-xs leading-5 text-amber-800">{file.warnings.map((warning, index) => <li key={index}>{t(warning)}</li>)}</ul>}
                        {!!file.matches.length && <details className="mt-3 text-sm">
                            <summary className="cursor-pointer font-bold text-teal-800">{t("Pokaż dopasowane lekcje")}</summary>
                            <ol className="mt-2 space-y-1 text-slate-600">{file.matches.map(({ source, target }) => <li key={target.id}>{target.displayNumber}. {source.title} — {t("{value0} bloków", { value0: source.blocks.length })}{target.hasContent || target.blockCount > 0 ? ` (${t("zapisana treść pozostanie bez zmian")})` : ""}</li>)}</ol>
                        </details>}
                    </li>;
                })}
            </ul>
            <p className="text-sm leading-6 text-slate-600">{t("Przed pierwszym zapisem ponownie sprawdzimy wszystkie etapy i lekcje. Istniejące bloki oraz postępy pozostaną bez zmian. Zapisane partie zostają w kursie, jeśli zatrzymasz import lub wystąpi błąd.")}</p>
            {batchError && <p role="alert" className="rounded-xl bg-red-50 p-4 text-sm text-red-800">{t(batchError)}</p>}
            {!preview.ready && <p className="flex items-center gap-2 text-sm font-bold text-red-800"><BsExclamationTriangle aria-hidden="true" />{t("Popraw błędy lub usuń wskazane pliki, aby rozpocząć import.")}</p>}
            <label className="flex items-start gap-3 rounded-xl border border-slate-200 p-4 text-sm">
                <input type="checkbox" checked={publishLessons} disabled={busy} onChange={event => setPublishLessons(event.target.checked)} className="mt-1 h-4 w-4 accent-teal-800" />
                <span><strong className="block">{t("Udostępnij lekcje z materiałami po imporcie")}</strong><span className="mt-1 block leading-6 text-slate-600">{t("Bez zaznaczenia status lekcji pozostanie bez zmian. Karty już opublikowane pokażą dodane bloki. Dostęp do płatnego kursu nadal wymaga zakupu.")}</span></span>
            </label>
            {importing ? <button type="button" disabled={stopping} onClick={() => { stopRequested.current = true; setStopping(true); }} className="w-full rounded-xl border border-amber-300 bg-amber-50 p-4 font-bold text-amber-900 disabled:opacity-60">{t(stopping ? "Zatrzymywanie po bieżącej partii…" : "Zatrzymaj po bieżącej partii")}</button>
                : <button type="button" disabled={!canImport} onClick={importFiles} className="flex w-full items-center justify-center gap-3 rounded-xl bg-teal-800 p-4 font-bold text-white hover:bg-teal-900 disabled:cursor-not-allowed disabled:opacity-40"><BsCloudArrowUp aria-hidden="true" />{t(result?.status === "stopped" || result?.status === "error" ? "Ponów import — zapisane lekcje zostaną pominięte" : "Importuj materiały do {value0} etapów", { value0: preview.stageCount })}</button>}
        </>}

        {result && <div role="status" aria-live="polite" className={`space-y-3 rounded-2xl border p-4 ${result.status === "error" ? "border-red-300 bg-red-50" : result.status === "complete" ? "border-teal-200 bg-teal-50" : "border-slate-200 bg-slate-50"}`}>
            <p className="flex items-center gap-2 font-bold">{result.status === "complete" && <BsCheckCircle aria-hidden="true" />}{t(result.status === "checking" ? "Sprawdzanie aktualnych lekcji…" : result.status === "saving" ? "Zapisywanie materiałów…" : result.status === "complete" ? "Import zakończony" : result.status === "stopped" ? "Import zatrzymany" : "Import wymaga sprawdzenia")}</p>
            {Number.isInteger(result.totalBatches) && <>
                <progress aria-label={t("Postęp importu kursu")} className="h-2 w-full accent-teal-800" max={result.totalBatches || 1} value={result.batchesCompleted} />
                <p className="text-sm">{t("Zakończone partie: {value0} z {value1}", { value0: result.batchesCompleted, value1: result.totalBatches })}</p>
            </>}
            <p className="text-sm leading-6">{t("Uzupełnione lekcje: {value0}. Pominięte zapisane: {value1}. Dodane bloki: {value2}. Opublikowane lekcje: {value3}.", { value0: result.lessonsFilled || 0, value1: result.lessonsSkipped || 0, value2: result.blocksCreated || 0, value3: result.lessonsPublished || 0 })}</p>
            {result.message && <p role="alert" className="whitespace-pre-line text-sm leading-6 text-red-800">{t(result.message)}</p>}
            {(result.status === "stopped" || result.status === "error") && <p className="text-sm leading-6">{t("Możesz ponowić cały zestaw. Zapisane lekcje zostaną pominięte. Jeśli serwer nie potwierdził ostatniej partii, jej wynik sprawdzimy ponownie.")}</p>}
            {!importing && <button type="button" onClick={downloadReport} className="inline-flex items-center gap-2 rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm font-bold"><BsDownload aria-hidden="true" />{t("Pobierz raport importu")}</button>}
        </div>}
    </section>;
}

function Summary({ value, label }) {
    return <div className="rounded-xl bg-slate-50 p-4"><strong className="block text-2xl">{value}</strong><span className="mt-1 block text-xs text-slate-600">{label}</span></div>;
}
