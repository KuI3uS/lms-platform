import { useLocale } from "./context/LocaleContext";
import { useState } from "react";
import { Link } from "react-router-dom";
import { apiFetch } from "./api/api";
import { useAuth } from "./context/AuthContext";
import { authFailureMessage } from "./utils/authSession.js";
import { clearCoursePurchase, purchaseCourseId, safeLoginDestination } from "./utils/coursePurchaseIntent";

export default function Login() {
    const { t } = useLocale();
    const { completeLogin } = useAuth();
    const purchaseId = purchaseCourseId(window.location.search);
    const sessionExpired = new URLSearchParams(window.location.search)
        .get("session") === "expired";
    const [email, setEmail] = useState("");
    const [password, setPassword] = useState("");
    const [error, setError] = useState("");
    const [message, setMessage] = useState(
        sessionExpired
            ? "Sesja wygasła. Zaloguj się ponownie — wrócisz do poprzedniej strony."
            : ""
    );
    const [loading, setLoading] = useState(false);
    const [resending, setResending] = useState(false);

    const login = async (event) => {
        event?.preventDefault();
        setError("");
        setMessage("");
        setLoading(true);

        try {
            const data = await apiFetch("/auth/login", {
                method: "POST",
                body: JSON.stringify({
                    email: email.trim().toLowerCase(),
                    password
                })
            });

            completeLogin(data);
            const storedDestination = sessionStorage.getItem("eduhub:return-after-login");
            let destination = safeLoginDestination(window.location.search, storedDestination);
            const promo = new URLSearchParams(window.location.search).get("promo");
            if (/^[A-Z0-9]{5,20}$/.test(promo || "")) destination = promo==="OFERTA" ? "/30-dni-gratis" : "/30-dni-gratis?promo="+promo;
            try {
                const trial = await apiFetch("/trials/start", { method:"POST", timeoutMs:7000, skipAuthRedirect:true });
                if (trial?.courseId) destination = "/modules/"+trial.courseId;
            } catch (error) {
                if ([409,410].includes(error.status) && promo) destination = "/30-dni-gratis?ended=1";
            }

            sessionStorage.removeItem("eduhub:return-after-login");
            clearCoursePurchase();
            window.location.href = destination;
        } catch (e) {
            const connectionFailure = e.code === "REQUEST_TIMEOUT" || e.status >= 500
                || e.code === "UNEXPECTED_HTML_RESPONSE" || e instanceof TypeError;
            setError(connectionFailure ? authFailureMessage(e) : (e.message || "Nie udało się zalogować."));
        } finally {
            setLoading(false);
        }
    };

    const resendVerification = async () => {
        if (!email.trim()) {
            setError("Wpisz adres email, na który mamy wysłać link.");
            return;
        }

        setResending(true);
        setError("");
        setMessage("");
        try {
            await apiFetch("/auth/resend-verification", {
                method: "POST",
                body: JSON.stringify({ email: email.trim().toLowerCase() })
            });
            setMessage("Jeśli konto oczekuje na aktywację, wysłaliśmy nowy link potwierdzający.");
        } catch (resendError) {
            setError(resendError.message || "Nie udało się wysłać linku.");
        } finally {
            setResending(false);
        }
    };

    const accountNotActive = error.toLowerCase().includes("aktyw")
        || error.toLowerCase().includes("potwierd");

    return (
        <div className="min-h-screen flex items-center justify-center bg-gray-900">
            <form
                onSubmit={login}
                className="bg-gray-800 p-8 rounded-2xl shadow-lg w-[min(24rem,calc(100vw-2rem))]"
            >
                <h2 className="text-2xl font-bold text-white mb-6 text-center">{t("Logowanie")}</h2>

                {error && (
                    <div role="alert" className="bg-red-500/20 text-red-300 p-3 rounded-xl mb-4 text-sm">
                        {t(error)}
                    </div>
                )}
                {message && (
                    <div className="bg-emerald-500/15 text-emerald-300 p-3 rounded-xl mb-4 text-sm">
                        {t(message)}
                    </div>
                )}

                <input
                    className="w-full mb-3 p-3 rounded bg-gray-700 text-white outline-none focus:ring-2 focus:ring-blue-500"
                    placeholder={t("Email")}
                    type="email"
                    autoComplete="email"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    required
                />

                <input
                    className="w-full mb-4 p-3 rounded bg-gray-700 text-white outline-none focus:ring-2 focus:ring-blue-500"
                    placeholder={t("Hasło")}
                    type="password"
                    autoComplete="current-password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    required
                />

                <button
                    type="submit"
                    disabled={loading}
                    className="w-full bg-blue-600 hover:bg-blue-700 transition p-3 rounded text-white font-semibold disabled:opacity-50"
                >
                    {loading ? t("Logowanie...") : t("Zaloguj się")}
                </button>

                {accountNotActive && (
                    <button
                        type="button"
                        onClick={resendVerification}
                        disabled={resending}
                        className="mt-3 w-full rounded-xl border border-cyan-500/30 bg-cyan-500/10 p-3 font-semibold text-cyan-300 disabled:opacity-50"
                    >
                        {resending ? t("Wysyłanie...") : t("Wyślij ponownie link aktywacyjny")}
                    </button>
                )}

                <p className="text-sm text-gray-400 mt-3 text-center">{t("Nie masz konta?")}{" "}
                    <Link to={purchaseId ? `/register?course=${purchaseId}` : "/register"} className="text-blue-400">{t("Zarejestruj się")}</Link>
                </p>
                <p className="text-sm text-gray-400 mt-3 text-center">{t("Nie pamiętasz hasła?")}{" "}
                    <Link to="/forgot-password" className="text-blue-400 hover:text-blue-300">{t("Zresetuj hasło")}</Link>
                </p>
            </form>
        </div>
    );
}
