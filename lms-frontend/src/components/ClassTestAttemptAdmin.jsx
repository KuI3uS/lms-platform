import { useEffect, useRef, useState } from "react";
import { apiFetch } from "../api/api";
import { useLocale } from "../context/LocaleContext";
import { useFeedback } from "../context/FeedbackContext";

export default function ClassTestAttemptAdmin({ moduleId, disabled, onBusy, onCleared }) {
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
    const [clearConfirmation, setClearConfirmation] = useState("");
    const load = async (page = 0) => {
        setBusy(true); setError("");
        try {
            const [data, reviewSettings] = await Promise.all([
                apiFetch(`/admin/class-tests/${moduleId}/attempts?page=${page}`),
                apiFetch(`/admin/class-tests/${moduleId}/review`)
            ]);
            setReview(reviewSettings);
            setRows(current => page === 0 ? data.attempts : [...current, ...data.attempts]);
            setTotal(data.total); setNextPage(data.nextPage); setLoaded(true);
        } catch (failure) { setError(failure.message); }
        finally { setBusy(false); }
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
        try { setReview(await apiFetch(`/admin/class-tests/${moduleId}/review`, { method: "PUT", body: JSON.stringify({ published: !review.published }) })); }
        catch (failure) { setError(failure.message); }
        finally { setBusy(false); onBusy(false); }
    };
    const clearPool = async () => {
        if (!await confirm({ title: t("Usuń całą pulę pytań"),
            message: t("Usunąć {count} pytań z aktywnej puli tego sprawdzianu? Nieużywane pytania zostaną trwale usunięte. Użyte pozostaną wyłącznie w historii podejść. Wyniki uczniów nie zostaną skasowane.", { count: review.poolSize }),
            confirmLabel: t("Potwierdź usunięcie puli"), danger: true })) return;
        if (!active.current) return;
        setBusy(true); onBusy(true); setError(""); setSuccess("");
        try {
            const result = await apiFetch(`/admin/class-tests/${moduleId}/questions`, { method: "DELETE", body: JSON.stringify({ confirmation: clearConfirmation, poolToken: review.poolToken }) });
            setSuccess(t("Usunięto z puli: {count}. Zachowano w historii: {archived}.", { count: result.removedFromPool, archived: result.archived }));
            setClearConfirmation(""); await load(); await onCleared?.();
        } catch (failure) { setError(failure.message); }
        finally { setBusy(false); onBusy(false); }
    };
    return <details className="rounded-xl border border-slate-600 bg-slate-900 p-4" onToggle={event => {
        if (event.currentTarget.open && !loaded && !busy) load();
    }}>
        <summary className="cursor-pointer font-semibold">{t("Podejścia uczniów i reset po błędzie")}</summary>
        <p className="mt-3 text-sm leading-6 text-slate-300">{t("Reset dotyczy tylko wybranego ucznia. Kończy bieżącą próbę, znosi blokadę i pozwala rozpocząć nowy zestaw. Zachowuje poprzednie odpowiedzi, wynik i informację o administratorze oraz powodzie resetu.")}</p>
        {review && <section className="mt-4 rounded-xl border border-teal-500 p-4">
            <h3 className="font-bold">{t("Publikacja błędów")}</h3>
            <p className="mt-2 text-sm text-slate-300">{t("Wynik punktowy pozostaje dostępny po zakończeniu. Poprawne odpowiedzi do własnych błędów uczeń zobaczy dopiero po Twojej publikacji. Najpierw zamknij sprawdzian i poczekaj na zakończenie wszystkich prób.")}</p>
            <p className="mt-2 text-sm">{t("Trwające podejścia: {count}", { count: review.activeAttempts })}</p>
            <button type="button" className="mt-3 rounded-lg border border-teal-300 px-4 py-2 font-semibold disabled:opacity-40" disabled={busy || disabled || (!review.published && (review.examOpen || review.activeAttempts > 0))} onClick={publishReview}>{t(review.published ? "Ukryj błędy" : "Opublikuj błędy")}</button>
            <p className="mt-2 text-sm text-slate-300">{t("Po ponownym otwarciu sprawdzianu podgląd błędów jest ukrywany. Ujawnionych wcześniej odpowiedzi nie da się jednak cofnąć — dla kolejnej grupy rozważ nową pulę.")}</p>
        </section>}
        {review && <details className="mt-4 rounded-xl border border-red-500/60 p-4">
            <summary className="cursor-pointer font-semibold text-red-200">{t("Usuwanie całej puli")}</summary>
            <p className="mt-3 text-sm text-slate-300">{t("Ta operacja dotyczy tylko wybranego sprawdzianu. Najpierw go zamknij i poczekaj, aż nikt nie będzie pisał. Pytania użyte w podejściach zachowamy w historii, ale nie będą już losowane.")}</p>
            <label className="mt-3 block text-sm">{t("Wpisz USUŃ, aby potwierdzić usunięcie puli")}<input type="text" value={clearConfirmation} disabled={busy || disabled} onChange={event => setClearConfirmation(event.target.value)} className="mt-2 w-full rounded-lg border border-red-400 bg-slate-950 p-3" /></label>
            <button type="button" className="mt-3 rounded-lg border border-red-300 px-4 py-2 font-semibold text-red-200 disabled:opacity-40" disabled={busy || disabled || review.examOpen || review.activeAttempts > 0 || !review.poolSize || clearConfirmation !== "USUŃ"} onClick={clearPool}>{t("Usuń całą pulę pytań")}</button>
        </details>}
        <label className="mt-4 block text-sm">{t("Powód resetu — zapisywany w historii")}<input type="text" value={reason} maxLength={500} disabled={busy || disabled} onChange={event => setReason(event.target.value)} className="mt-2 w-full rounded-lg border border-slate-500 bg-slate-950 p-3" /></label>
        <button type="button" className="mt-4 rounded-lg border border-slate-400 px-4 py-2" disabled={busy || disabled} onClick={() => load()}>{t("Odśwież podejścia")}</button>
        {error && <p role="alert" className="mt-3 text-red-200">{t(error)}</p>}
        {success && <p role="status" className="mt-3 text-teal-200">{success}</p>}
        {loaded && <p className="mt-4 text-sm text-slate-300">{t("Podejścia do obsługi: {count}", { count: total })}</p>}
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
