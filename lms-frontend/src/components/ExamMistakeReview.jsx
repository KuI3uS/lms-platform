import { useEffect, useState } from "react";
import { apiFetch } from "../api/api";
import { useLocale } from "../context/LocaleContext";

export default function ExamMistakeReview({ attemptId }) {
    const { t } = useLocale();
    const [review, setReview] = useState(null);
    const [error, setError] = useState("");
    const [revision, setRevision] = useState(0);
    useEffect(() => {
        let active = true;
        apiFetch(`/exams/${attemptId}/review`).then(data => { if (active) { setReview(data); setError(""); } })
            .catch(failure => { if (active) setError(failure.message); });
        return () => { active = false; };
    }, [attemptId, revision]);
    return <section aria-label={t("Twoje błędy i poprawne odpowiedzi")} className="mt-8 space-y-4 rounded-2xl border border-slate-600 bg-slate-950 p-5 text-left text-slate-100">
        <h2 className="text-xl font-bold">{t("Twoje błędy i poprawne odpowiedzi")}</h2>
        {error && <p role="alert" className="text-amber-200">{t("Nie udało się wczytać omówienia. Możesz ponowić odczyt — nie zmieni to wyniku.")}</p>}
        {review && !review.published && <p className="text-sm leading-6 text-slate-300">{t("Administrator nie opublikował jeszcze podglądu błędów. Poprawne odpowiedzi nie są teraz udostępniane.")}</p>}
        <button type="button" onClick={() => setRevision(value => value + 1)} className="rounded-lg border border-slate-400 px-4 py-2 text-sm">{t("Odśwież omówienie")}</button>
        {review?.published && <>
            <p>{t("Poprawne: {correct}/{total} · Bez odpowiedzi: {unanswered}", { correct: review.correctAnswers, total: review.totalQuestions, unanswered: review.unanswered })}</p>
            {review.mistakes.length === 0 && <p className="text-teal-200">{t("Wszystkie odpowiedzi były poprawne.")}</p>}
            {review.mistakes.map(item => <article key={item.position} className="space-y-3 rounded-xl border border-slate-600 bg-slate-900 p-4">
                <h3 className="font-semibold">{t("Pytanie {count}", { count: item.position })}: {item.question}</h3>
                <p className="rounded-lg bg-red-950 p-3 text-red-100">{t("Twoja odpowiedź")}: {item.unanswered ? t("Brak odpowiedzi") : item.selectedAnswer}</p>
                <p className="rounded-lg bg-teal-950 p-3 text-teal-100">{t("Poprawna odpowiedź")}: {item.correctAnswers.join(" / ")}</p>
            </article>)}
            <p className="text-sm text-slate-300">{t("To podgląd zakończonej próby — odpowiedzi i punktów nie można tutaj zmienić.")}</p>
        </>}
    </section>;
}
