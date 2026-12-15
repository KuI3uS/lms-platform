import { useEffect, useRef, useState } from "react";
import { BsTrash } from "react-icons/bs";
import { apiFetch } from "../api/api";
import { useLocale } from "../context/LocaleContext";
import { useFeedback } from "../context/FeedbackContext";

export default function QuestionPoolActions({ moduleId, moduleName, revision, disabled, onBusy, onChanged }) {
    const { t } = useLocale();
    const { confirm } = useFeedback();
    const active = useRef(true);
    const [snapshot, setSnapshot] = useState(null);
    const settings = snapshot && snapshot.revision === revision ? snapshot.data : null;
    const [busy, setBusy] = useState(false);
    const [expanded, setExpanded] = useState(false);
    const [confirmation, setConfirmation] = useState("");
    const [error, setError] = useState("");
    const [success, setSuccess] = useState("");
    useEffect(() => { active.current = true; return () => { active.current = false; }; }, []);
    useEffect(() => {
        let current = true;
        apiFetch(`/admin/class-tests/${moduleId}/review`)
            .then(data => { if (current) { setSnapshot({ revision, data }); setError(""); } })
            .catch(failure => { if (current) setError(failure.message); });
        return () => { current = false; };
    }, [moduleId, revision]);
    const refresh = async () => {
        setBusy(true); setError("");
        try { setSnapshot({ revision, data: await apiFetch(`/admin/class-tests/${moduleId}/review`) }); }
        catch (failure) { setError(failure.message); }
        finally { setBusy(false); }
    };
    const clear = async () => {
        if (!settings || settings.examOpen || settings.activeAttempts > 0 || !settings.poolSize || confirmation !== "USUŃ") return;
        const approved = await confirm({ title: t("Usuń wszystkie pytania"),
            message: t("Usunąć wszystkie {count} pytania z puli modułu „{name}”? Zapisane wyniki i odpowiedzi uczniów zostaną zachowane. Usunięte z puli pytania nie będą już losowane.", { count: settings.poolSize, name: moduleName }),
            confirmLabel: t("Potwierdź usunięcie puli"), danger: true });
        if (!approved || !active.current) return;
        setBusy(true); onBusy(true); setError(""); setSuccess("");
        try {
            const result = await apiFetch(`/admin/class-tests/${moduleId}/questions`, { method: "DELETE", body: JSON.stringify({ confirmation, poolToken: settings.poolToken }) });
            setSuccess(t("Usunięto z aktywnej puli: {count}. Dotychczasowe wyniki i odpowiedzi pozostają bez zmian.", { count: result.removedFromPool }));
            setConfirmation(""); setExpanded(false);
            await onChanged();
        } catch (failure) { setError(failure.message); }
        finally { setBusy(false); onBusy(false); }
    };
    return <section aria-label={t("Zarządzanie pulą pytań")} className="space-y-4 rounded-2xl border border-red-300 bg-red-50 p-5 text-slate-900">
        <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="min-w-0"><h2 className="text-xl font-bold">{t("Zarządzanie pulą pytań")}</h2><p className="mt-1 break-words text-sm">{moduleName}{settings && ` · ${t("Pytania w puli: {count}", { count: settings.poolSize })}`}</p></div>
            <button type="button" disabled={busy || disabled} onClick={() => { setExpanded(value => !value); setConfirmation(""); setSuccess(""); }} className="flex items-center gap-2 rounded-xl bg-red-700 px-5 py-3 font-semibold text-white disabled:opacity-50"><BsTrash aria-hidden="true" />{t("Usuń wszystkie pytania")}</button>
        </div>
        <p className="text-sm">{t("Usuwasz pytania tylko z wybranego modułu. Historia sprawdzianów i wyniki uczniów nie zostaną skasowane.")}</p>
        {expanded && <div className="space-y-3 border-t border-red-200 pt-4">
            {settings?.examOpen && <p role="status" className="font-semibold">{t("Najpierw kliknij „Zamknij sprawdzian” w sekcji poniżej, a następnie wróć do usuwania puli.")}</p>}
            {settings?.activeAttempts > 0 && <p role="status" className="font-semibold">{t("Trwające podejścia: {count}", { count: settings.activeAttempts })}. {t("Poczekaj na ich zakończenie lub zresetuj wybrane podejście po błędzie technicznym.")}</p>}
            {settings?.poolSize === 0 && <p>{t("W tym module nie ma jeszcze pytań.")}</p>}
            <label className="block text-sm font-semibold">{t("Wpisz USUŃ, aby potwierdzić usunięcie puli")}<input type="text" autoComplete="off" value={confirmation} disabled={busy || disabled} onChange={event => setConfirmation(event.target.value)} className="mt-2 block w-full max-w-sm rounded-lg border border-red-400 bg-white p-3 text-slate-900" /></label>
            <div className="flex flex-wrap gap-3"><button type="button" onClick={clear} disabled={busy || disabled || !settings || settings.examOpen || settings.activeAttempts > 0 || !settings.poolSize || confirmation !== "USUŃ"} className="rounded-lg bg-red-700 px-4 py-3 font-semibold text-white disabled:opacity-50">{t("Potwierdź usunięcie puli")}</button><button type="button" disabled={busy || disabled} onClick={refresh} className="rounded-lg border border-slate-400 px-4 py-3">{t("Odśwież stan puli")}</button></div>
        </div>}
        {error && <p role="alert" className="font-semibold text-red-800">{t(error)}</p>}
        {success && <p role="status" className="font-semibold text-teal-900">{success}</p>}
    </section>;
}
