import { useEffect, useState } from "react";
import { BsUpload, BsDownload, BsClipboard, BsCheckCircle } from "react-icons/bs";
import { apiFetch } from "../api/api";
import { useLocale } from "../context/LocaleContext";
import { useFeedback } from "../context/FeedbackContext";
import { downloadQuestionTemplate, QUESTION_IMPORT_PROMPT } from "../utils/questionImport";
import ClassTestAttemptAdmin from "./ClassTestAttemptAdmin";

function ExamSettings({ moduleId, settings, busy, working, onSaved }) {
    const { t } = useLocale();
    const [draft, setDraft] = useState({});
    const [saving, setSaving] = useState(false);
    const [error, setError] = useState("");
    const [saved, setSaved] = useState(false);
    const count = draft.questionCount ?? settings.questionCount;
    const minutes = draft.durationMinutes ?? settings.durationMinutes;
    const maximum = Math.min(200, settings.poolSize);
    const changed = Number(count) !== settings.questionCount || Number(minutes) !== settings.durationMinutes;

    const edit = event => {
        setDraft({ ...draft, [event.target.name]: event.target.value });
        setSaved(false);
        setError("");
    };
    const submit = async event => {
        event.preventDefault();
        if (busy || !changed || !maximum) return;
        working(true);
        setSaving(true);
        setError("");
        try {
            const updated = await apiFetch(`/questions/module/${moduleId}/import/settings`, {
                method: "PUT",
                timeoutMs: 15000,
                body: JSON.stringify({ questionCount: Number(count), durationMinutes: Number(minutes) }),
            });
            onSaved(updated);
            setDraft({});
            setSaved(true);
        } catch (failure) {
            setError(failure.message);
        } finally {
            setSaving(false);
            working(false);
        }
    };

    if (!maximum) return <p className="text-sm text-amber-200">{t("Najpierw zaimportuj prywatną pulę sprawdzianu.")}</p>;
    const inputClass = "mt-1 block w-full rounded-lg border border-slate-500 bg-slate-950 px-3 py-2 text-base text-white focus:border-teal-300";
    return <form onSubmit={submit} className="space-y-3 border-y border-teal-300/30 py-4">
        <h3 className="font-semibold">{t("Ustawienia nowych podejść")}</h3>
        <div className="grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-[1fr_1fr_auto]">
            <label className="text-sm">{t("Pytania losowane dla ucznia")} (1–{maximum})
                <input type="number" name="questionCount" required min="1" max={maximum} step="1"
                    value={count} disabled={busy} onChange={edit} className={inputClass} />
            </label>
            <label className="text-sm">{t("Czas sprawdzianu (minuty)")} (5–180)
                <input type="number" name="durationMinutes" required min="5" max="180" step="1"
                    value={minutes} disabled={busy} onChange={edit} className={inputClass} />
            </label>
            <button type="submit" disabled={busy || !changed} className="rounded-lg bg-teal-200 px-4 py-2 font-semibold text-slate-950 disabled:opacity-60">
                {saving ? t("Przetwarzanie…") : t("Zapisz ustawienia")}
            </button>
        </div>
        <p className="text-sm">{t("Zmiany dotyczą tylko nowych podejść. Rozpoczęte zachowują swój czas, pytania i odpowiedzi.")}</p>
        {Number(count) === settings.poolSize && <p className="text-sm text-amber-200" role="alert">
            {t("Cała pula wystarczy tylko na jeden unikalny zestaw. Dla klasy wybierz mniej pytań lub powiększ pulę.")}
        </p>}
        {error && <p role="alert" className="text-sm text-red-200">{t(error)}</p>}
        {saved && <p role="status" className="text-sm font-semibold text-teal-200">{t("Zapisano ustawienia sprawdzianu.")}</p>}
    </form>;
}

