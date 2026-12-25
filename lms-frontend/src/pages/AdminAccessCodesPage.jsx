import TrialReport from "../components/TrialReport";
import { useLocale } from "../context/LocaleContext.jsx";
import { useEffect, useState } from "react";
import { BsClipboardCheck, BsKey, BsTrash } from "react-icons/bs";
import { apiFetch } from "../api/api";

const statusLabels = {
    ACTIVE: "Aktywny",
    REDEEMED: "Wykorzystany",
    EXPIRED: "Wygasł",
    REVOKED: "Unieważniony"
};

export default function AdminAccessCodesPage() {
    const { t, dateLocale } = useLocale();
    const [courses, setCourses] = useState([]);
    const [codes, setCodes] = useState([]);
    const [courseId, setCourseId] = useState("");
    const [accessType, setAccessType] = useState("THIRTY_DAYS");
    const [mode, setMode] = useState("SHARED");
    const [maxUses, setMaxUses] = useState("100");
    const [validityDays, setValidityDays] = useState("30");
    const [publicName,setPublicName] = useState("");
    const [generatedCode, setGeneratedCode] = useState("");
    const [copied, setCopied] = useState(false);
    const [loading, setLoading] = useState(true);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");

    useEffect(() => {
        let active = true;
        Promise.all([apiFetch("/courses?allLanguages=true"), apiFetch("/access-codes")])
            .then(([courseData, codeData]) => {
                if (!active) return;
                setCourses(courseData || []);
                setCodes(codeData || []);
                if (courseData?.length) setCourseId(String(courseData[0].id));
            })
            .catch((e) => { if (active) setError(e.message); })
            .finally(() => { if (active) setLoading(false); });
        return () => { active = false; };
    }, []);

    const createCode = async (event) => {
        event.preventDefault();
        try {
            setBusy(true);
            setError("");
            const created = await apiFetch("/access-codes", {
                method: "POST",
                body: JSON.stringify({
                    courseId: Number(courseId),
                    accessType,
                    maxUses: mode === "SINGLE" ? 1 : mode === "UNLIMITED" ? 0 : Number(maxUses),
                    validityDays: Number(validityDays),
                    publicName: mode!=="SINGLE" && accessType==="THIRTY_DAYS" ? publicName.trim() || undefined : undefined
                })
            });
            setGeneratedCode(created.code);
            setPublicName("");
            setCopied(false);
            setCodes((current) => [created, ...current]);
        } catch (e) {
            setError(e.message || "Nie udało się wygenerować kodu.");
        } finally {
            setBusy(false);
        }
    };

    const revoke = async (id) => {
        if (!window.confirm("Unieważnić ten kod? Nie będzie można go wykorzystać.")) return;
        try {
            setBusy(true);
            const updated = await apiFetch(`/access-codes/${id}`, { method: "DELETE" });
            setCodes((current) => current.map((item) => item.id === id ? updated : item));
        } catch (e) {
            setError(e.message || "Nie udało się unieważnić kodu.");
        } finally {
            setBusy(false);
        }
    };

    const copy = async () => {
        try {
            await navigator.clipboard.writeText(generatedCode);
            setCopied(true);
        } catch {
            setError(t("Nie udało się skopiować kodu. Zaznacz go i skopiuj ręcznie."));
        }
    };

    const refresh = async () => {
        try {
            setCodes(await apiFetch("/access-codes") || []);
        } catch (e) {
            setError(e.message);
        }
    };

    if (loading) return <div className="p-10 text-slate-400">{t("Ładowanie kodów…")}</div>;

    return (
        <div className="mx-auto max-w-6xl space-y-7 text-white">
            <section className="rounded-[34px] border border-violet-500/20 bg-gradient-to-br from-slate-950 via-violet-950 to-blue-950 p-7 sm:p-10">
                <p className="text-xs font-black uppercase tracking-[0.3em] text-violet-300">{t("EduHub Creator")}</p>
                <h1 className="mt-3 text-4xl font-black sm:text-5xl">{t("Kody dostępu")}</h1>
                <p className="mt-4 max-w-3xl text-slate-300">{t("Twórz kody dla pojedynczych kont lub całych kampanii. Okres dostępu liczy się od aktywacji.")}</p>
            </section>

            {error && <div className="rounded-2xl border border-red-500/30 bg-red-500/10 p-4 text-red-200">{error}</div>}

            <section className="grid gap-6 rounded-3xl border border-white/10 bg-white/[0.04] p-6 lg:grid-cols-[1fr_360px]">
                <form onSubmit={createCode} className="space-y-5">
                    {mode!=="SINGLE" && accessType==="THIRTY_DAYS" && <label className="block text-sm">
                        <b>Publiczny kod INF (opcjonalnie)</b>
                        <input value={publicName} maxLength={20} pattern="[A-Z0-9]{5,20}" onChange={e=>setPublicName(e.target.value.toUpperCase())}
                            placeholder="Np. MATURA30" className="my-2 w-full rounded-xl border border-white/10 bg-slate-950 px-4 py-3"/>
                        <span className="text-slate-300">5–20 liter A–Z lub cyfr. Wpisanie nazwy publikuje ofertę na /30-dni-gratis. Puste pole generuje zwykły kod. Najnowsza aktywna oferta pojawi się na karcie kursu.</span>
                    </label>}
                    <label className="block space-y-2">
                        <span className="text-sm font-black text-slate-300">{t("Kurs")}</span>
                        <select value={courseId} onChange={(e) => setCourseId(e.target.value)} required className="w-full rounded-2xl border border-white/10 bg-slate-950 px-4 py-3">
                            {courses.map((course) => <option key={course.id} value={course.id}>{course.title || course.name} · {(course.contentLanguage || "pl").toUpperCase()}</option>)}
                        </select>
                    </label>
                    <div>
                        <p className="text-sm font-black text-slate-300">{t("Rodzaj dostępu")}</p>
                        <div className="mt-2 grid gap-3 sm:grid-cols-2">
                            {[['THIRTY_DAYS', '30 dni', 'Dostęp wygasa po 30 dniach'], ['UNLIMITED', 'Bezterminowy', 'Dostęp bez daty końcowej']].map(([value, title, text]) => (
                                <button key={value} type="button" onClick={() => setAccessType(value)} className={`rounded-2xl border p-4 text-left ${accessType === value ? "border-cyan-300 bg-cyan-300/10" : "border-white/10 bg-black/20"}`}>
                                    <strong>{t(title)}</strong><span className="mt-1 block text-xs text-slate-500">{t(text)}</span>
                                </button>
                            ))}
                        </div>
                    </div>
                    <fieldset>
                        <legend className="text-sm font-black text-slate-300">{t("Liczba kont")}</legend>
                        <div className="mt-2 grid gap-2 sm:grid-cols-3">
                            {[["SINGLE", "Jedno konto"], ["SHARED", "Wiele kont"], ["UNLIMITED", "Bez limitu kont"]].map(([value, label]) => (
                                <button key={value} type="button" aria-pressed={mode === value} onClick={() => setMode(value)} className={`rounded-xl border p-3 text-sm font-bold ${mode === value ? "border-cyan-300 bg-cyan-300/10" : "border-white/10 bg-black/20"}`}>{t(label)}</button>
                            ))}
                        </div>
                        <p className="mt-2 text-xs text-slate-400">{t("Każde konto może wykorzystać dany kod tylko raz.")}</p>
                    </fieldset>
                    <div className="grid gap-3 sm:grid-cols-2">
                        {mode === "SHARED" && <label className="block space-y-2">
                            <span className="text-sm font-bold">{t("Maksymalna liczba kont")}</span>
                            <input type="number" min="2" max="1000000" step="1" required value={maxUses} onChange={e => setMaxUses(e.target.value)} className="w-full rounded-xl border border-white/10 bg-slate-950 px-4 py-3" />
                        </label>}
                        <label className="block space-y-2">
                            <span className="text-sm font-bold">{t("Ważność kodu (dni)")}</span>
                            <input type="number" min="1" max="365" step="1" required value={validityDays} onChange={e => setValidityDays(e.target.value)} className="w-full rounded-xl border border-white/10 bg-slate-950 px-4 py-3" />
                        </label>
                    </div>
                    {mode !== "SINGLE" && accessType === "THIRTY_DAYS" && <p className="rounded-xl border border-emerald-500/30 bg-emerald-500/10 p-3 text-sm text-emerald-200">{t("Promocja: 30 dni od aktywacji, bez karty, opłat i automatycznego odnowienia.")}</p>}
                    <button disabled={busy || !courseId} className="flex items-center gap-2 rounded-2xl bg-gradient-to-r from-cyan-500 to-blue-600 px-6 py-4 font-black disabled:opacity-50">
                        <BsKey /> {busy ? t("Generowanie…") : t("Wygeneruj kod dostępu")}
                    </button>
                </form>

                <div className="rounded-3xl border border-dashed border-cyan-400/30 bg-cyan-400/[0.05] p-6">
                    <p className="text-xs font-black uppercase tracking-[0.2em] text-cyan-300">{t("Nowy kod")}</p>
                    {generatedCode ? <>
                        <p className="mt-5 break-all font-mono text-2xl font-black tracking-wider">{generatedCode}</p>
                        <button type="button" onClick={copy} className="mt-5 flex items-center gap-2 rounded-xl border border-white/10 px-4 py-2 font-bold"><BsClipboardCheck />{copied ? t("Skopiowano") : t(" Kopiuj kod")}</button>
                        <p className="mt-4 text-xs leading-5 text-amber-200">{t("Skopiuj go teraz. Pełny kod nie będzie później ponownie wyświetlany.")}</p>
                    </> : <p className="mt-5 text-sm leading-6 text-slate-500">{t("Po wygenerowaniu pełny kod pojawi się tutaj tylko raz.")}</p>}
                </div>
            </section>

            <section className="space-y-3">
                <TrialReport codes={codes} />
                <div className="flex items-center justify-between gap-3"><h2 className="text-2xl font-black">{t("Historia kodów")}</h2><button type="button" onClick={refresh} className="rounded-xl border border-white/10 px-4 py-2 text-sm font-bold">{t("Odśwież")}</button></div>
                {codes.length === 0 ? <div className="rounded-2xl border border-dashed border-white/10 p-8 text-center text-slate-500">{t("Nie wygenerowano jeszcze żadnego kodu.")}</div> : codes.map((code) => (
                    <article key={code.id} className="flex flex-col gap-4 rounded-2xl border border-white/10 bg-white/[0.035] p-5 lg:flex-row lg:items-center">
                        <div className="min-w-0 flex-1">
                            <div className="flex flex-wrap items-center gap-2"><strong className="font-mono text-cyan-300">{code.code || code.codePreview}</strong><span className="rounded-full bg-white/5 px-2 py-1 text-xs font-black">{t(statusLabels[code.status])}</span></div>
                            <p className="mt-2 font-bold">{code.courseTitle}</p>
                            <p className="mt-1 text-xs text-slate-500">{code.accessType === "UNLIMITED" ? t("Dostęp bezterminowy") : t("Dostęp na 30 dni")}{t(" · kod ważny do ")}{new Date(code.expiresAt).toLocaleString(dateLocale)}</p>
                            <p className="mt-2 text-sm text-cyan-200">{t("Użycia")} {code.usageCount ?? (code.redeemedAt ? 1 : 0)} / {code.maxUses === 0 ? t("Bez limitu") : code.maxUses ?? 1}</p>
                            {code.redeemedByEmail && <p className="mt-1 text-xs text-emerald-300">{t("Wykorzystał: ")}{code.redeemedByEmail}</p>}
                        </div>
                        {code.status === "ACTIVE" && <button type="button" disabled={busy} onClick={() => revoke(code.id)} className="flex items-center gap-2 rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2 text-sm font-black text-red-200"><BsTrash />{t(" Unieważnij")}</button>}
                    </article>
                ))}
            </section>
        </div>
    );
}
