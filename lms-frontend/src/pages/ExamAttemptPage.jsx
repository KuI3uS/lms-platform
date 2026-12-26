import { useLocale } from "../context/LocaleContext.jsx";
import { useCallback, useEffect, useRef, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import {
    BsArrowLeft,
    BsCheckCircleFill,
    BsClockFill,
    BsExclamationTriangle,
    BsTrophyFill
} from "react-icons/bs";
import { apiFetch } from "../api/api";
import { pollExamData } from "../utils/examPolling";
import { useFeedback } from "../context/FeedbackContext";
import { useExamFocusGuard } from "../components/useExamFocusGuard.js";
import ExamMistakeReview from "../components/ExamMistakeReview";

function formatTime(seconds) {
    const safe = Math.max(0, seconds);
    const minutes = Math.floor(safe / 60).toString().padStart(2, "0");
    const rest = (safe % 60).toString().padStart(2, "0");
    return `${minutes}:${rest}`;
}

export default function ExamAttemptPage() {
    const { attemptId } = useParams();
    return <ExamAttempt key={attemptId} attemptId={attemptId} />;
}

function ExamAttempt({ attemptId }) {
    const { t } = useLocale();
    const navigate = useNavigate();
    const { confirm } = useFeedback();
    const [attempt, setAttempt] = useState(null);
    const [answers, setAnswers] = useState({});
    const [remaining, setRemaining] = useState(0);
    const [loading, setLoading] = useState(true);
    const [submitting, setSubmitting] = useState(false);
    const [error, setError] = useState("");
    const [unavailable, setUnavailable] = useState(false);
    const answersRef = useRef({});
    const tabSwitchesRef = useRef(0);
    const submittedRef = useRef(false);
    const revisionRef = useRef(0);
    const saveQueueRef = useRef(Promise.resolve());
    const serverOffsetRef = useRef(0);
    const [saveState, setSaveState] = useState("saved");
    const [acknowledgedWarnings, setAcknowledgedWarnings] = useState(0);
    const concealClosedTest = useCallback(failure => {
        if (failure?.status !== 410) return false;
        submittedRef.current = true;
        answersRef.current = {};
        setAnswers({});
        setAttempt(null);
        setUnavailable(true);
        return true;
    }, []);
    const onFocusClosed = useCallback(result => {
        submittedRef.current = true;
        setAttempt(result);
    }, []);
    const focus = useExamFocusGuard({ attemptId,
        enabled: attempt?.examType === "CLASS_TEST" && attempt.status === "IN_PROGRESS",
        initialCount: attempt?.tabSwitchCount || 0, limit: attempt?.focusLimit || 3, onClosed: onFocusClosed,
        onUnavailable: concealClosedTest });
    const focusBlocked = attempt?.examType === "CLASS_TEST" && focus.count >= (attempt.focusLimit || 3);

    const finishExam = useCallback(async () => {
        if (submittedRef.current) return;
        submittedRef.current = true;
        setSubmitting(true);
        setError("");

        try {
            const result = await apiFetch(`/exams/${attemptId}/submit`, {
                method: "POST",
                body: JSON.stringify({
                    answers: Object.entries(answersRef.current).map(([questionId, answerId]) => ({
                        questionId: Number(questionId),
                        answerId
                    })),
                    tabSwitchCount: tabSwitchesRef.current,
                    revision: revisionRef.current
                })
            });
            setAttempt(result);
        } catch (submitError) {
            if (concealClosedTest(submitError)) return;
            submittedRef.current = false;
            setError(submitError.message || "Nie udało się zakończyć egzaminu.");
        } finally {
            setSubmitting(false);
        }
    }, [attemptId, concealClosedTest]);

    useEffect(() => {
        let active = true;
        apiFetch(`/exams/${attemptId}`)
            .then((data) => {
                if (!active) return;
                setUnavailable(false);
                setAttempt(data);
                const restored = Object.fromEntries((data.savedAnswers || []).map(answer => [answer.questionId, answer.answerId]));
                answersRef.current = restored;
                setAnswers(restored);
                revisionRef.current = data.answerRevision || 0;
                serverOffsetRef.current = data.serverTime ? new Date(data.serverTime).getTime() - Date.now() : 0;
                setRemaining(Math.max(
                    0,
                    Math.ceil((new Date(data.deadline || data.expiresAt).getTime() - Date.now() - serverOffsetRef.current) / 1000)
                ));
                submittedRef.current = data.status !== "IN_PROGRESS";
            })
            .catch((loadError) => {
                if (active && !concealClosedTest(loadError)) setError(loadError.message || "Nie udało się pobrać egzaminu.");
            })
            .finally(() => {
                if (active) setLoading(false);
            });
        return () => {
            active = false;
        };
    }, [attemptId, concealClosedTest]);

    useEffect(() => {
        // While writing, the focus guard already checks the same endpoint.
        if (attempt?.examType !== "CLASS_TEST" || attempt.status === "IN_PROGRESS") return undefined;
        return pollExamData({
            immediate: false,
            read: options => apiFetch(`/exams/${attemptId}/focus-events`, options),
            receive: result => { if (result.status !== "IN_PROGRESS") setAttempt(result); },
            failed: concealClosedTest
        });
    }, [attempt?.examType, attempt?.status, attemptId, concealClosedTest]);

    useEffect(() => {
        if (attempt?.status !== "IN_PROGRESS") return undefined;
        const timer = window.setInterval(() => {
            const seconds = Math.max(
                0,
                Math.ceil((new Date(attempt.deadline || attempt.expiresAt).getTime() - Date.now() - serverOffsetRef.current) / 1000)
            );
            setRemaining(seconds);
            if (seconds === 0) finishExam();
        }, 1000);
        return () => window.clearInterval(timer);
    }, [attempt, finishExam]);

    useEffect(() => {
        const onVisibilityChange = () => {
            if (document.hidden && attempt?.status === "IN_PROGRESS" && attempt.examType !== "CLASS_TEST") {
                tabSwitchesRef.current += 1;
            }
        };
        document.addEventListener("visibilitychange", onVisibilityChange);
        return () => document.removeEventListener("visibilitychange", onVisibilityChange);
    }, [attempt?.status, attempt?.examType]);

    const persistAnswers = useCallback((snapshot, revision) => {
        setSaveState("saving");
        saveQueueRef.current = saveQueueRef.current.catch(() => {}).then(async () => {
            const result = await apiFetch(`/exams/${attemptId}/answers`, {
                method: "PUT", body: JSON.stringify({ revision, answers: Object.entries(snapshot).map(([questionId, answerId]) => ({ questionId: Number(questionId), answerId })) })
            });
            if (result.status !== "IN_PROGRESS") {
                submittedRef.current = true;
                setAttempt(result);
            }
            if (revision === revisionRef.current) setSaveState("saved");
        }).catch(failure => { if (!concealClosedTest(failure) && !submittedRef.current) setSaveState("error"); });
    }, [attemptId, concealClosedTest]);

    useEffect(() => {
        if (attempt?.examType !== "CLASS_TEST" || attempt.status !== "IN_PROGRESS" || saveState !== "error") return undefined;
        const timer = window.setTimeout(() => persistAnswers(answersRef.current, revisionRef.current), 3000);
        return () => window.clearTimeout(timer);
    }, [attempt?.examType, attempt?.status, saveState, persistAnswers]);

    const selectAnswer = (questionId, answerId) => {
        if (submittedRef.current || submitting || remaining <= 0 || focusBlocked) return;
        const next = { ...answersRef.current, [questionId]: answerId };
        answersRef.current = next;
        setAnswers(next);
        if (attempt.examType === "CLASS_TEST") persistAnswers(next, ++revisionRef.current);
    };

    const requestFinish = async () => {
        if (focusBlocked) return;
        if (attempt.examType === "CLASS_TEST" && !await confirm({ title: t("Wyślij sprawdzian"),
            message: t("Po wysłaniu zobaczysz wynik. Nie będzie można zmienić odpowiedzi ani rozpocząć kolejnego podejścia."), confirmLabel: t("Wyślij sprawdzian") })) return;
        finishExam();
    };

    if (loading) {
        return (
            <div className="flex min-h-[55vh] items-center justify-center">
                <div className="h-12 w-12 animate-spin rounded-full border-4 border-violet-400 border-t-transparent" />
            </div>
        );
    }

    if (unavailable) return <section role="status" className="mx-auto max-w-2xl rounded-2xl border border-slate-300 bg-white p-8 text-center text-slate-900">
        <h1 className="text-2xl font-bold">{t("Sprawdzian został zamknięty")}</h1>
        <p className="mt-4">{t("Egzamin i wyniki są teraz ukryte. Zapisane odpowiedzi zachowano dla administratora.")}</p>
        <button type="button" className="mt-6 rounded-xl bg-teal-800 px-5 py-3 font-semibold text-white" onClick={() => navigate("/exams", { replace: true })}>{t(" Wróć do egzaminów")}</button>
    </section>;

    if (!attempt) {
        return (
            <div className="mx-auto max-w-2xl rounded-3xl border border-red-500/20 bg-red-500/10 p-8 text-center text-red-200">
                {error || t("Nie znaleziono egzaminu.")}
            </div>
        );
    }

    const startAnotherPractice = async () => {
        setSubmitting(true);
        setError("");
        try {
            const nextAttempt = await apiFetch("/exams/start", {
                method: "POST",
                body: JSON.stringify({
                    courseId: attempt.courseId,
                    examType: "PRACTICE",
                    questionCount: attempt.totalQuestions,
                    durationMinutes: attempt.durationMinutes,
                }),
            });
            navigate(`/exams/${nextAttempt.id}`);
        } catch (failure) {
            setError(failure.message || t("Nie udało się rozpocząć kolejnego podejścia."));
        } finally {
            setSubmitting(false);
        }
    };

    if (attempt.status !== "IN_PROGRESS") {
        const expired = attempt.status === "EXPIRED";
        return (
            <div className="mx-auto max-w-3xl text-center text-white">
                <div className={`mx-auto grid h-24 w-24 place-items-center rounded-full text-4xl ${
                    attempt.passed ? "bg-emerald-500/15 text-emerald-300" : "bg-violet-500/15 text-violet-300"
                }`}>
                    {attempt.passed ? <BsTrophyFill /> : <BsCheckCircleFill />}
                </div>
                <p className="mt-8 text-sm font-black uppercase tracking-[0.3em] text-violet-300">
                    {attempt.adminReset ? t("Podejście zresetowane przez administratora") : attempt.focusTerminated ? t("Sprawdzian przerwany po 3 opuszczeniach ekranu") : expired ? t("Czas minął") : t("Egzamin zakończony")}
                </p>
                <h1 className="mt-3 text-4xl font-black sm:text-6xl">{attempt.courseTitle}</h1>
                <p className="mt-7 text-7xl font-black">{Math.round(attempt.percentage)}%</p>
                <p className="mt-3 text-lg text-slate-400">
                    {attempt.correctAnswers}{t(" z ")}{attempt.totalQuestions}{t(" poprawnych odpowiedzi")}</p>
                {attempt.adminReset && <p role="status" className="mt-6 rounded-xl border border-teal-500 bg-teal-950 p-5 text-teal-100">{t("Administrator odblokował nową próbę. Wróć do listy i rozpocznij sprawdzian ponownie, jeśli jest udostępniony. Poprzedni wynik pozostaje w historii.")}</p>}
                {!attempt.adminReset && attempt.focusTerminated && <div role="alert" className="mt-6 rounded-xl border border-amber-500 bg-amber-950 p-5 text-amber-100">
                    <p>{t("To podejście nie zostało zaliczone. Zachowano wynik zapisanych odpowiedzi i historię ostrzeżeń.")}</p>
                    <p className="mt-2">{t("Ponowne podejście z nowym zestawem będzie dostępne od: {time}.", { time: new Date(attempt.blockedUntil).toLocaleString() })}</p>
                    <p className="mt-2">{t("Blokada dotyczy sprawdzianów, nie zwykłych lekcji. Po jej zakończeniu wróć do listy sprawdzianów.")}</p>
                </div>}
                {attempt.examType !== "PRACTICE" && attempt.cefrLevel && (
                    <p className={`mx-auto mt-5 max-w-xl rounded-2xl px-5 py-4 font-bold ${attempt.passed ? "bg-emerald-500/10 text-emerald-200" : "bg-amber-500/10 text-amber-200"}`}>
                        {attempt.passed
                            ? attempt.examType === "PLACEMENT"
                                ? t("Poziom {value0} został odblokowany. Możesz rozpocząć naukę od tego miejsca.", { value0: attempt.cefrLevel })
                                : attempt.cefrLevel === "C2"
                                    ? t("Egzamin C2 został zaliczony. Ukończyłeś całą ścieżkę językową.")
                                    : t("Egzamin poziomu {value0} został zaliczony. Następny poziom jest już dostępny.", { value0: attempt.cefrLevel })
                            : t("Do zaliczenia egzaminu poziomu potrzeba co najmniej 80%. Możesz spróbować ponownie z nowym zestawem pytań.")}
                    </p>
                )}
                <button
                    type="button"
                    onClick={() => navigate("/exams")}
                    className="mt-9 inline-flex items-center gap-2 rounded-2xl bg-gradient-to-r from-violet-500 to-blue-600 px-6 py-4 font-black"
                >
                    <BsArrowLeft />{t(" Wróć do egzaminów")}</button>
                {attempt.examType === "PRACTICE" && <>
                    <button type="button" onClick={startAnotherPractice} disabled={submitting}
                        className="ml-3 mt-4 rounded-2xl bg-teal-300 px-6 py-4 font-bold text-slate-950 disabled:opacity-50">
                        {t(submitting ? "Rozpoczynanie…" : "Rozpocznij kolejny trening")}
                    </button>
                    {error && <p role="alert" className="mt-4 text-red-300">{t(error)}</p>}
                </>}
                {attempt.examType === "CLASS_TEST" && <ExamMistakeReview key={attempt.id} attemptId={attempt.id} />}
            </div>
        );
    }

    return (
        <div className="mx-auto max-w-5xl space-y-7 text-white">
            <header className="sticky top-0 z-30 flex flex-col gap-4 rounded-3xl border border-white/10 bg-slate-950/90 p-5 shadow-xl backdrop-blur-xl sm:flex-row sm:items-center sm:justify-between">
                <div>
                    <p className="text-xs font-black uppercase tracking-widest text-violet-300">{t("Egzamin w toku")}</p>
                    <h1 className="mt-1 text-xl font-black sm:text-2xl">{attempt.courseTitle}</h1>
                    {attempt.examType === "CLASS_TEST" && <p className="mt-2 text-sm font-bold text-amber-200">{t("Opuszczenia ekranu: {count}/{limit}", { count: focus.count, limit: attempt.focusLimit || 3 })}</p>}
                </div>
                <div className={`flex items-center gap-3 rounded-2xl px-5 py-3 text-xl font-black ${
                    remaining < 300 ? "bg-red-500/15 text-red-300" : "bg-violet-500/15 text-violet-200"
                }`}>
                    <BsClockFill /> {formatTime(remaining)}
                </div>
            </header>

            {attempt.examType === "CLASS_TEST" && focus.count > acknowledgedWarnings && !focusBlocked && <div className="fixed inset-0 z-[10070] grid place-items-center bg-black/80 p-4">
                <section role="alertdialog" aria-modal="true" aria-labelledby="exam-focus-warning-title" aria-describedby="exam-focus-warning-body" className="w-full max-w-lg rounded-2xl border border-amber-400 bg-slate-950 p-7 text-slate-100" onKeyDown={event => { if (event.key === "Tab") event.preventDefault(); }}>
                    <h2 id="exam-focus-warning-title" className="text-2xl font-bold text-amber-200">{t("Ostrzeżenie {count}/{limit}", { count: focus.count, limit: attempt.focusLimit || 3 })}</h2>
                    <p id="exam-focus-warning-body" className="mt-4 leading-7">{t("Opuściłeś ekran sprawdzianu. Wróć do pracy tutaj — trzecie opuszczenie zakończy podejście.")}</p>
                    <p className="mt-3 text-sm text-slate-300">{t("Wykrywana jest utrata widoczności lub aktywności okna. System nie wie, jaką stronę lub aplikację otwarto; to nie jest pełna blokada urządzenia.")}</p>
                    <button type="button" autoFocus className="mt-6 rounded-xl bg-amber-300 px-5 py-3 font-bold text-slate-950" onClick={() => setAcknowledgedWarnings(focus.count)}>{t("Wracam do sprawdzianu")}</button>
                </section>
            </div>}

            {error && (
                <div className="flex items-center gap-3 rounded-2xl border border-red-500/30 bg-red-500/10 p-4 text-red-200">
                    <BsExclamationTriangle /> {error}
                </div>
            )}

            {attempt.examType === "CLASS_TEST" && <div role="status" aria-live="polite" className={`rounded-xl border p-4 text-sm ${saveState === "error" ? "border-amber-400 bg-amber-950 text-amber-100" : "border-slate-600 bg-slate-900 text-slate-200"}`}>
                <p className="mb-2 font-semibold">{t("Pozostań na ekranie sprawdzianu. Ostrzeżenia 1 i 2 pozwalają kontynuować; trzecie kończy podejście i blokuje sprawdziany na 60 minut.")}</p>
                <p>{t("Możesz zmieniać zaznaczenia do wysłania lub końca czasu. Po zakończeniu zobaczysz wynik bez klucza odpowiedzi.")}</p>
                <p className="mt-2 font-semibold">{t(saveState === "saving" ? "Zapisywanie odpowiedzi…" : saveState === "error" ? "Brak potwierdzenia zapisu. Sprawdź połączenie — ponawiam zapis." : "Odpowiedzi zapisane")}</p>
            </div>}

            {attempt.examType === "CLASS_TEST" && <div role={focus.count > 0 ? "alert" : "status"} className={`rounded-xl border p-5 ${focus.count > 0 ? "border-amber-400 bg-amber-950 text-amber-100" : "border-slate-600 bg-slate-900 text-slate-200"}`}>
                <p className="font-bold">{t("Opuszczenia ekranu: {count}/{limit}", { count: focus.count, limit: attempt.focusLimit || 3 })}</p>
                {focus.count > 0 && <p className="mt-2">{focusBlocked ? t("Trzecie opuszczenie. Kończę podejście i zapisuję blokadę na 60 minut.") : t("Opuściłeś ekran sprawdzianu. Wróć do pracy tutaj — trzecie opuszczenie zakończy podejście.")}</p>}
                <p className="mt-2 text-sm">{t("Wykrywana jest utrata widoczności lub aktywności okna. System nie wie, jaką stronę lub aplikację otwarto; to nie jest pełna blokada urządzenia.")}</p>
                {focus.failed && <p className="mt-2 font-semibold">{t("Brak potwierdzenia zapisu ostrzeżenia. Sprawdź połączenie — ponawiam zapis.")}</p>}
            </div>}

            <div className="space-y-5">
                {attempt.questions.map((question, questionIndex) => (
                    <section key={question.id} className="rounded-3xl border border-white/10 bg-white/[0.04] p-5 sm:p-7">
                        <p className="text-xs font-black uppercase tracking-widest text-slate-500">{t("Pytanie ")}{questionIndex + 1}{t(" z ")}{attempt.totalQuestions}
                        </p>
                        <h2 className="mt-3 text-lg font-black leading-8 sm:text-xl">{question.content}</h2>
                        <div className="mt-5 grid gap-3">
                            {question.answers.map((answer, answerIndex) => {
                                const checked = answers[question.id] === answer.id;
                                return (
                                    <label
                                        key={answer.id}
                                        className={`flex cursor-pointer items-start gap-4 rounded-2xl border p-4 transition ${
                                            checked
                                                ? "border-violet-400 bg-violet-500/15"
                                                : "border-white/10 bg-black/20 hover:border-white/20"
                                        }`}
                                    >
                                        <input
                                            type="radio"
                                            name={`question-${question.id}`}
                                            checked={checked}
                                            disabled={submitting || remaining <= 0 || focusBlocked}
                                            onChange={() => selectAnswer(question.id, answer.id)}
                                            className="mt-1 accent-violet-500"
                                        />
                                        <span className="leading-7 text-slate-200"><strong className="mr-2">{String.fromCharCode(65 + answerIndex)}.</strong>{answer.content}</span>
                                    </label>
                                );
                            })}
                        </div>
                    </section>
                ))}
            </div>

            <div className="sticky bottom-4 rounded-3xl border border-white/10 bg-slate-950/90 p-4 shadow-2xl backdrop-blur-xl">
                <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
                    <p className="text-sm text-slate-400">{t("Udzielono odpowiedzi: ")}<strong className="text-white">{Object.keys(answers).length}/{attempt.totalQuestions}</strong>
                    </p>
                    <button
                        type="button"
                        disabled={submitting || focusBlocked}
                        onClick={requestFinish}
                        className="rounded-2xl bg-gradient-to-r from-violet-500 to-blue-600 px-7 py-3.5 font-black disabled:opacity-60"
                    >
                        {submitting ? t("Sprawdzanie...") : attempt.examType === "CLASS_TEST" ? t("Wyślij sprawdzian") : t("Zakończ i sprawdź wynik")}
                    </button>
                </div>
            </div>
        </div>
    );
}