export default function QuestionTextImport({ moduleId, revision, disabled, onImported, onBusy }) {
    const { t } = useLocale();
    const { confirm } = useFeedback();
    const [text, setText] = useState("");
    const [fileName, setFileName] = useState("");
    const [classroomExam, setClassroomExam] = useState(true);
    const [questionCount, setQuestionCount] = useState(50);
    const [durationMinutes, setDurationMinutes] = useState(30);
    const [preview, setPreview] = useState(null);
    const [ownBusy, setBusy] = useState(false);
    const busy = ownBusy || disabled;
    const [error, setError] = useState("");
    const [success, setSuccess] = useState("");
    const [copied, setCopied] = useState(false);
    const [settings, setSettings] = useState(null);
    useEffect(() => {
        if (!moduleId) return undefined;
        let active = true;
        apiFetch(`/questions/module/${moduleId}/import/settings`, { cache: "no-store", timeoutMs: 15000 })
            .then(data => { if (active) setSettings(data); })
            .catch(failure => { if (active) setError(failure.message); });
        return () => { active = false; };
    }, [moduleId, revision]);
    const invalidate = () => { setPreview(null); setSuccess(""); setError(""); };
    const working = value => { setBusy(value); onBusy(value); };
    const payload = () => settings?.classroomExam
        ? { text, classroomExam: true, questionCount: settings.questionCount, durationMinutes: settings.durationMinutes }
        : { text, classroomExam, questionCount: Number(questionCount), durationMinutes: Number(durationMinutes) };

    const loadFile = async event => {
        const file = event.target.files?.[0];
        if (!file) return;
        invalidate();
        if (!/\.txt$/i.test(file.name) || file.size > 1_000_000) {
            setText(""); setFileName(""); setError("Wybierz plik TXT do 1 MB zapisany w UTF-8."); return;
        }
        try { setText(new TextDecoder("utf-8", { fatal: true }).decode(await file.arrayBuffer())); setFileName(file.name); }
        catch { setText(""); setFileName(""); setError("Wybierz plik TXT do 1 MB zapisany w UTF-8."); }
        event.target.value = "";
    };
    const check = async () => {
        working(true); setError(""); setSuccess("");
        try { setPreview(await apiFetch(`/questions/module/${moduleId}/import/preview`, { method: "POST", body: JSON.stringify(payload()) })); }
        catch (failure) { setPreview(null); setError(failure.message); }
        finally { working(false); }
    };
    const save = async () => {
        if (!preview || preview.errors.length || busy) return;
        if (!await confirm({ title: t("Import pytań TXT"), message: t("Zapisać pytania w module „{name}”? Klucz odpowiedzi pozostanie dostępny tylko administratorowi.", { name: preview.moduleName }), confirmLabel: t("Zapisz pytania") })) return;
        working(true); setError("");
        try {
            const result = await apiFetch(`/questions/module/${moduleId}/import`, { method: "POST", body: JSON.stringify({ ...payload(), previewToken: preview.previewToken }) });
            setSuccess(t("Zapisano: {count}. Pominięto istniejące: {skipped}.", { count: result.imported, skipped: result.skipped }));
            setPreview(null);
            setSettings(await apiFetch(`/questions/module/${moduleId}/import/settings`));
            await onImported();
        } catch (failure) { setError(failure.message); }
        finally { working(false); }
    };

    return <section className="space-y-5 rounded-3xl border border-teal-400/30 bg-slate-950 p-5 text-slate-100 sm:p-7" aria-label={t("Import pytań TXT")}>
        <div><h2 className="flex items-center gap-3 text-2xl font-bold"><BsUpload aria-hidden="true" />{t("Import pytań TXT")}</h2>
            <p className="mt-2 text-sm leading-6 text-slate-300">{t("Wczytaj jeden plik, np. 200 pytań z odpowiedziami A–D. Najpierw sprawdzisz podgląd, potem zapiszesz całą pulę. Import nie nadpisuje istniejących pytań.")}</p></div>
        {settings?.classroomExam && <p className="rounded-lg border border-slate-600 p-3 text-sm">
            {t("Ten moduł ma prywatną pulę sprawdzianu. Aby dodać egzamin treningowy ABCD, wybierz wyżej inny moduł tego kursu.")}
        </p>}
        {settings?.classroomExam && <div className="space-y-3 rounded-xl border border-teal-500/60 bg-teal-950 p-4">
            <p className="font-semibold">{t(!settings.open ? "Sprawdzian zamknięty — ukryty dla uczniów"
                : settings.coursePublished === false ? "Sprawdzian niewidoczny — kurs jest szkicem"
                : settings.reviewPublished ? "Omówienie — tylko dla osób z podejściem"
                : "Sprawdzian otwarty dla uprawnionych uczniów")}</p>
            {settings.coursePublished === false && <p role="alert" className="text-sm text-amber-200">{t("Kurs jest szkicem. Opublikuj kurs przed udostępnieniem sprawdzianu.")}</p>}
            {settings.contentLanguage && <p className="text-sm">{t("Uczeń: Egzaminy INF → Sprawdziany. Język strony: {lang}.", { lang: settings.contentLanguage.toUpperCase() })}</p>}
            <p className="text-sm">{t("Sprawdzian jest bezpłatny dla wszystkich zalogowanych osób — także w płatnym kursie.")}</p>
            {settings.open && settings.reviewPublished && <p className="text-sm">{t("Aby wpuścić nowych uczniów, wybierz „Ukryj błędy” w panelu podejść.")}</p>}
            <p className="text-sm">{t("Pula: {pool} · Pytania: {count} · Czas: {minutes} min", { pool: settings.poolSize, count: settings.questionCount, minutes: settings.durationMinutes })}</p>
            <ExamSettings moduleId={moduleId} settings={settings} busy={busy} working={working}
                onSaved={updated => { invalidate(); setSettings(updated); }} />
            <button type="button" disabled={busy || (!settings.open && settings.coursePublished === false)} className="rounded-lg border border-teal-300 px-4 py-2 font-semibold disabled:opacity-50" onClick={async () => {
                working(true); setError("");
                try { setSettings(await apiFetch(`/questions/module/${moduleId}/import/availability`, { method: "PUT", body: JSON.stringify({ open: !settings.open }) })); await onImported(); }
                catch (failure) { setError(failure.message); }
                finally { working(false); }
            }}>{t(settings.open ? "Zamknij sprawdzian" : "Udostępnij sprawdzian uczniom")}</button>
            <p className="text-sm">{t("Zamknięcie ukrywa uczniom cały sprawdzian, jego wynik, historię i omówienie. Blokuje także pracę przez bezpośredni link. Odpowiedzi i wyniki pozostają u administratora; czas rozpoczętych prób nie jest zerowany.")}</p>
        </div>}
        {settings?.classroomExam && <ClassTestAttemptAdmin key={`${moduleId}-${settings.open}`} moduleId={moduleId} disabled={busy} onBusy={working}
            onReviewChange={reviewPublished => setSettings(current => ({ ...current, reviewPublished }))} />}
        <div className="flex flex-wrap gap-3">
            <button type="button" className="rounded-lg border border-slate-600 px-4 py-2 text-sm" onClick={downloadQuestionTemplate}><BsDownload className="mr-2 inline" aria-hidden="true" />{t("Pobierz wzór TXT")}</button>
            <button type="button" className="rounded-lg border border-slate-600 px-4 py-2 text-sm" onClick={async () => { try { await navigator.clipboard.writeText(QUESTION_IMPORT_PROMPT); setCopied(true); } catch { setError("Nie udało się skopiować promptu."); } }}><BsClipboard className="mr-2 inline" aria-hidden="true" />{copied ? t("Skopiowano") : t("Skopiuj prompt do pytań")}</button>
        </div>
        <label className="block text-sm font-semibold">{t("Plik z pytaniami (.txt)")}<input type="file" accept=".txt,text/plain" disabled={busy || !moduleId} onChange={loadFile} className="mt-2 block w-full rounded-lg border border-slate-600 p-3 text-sm" /></label>
        {fileName && <p className="break-all text-sm text-slate-300">{fileName}</p>}
        <label className="block text-sm font-semibold">{t("Treść pliku — możesz też wkleić tekst")}<textarea value={text} disabled={busy || !moduleId} onChange={event => { setText(event.target.value); setFileName(""); invalidate(); }} maxLength={1_000_000} spellCheck={false} className="mt-2 min-h-48 w-full rounded-xl border border-slate-600 bg-slate-900 p-4 font-mono text-sm" /></label>
        {!settings?.classroomExam && <>
        <fieldset className="grid gap-3 rounded-xl border border-slate-600 p-4 sm:grid-cols-2" disabled={busy || !settings}>
            <legend className="px-2 text-sm font-semibold">{t("Typ zestawu pytań")}</legend>
            <label className="flex items-start gap-2">
                <input type="radio" name="question-import-mode" checked={!classroomExam}
                    onChange={() => { setClassroomExam(false); invalidate(); }} className="mt-1 accent-teal-500" />
                <span><strong>{t("Egzamin treningowy ABCD")}</strong><br />
                    <span className="text-sm text-slate-300">{t("Wielokrotne podejścia i wynik po oddaniu. Po imporcie dostępny w zakładce Egzaminy INF dla opublikowanego kursu.")}</span>
                </span>
            </label>
            <label className="flex items-start gap-2">
                <input type="radio" name="question-import-mode" checked={classroomExam}
                    onChange={() => { setClassroomExam(true); invalidate(); }} className="mt-1 accent-teal-500" />
                <span><strong>{t("Sprawdzian — jedno podejście")}</strong><br />
                    <span className="text-sm text-slate-300">{t("Prywatna pula. Udostępnisz sprawdzian osobnym przyciskiem.")}</span>
                </span>
            </label>
        </fieldset>
        {classroomExam && <div className="grid gap-4 sm:grid-cols-2">
            <label className="text-sm">{t("Pytania losowane dla ucznia")}<input type="number" min="1" max="200" value={questionCount} disabled={busy} onChange={event => { setQuestionCount(event.target.value); invalidate(); }} className="mt-2 w-full rounded-lg border border-slate-600 bg-slate-900 p-3" /></label>
            <label className="text-sm">{t("Czas sprawdzianu (minuty)")}<input type="number" min="5" max="180" value={durationMinutes} disabled={busy} onChange={event => { setDurationMinutes(event.target.value); invalidate(); }} className="mt-2 w-full rounded-lg border border-slate-600 bg-slate-900 p-3" /></label>
        </div>}
        </>}
        {classroomExam && <p className="text-sm leading-6 text-amber-200">{t("Zasada opuszczania ekranu: dwa ostrzeżenia, trzecie przerywa podejście i blokuje sprawdziany na 60 minut. Tylko tak przerwane podejście można ponowić po przerwie. To nie jest pełna blokada innych aplikacji.")}</p>}
        <button type="button" disabled={busy || !moduleId || !settings || !text.trim()} onClick={check} className="rounded-lg bg-teal-600 px-5 py-3 font-semibold text-white disabled:opacity-40">{busy ? t("Przetwarzanie…") : t("Sprawdź plik i pokaż podgląd")}</button>
        {error && <p role="alert" className="rounded-lg border border-red-400/40 bg-red-950 p-4 text-red-100">{t(error)}</p>}
        {success && <p role="status" className="rounded-lg border border-teal-500 bg-teal-950 p-4 text-teal-100"><BsCheckCircle className="mr-2 inline" />{success}</p>}
        {preview && <div className="space-y-4 rounded-xl border border-slate-600 p-4">
            <h3 className="font-bold">{preview.courseTitle} → {preview.moduleName}</h3>
            <p>{t("Wykryto: {total}. Nowe: {count}. Już istnieją: {duplicates}.", { total: preview.total, count: preview.newQuestions, duplicates: preview.duplicates })}</p>
            <ul className="text-sm text-slate-300">{Object.entries(preview.subjects).map(([subject, count]) => <li key={subject}>{subject}: {count}</li>)}</ul>
            {preview.errors.length > 0 ? <div role="alert" className="rounded-lg bg-red-950 p-4 text-red-100"><h4 className="font-bold">{t("Plik wymaga poprawy — nic nie zostało zapisane")}</h4><ul className="mt-2 list-inside list-disc space-y-1">{preview.errors.slice(0, 30).map((message, index) => <li key={index}>{message}</li>)}</ul></div> : <p className="text-teal-200">{t("Plik jest poprawny. Klucz w podglądzie widzi wyłącznie administrator.")}</p>}
            <div className="max-h-96 space-y-2 overflow-auto">{preview.questions.map(question => <details key={question.number} className="rounded-lg bg-slate-900 p-3"><summary className="cursor-pointer text-sm">{question.number}. {question.content}</summary><ol className="mt-3 space-y-2 text-sm">{question.answers.map((answer, index) => <li key={index} className={answer.correct ? "font-semibold text-teal-200" : "text-slate-300"}>{String.fromCharCode(65 + index)}. {answer.content}{answer.correct && ` ✓ ${t("Poprawna")}`}</li>)}</ol></details>)}</div>
            <button type="button" onClick={save} disabled={busy || preview.errors.length > 0} className="rounded-lg bg-teal-600 px-5 py-3 font-semibold text-white disabled:opacity-40">{t("Zapisz pytania")}</button>
        </div>}
    </section>;
}
