import { useEffect, useRef, useState } from "react";
import { apiFetch } from "../api/api";
import { useLocale } from "../context/LocaleContext";
import { useFeedback } from "../context/FeedbackContext";
import { BULK_RESET_CONFIRMATION, readAdminExamState, previewAllAttemptResets, resetAllExamAttempts } from "../utils/adminExamActions";

export default function ClassTestAttemptAdmin({ moduleId, disabled, onBusy, onReviewChange }) {
    const { t } = useLocale();
    const { confirm } = useFeedback();
    const active = useRef(true);
    useEffect(() => { active.current = true; return () => { active.current = false; }; }, []);
    const [rows, setRows] = useState([]);
    const [total, setTotal] = useState(0);
    const [nextPage, setNextPage] = useState(null);
    const [loaded, setLoaded] = useState(false);
    const [busy, setBusy] = useState(false);
    const [reason, setReason] = useState(() => t("Problem techniczny podczas sprawdzianu"));
    const [error, setError] = useState("");
    const [success, setSuccess] = useState("");
    const [review, setReview] = useState(null);
    const [refreshing, setRefreshing] = useState(false);
    const [lastRefresh, setLastRefresh] = useState(null);
    const [bulkConfirmation, setBulkConfirmation] = useState("");
    const [bulkResetting, setBulkResetting] = useState(false);
    const bulkPending = useRef(false);
    const load = async (page = 0) => {
        setBusy(true); setRefreshing(true); setError("");
        try {
            const { data, review: reviewSettings } = await readAdminExamState(apiFetch, moduleId, page);
            if (!active.current) return;
            setReview(reviewSettings);
            setRows(current => page === 0 ? data.attempts : [...current, ...data.attempts]);
            setTotal(data.total); setNextPage(data.nextPage); setLoaded(true);
            setLastRefresh(new Date());
        } catch (failure) { if (active.current) setError(failure.message); }
        finally { if (active.current) { setBusy(false); setRefreshing(false); } }
    };
    const reset = async row => {
        const name = row.studentName || row.studentEmail;
        if (!await confirm({ title: t("Reset podejścia ucznia"),
            message: t("Odblokować nowe podejście dla: {name}? Bieżące podejście zostanie zamknięte i pozostanie w historii. Blokada 60 minut zostanie zdjęta. Sam sprawdzian nie zostanie udostępniony automatycznie całej klasie.", { name }),
            confirmLabel: t("Potwierdź reset"), danger: true })) return;
        if (!active.current) return;
        setBusy(true); onBusy(true); setError(""); setSuccess("");
        try {
            await apiFetch(`/admin/class-tests/${moduleId}/attempts/${row.attemptId}/reset`, {
                method: "POST", body: JSON.stringify({ reason: reason.trim() })
            });
            setSuccess(t("Nowe podejście zostało odblokowane. Poprzedni wynik zachowano w historii."));
            await load();
        } catch (failure) { setError(failure.message); }
        finally { setBusy(false); onBusy(false); }
    };
    const publishReview = async () => {
        if (!await confirm({ title: t("Publikacja błędów"),
            message: t(review.published ? "Ukryć podgląd błędów uczniów? Wcześniej przeczytanych odpowiedzi nie można cofnąć." : "Opublikować podgląd błędów? Każdy uczeń zobaczy wyłącznie swoje błędne i pominięte pytania oraz poprawne odpowiedzi. Wyniki i odpowiedzi nie zostaną zmienione."),
            confirmLabel: t(review.published ? "Ukryj błędy" : "Opublikuj błędy"), danger: false })) return;
        if (!active.current) return;
        setBusy(true); onBusy(true); setError(""); setSuccess("");
        try {
            const updated = await apiFetch(`/admin/class-tests/${moduleId}/review`, { method: "PUT", body: JSON.stringify({ published: !review.published }) });
            setReview(updated);
            onReviewChange(updated.published);
        }
        catch (failure) { setError(failure.message); }
        finally { setBusy(false); onBusy(false); }
    };
    const resetAll = async () => {
        if (busy || disabled || bulkPending.current || bulkConfirmation !== BULK_RESET_CONFIRMATION || reason.trim().length < 5) return;
        bulkPending.current = true;
        setBusy(true); setBulkResetting(true); onBusy(true); setError(""); setSuccess("");
        try {
            const preview = await previewAllAttemptResets(apiFetch, moduleId);
            if (!active.current) return;
            if (!preview.total) {
                setSuccess(t("Nie ma podejść do zresetowania."));
                await load(); return;
            }
            if (!await confirm({ title: t("Reset wszystkich podejść w tym sprawdzianie"), danger: true,
                message: t("Zresetować wszystkie {count} podejścia? Trwające próby: {active}. Zostaną zakończone. Zdejmiemy blokady objętym resetem uczniom i ukryjemy omówienie. Dotychczasowe odpowiedzi, wyniki i historia zostaną zachowane. Dostępność sprawdzianu nie zmieni się.", { count: preview.total, active: preview.activeAttempts }),
                confirmLabel: t("Potwierdzam reset wszystkich podejść") })) return;
            if (!active.current) return;
            const result = await resetAllExamAttempts(apiFetch, moduleId, preview, reason, bulkConfirmation);
            if (!active.current) return;
            setBulkConfirmation("");
            onReviewChange(result.reviewPublished);
            setSuccess(t("Zresetowano {count} podejść. Poprzednie wyniki zachowano w historii administratora.", { count: result.resetAttempts }));
            await load();
        } catch (failure) {
            if (active.current) setError(failure.code === "REQUEST_TIMEOUT"
                ? t("Nie otrzymano potwierdzenia resetu na czas. Odśwież listę przed ponowieniem — operacja mogła już zostać zapisana.") : failure.message);
        } finally {
            bulkPending.current = false;
            if (active.current) { setBusy(false); setBulkResetting(false); }
            onBusy(false);
        }
    };
    return <details className="rounded-xl border border-slate-600 bg-slate-900 p-4" onToggle={event => {
        if (event.currentTarget.open && !loaded && !busy) load();
    }}>
        <summary className="cursor-pointer font-semibold">{t("Podejścia uczniów i reset po błędzie")}</summary>
        <p className="mt-3 text-sm leading-6 text-slate-300">{t("Reset dotyczy tylko wybranego ucznia. Kończy bieżącą próbę, znosi blokadę i pozwala rozpocząć nowy zestaw. Zachowuje poprzednie odpowiedzi, wynik i informację o administratorze oraz powodzie resetu.")}</p>
        {review && <section className="mt-4 rounded-xl border border-teal-500 p-4">
            <h3 className="font-bold">{t("Publikacja błędów")}</h3>
            <p className="mt-2 text-sm text-slate-300">{t("Poczekaj na zakończenie wszystkich prób. Opublikowanie omówienia blokuje nowe podejścia. Uczeń zobaczy wyniki i błędy tylko, gdy sprawdzian jest udostępniony. Zamknięcie ukrywa także historię i omówienie.")}</p>
            <p className="mt-2 text-sm">{t("Trwające podejścia: {count}", { count: review.activeAttempts })}</p>
            <button type="button" className="mt-3 rounded-lg border border-teal-300 px-4 py-2 font-semibold disabled:opacity-40" disabled={busy || disabled || (!review.published && review.activeAttempts > 0)} onClick={publishReview}>{t(review.published ? "Ukryj błędy" : "Opublikuj błędy")}</button>
            <p className="mt-2 text-sm text-slate-300">{t("Po ponownym otwarciu sprawdzianu podgląd błędów jest ukrywany. Ujawnionych wcześniej odpowiedzi nie da się jednak cofnąć — dla kolejnej grupy rozważ nową pulę.")}</p>
        </section>}
        <label className="mt-4 block text-sm">{t("Powód resetu — zapisywany w historii")}<input type="text" value={reason} maxLength={500} disabled={busy || disabled} onChange={event => setReason(event.target.value)} className="mt-2 w-full rounded-lg border border-slate-500 bg-slate-950 p-3" /></label>
        <button type="button" className="mt-4 rounded-lg border border-slate-400 px-4 py-2 disabled:opacity-50" disabled={busy || disabled} onClick={() => load()}>{t(refreshing ? "Odświeżanie podejść…" : "Odśwież podejścia")}</button>
        {lastRefresh && <p role="status" className="mt-2 text-sm text-slate-300">{t("Lista zaktualizowana: {time}", { time: lastRefresh.toLocaleTimeString() })}</p>}
        {error && <p role="alert" className="mt-3 text-red-200">{t(error)}</p>}
        {success && <p role="status" className="mt-3 text-teal-200">{success}</p>}
        {loaded && <p className="mt-4 text-sm text-slate-300">{t("Podejścia do obsługi: {count}", { count: total })}</p>}
        {loaded && <section aria-label={t("Reset wszystkich podejść w tym sprawdzianie")} className="mt-4 space-y-3 rounded-xl border border-amber-400/60 bg-amber-950/30 p-4">
            <h3 className="font-bold text-amber-100">{t("Reset wszystkich podejść w tym sprawdzianie")}</h3>
            <p className="text-sm leading-6 text-slate-200">{t("Reset obejmuje całą listę, także niewczytane strony. Nie usuwa pytań ani historii. Przerywa trwające próby i pozwala rozpocząć nowy zestaw. Zamknięty sprawdzian pozostaje zamknięty.")}</p>
            <p className="text-sm text-amber-100">{t("Ujawnionych wcześniej odpowiedzi nie można cofnąć. Dla kolejnej grupy rozważ nową pulę.")}</p>
            <label className="block text-sm">{t("Wpisz RESETUJ WSZYSTKIE, aby odblokować przycisk")}
                <input type="text" value={bulkConfirmation} onChange={event => setBulkConfirmation(event.target.value)} disabled={busy || disabled} autoComplete="off" spellCheck={false} maxLength={40} placeholder={BULK_RESET_CONFIRMATION} className="mt-2 block w-full rounded-lg border border-amber-400/60 bg-slate-950 p-3 text-white" />
            </label>
            <button type="button" disabled={busy || disabled || total === 0 || reason.trim().length < 5 || bulkConfirmation !== BULK_RESET_CONFIRMATION} onClick={resetAll} className="rounded-lg border border-amber-300 bg-amber-100 px-4 py-3 font-semibold text-slate-950 disabled:opacity-40">{t(bulkResetting ? "Resetowanie wszystkich podejść…" : "Resetuj wszystkie podejścia")}</button>
        </section>}
        <div className="mt-3 space-y-3">{rows.map(row => <article key={row.attemptId} className="rounded-xl border border-slate-600 bg-slate-950 p-4">
            <p className="break-words font-semibold">{row.studentName || row.studentEmail}</p>
            {row.studentName && <p className="break-all text-sm text-slate-300">{row.studentEmail}</p>}
            <p className="mt-2 text-sm text-slate-300">{t(row.status === "IN_PROGRESS" ? "Podejście w toku" : row.focusTerminated ? "Przerwane po ostrzeżeniach" : "Podejście zakończone")} · {row.status === "IN_PROGRESS" ? t("Wynik po zakończeniu") : `${row.correctAnswers}/${row.totalQuestions}`} · {t("Ostrzeżenia: {count}", { count: row.warnings })}</p>
            {row.scoreConsistent !== null && row.scoreConsistent !== undefined && <p className={`mt-2 text-sm ${row.scoreConsistent ? "text-teal-200" : "text-amber-200"}`}>{t(row.scoreConsistent ? "Punktacja zgodna z zapisanymi odpowiedziami" : "Rozbieżność punktacji — przeliczono {count} poprawnych odpowiedzi. Wynik nie został zmieniony.", { count: row.recalculatedCorrect })}</p>}
            <button type="button" disabled={busy || disabled || reason.trim().length < 5} onClick={() => reset(row)} className="mt-3 rounded-lg border border-amber-400 px-4 py-2 font-semibold text-amber-200 disabled:opacity-40">{t("Resetuj podejście tego ucznia")}</button>
        </article>)}</div>
        {nextPage !== null && <button type="button" disabled={busy || disabled} className="mt-4 rounded-lg border border-slate-400 px-4 py-2" onClick={() => load(nextPage)}>{t("Wczytaj kolejne podejścia")}</button>}
    </details>;
}
