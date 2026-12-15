import { Navigate, Outlet } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useLocale } from "../context/LocaleContext.jsx";
import { authFailureMessage } from "../utils/authSession.js";

export default function ProtectedRoute() {
    const { t } = useLocale();
    const { user, loading, authError, retrySession } = useAuth();

    if (loading) {
        return <div role="status" aria-live="polite" className="grid min-h-screen place-items-center bg-slate-50 p-6 text-slate-700">{t("Sprawdzanie bezpiecznej sesji…")}</div>;
    }
    if (authError) return (
        <main className="grid min-h-screen place-items-center bg-slate-50 p-6 text-slate-900">
            <section role="alert" className="w-full max-w-lg rounded-2xl border border-slate-200 bg-white p-7 shadow-sm">
                <p className="text-sm font-semibold text-teal-700">EduHub</p>
                <h1 className="mt-3 text-2xl font-bold">{t("Nie można teraz otworzyć panelu")}</h1>
                <p className="mt-4 leading-relaxed text-slate-600">{t(authFailureMessage(authError))}</p>
                {authError.requestId && <p className="mt-3 break-all text-sm text-slate-500">{t("Kod zgłoszenia: {id}", { id: authError.requestId })}</p>}
                <div className="mt-6 flex flex-wrap items-center gap-4">
                    <button type="button" onClick={retrySession} className="rounded-lg bg-teal-700 px-5 py-3 font-semibold text-white hover:bg-teal-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal-700">{t("Spróbuj ponownie")}</button>
                    <a href="/" className="rounded text-sm font-medium text-slate-700 underline underline-offset-4">{t("Wróć na stronę główną")}</a>
                </div>
            </section>
        </main>
    );
    if (!user) return <Navigate to="/login" replace />;
    return <Outlet />;
}
