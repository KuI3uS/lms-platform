import { useLocale } from "../context/LocaleContext.jsx";
import { useEffect, useRef, useState } from "react";
import {
    BsCheckCircleFill,
    BsClockHistory,
    BsCreditCard,
    BsXCircle
} from "react-icons/bs";
import { apiFetch } from "../api/api";
import { ADMIN_ORDERS_TIMEOUT_MS, createAdminOrdersFeed } from "../utils/adminOrdersFeed.js";

function formatPrice(value, locale) {
    return new Intl.NumberFormat(locale, {
        style: "currency",
        currency: "PLN"
    }).format(Number(value || 0));
}

export default function AdminCourseOrdersPage() {
    const { t, dateLocale } = useLocale();
    const [orders, setOrders] = useState([]);
    const [loading, setLoading] = useState(true);
    const [busyId, setBusyId] = useState(null);
    const [error, setError] = useState("");
    const [refreshError, setRefreshError] = useState("");
    const [notice, setNotice] = useState("");
    const feedRef = useRef(null);

    useEffect(() => {
        const feed = createAdminOrdersFeed({
            read: options => apiFetch("/course-orders/admin", options),
            onOrders: setOrders,
            onError: failure => setRefreshError(failure
                ? "Nie udało się odświeżyć zamówień. Wyświetlane dane mogą być nieaktualne. Ponowimy próbę automatycznie."
                : ""),
            onSettled: () => setLoading(false),
            isVisible: () => document.visibilityState !== "hidden"
        });
        feedRef.current = feed;
        const resume = () => { void feed.visibilityChanged(); };
        const focus = () => { void feed.refresh(); };
        void feed.start();
        document.addEventListener("visibilitychange", resume);
        window.addEventListener("focus", focus);
        return () => {
            feed.stop();
            document.removeEventListener("visibilitychange", resume);
            window.removeEventListener("focus", focus);
            if (feedRef.current === feed) feedRef.current = null;
        };
    }, []);

    const update = async (orderId, action) => {
        const feed = feedRef.current;
        if (!feed?.beginMutation()) return;
        try {
            setBusyId(orderId);
            setError("");
            setNotice("");
            const updated = await apiFetch(action === "stripe" ? `/payments/stripe/sync/${orderId}` : `/course-orders/${orderId}/${action}`, {
                method: action === "stripe" ? "POST" : "PUT", timeoutMs: ADMIN_ORDERS_TIMEOUT_MS
            });
            if (!feed.isActive()) return;
            setOrders((current) => current.map(
                (order) => order.id === orderId ? updated : order
            ));
            if (action === "stripe") setNotice(updated.status === "PAID"
                ? "Stripe potwierdził wpłatę. Dostęp do kursu jest aktywny."
                : "Zamówienie nadal oczekuje na potwierdzenie płatności.");
        } catch (updateError) {
            if (feed.isActive()) setError(updateError.code === "REQUEST_TIMEOUT"
                ? "Nie otrzymano potwierdzenia zmiany na czas. Sprawdź aktualny status przed ponowieniem."
                : updateError.message || "Nie udało się zmienić zamówienia.");
        } finally {
            if (feed.isActive()) setBusyId(null);
            void feed.finishMutation();
        }
    };

    return (
        <div className="space-y-8 text-white">
            <section className="rounded-[36px] border border-blue-500/20 bg-gradient-to-br from-slate-950 via-blue-950 to-violet-950 p-7 sm:p-10">
                <p className="text-xs font-black uppercase tracking-[0.3em] text-blue-300">{t("Administracja")}</p>
                <h1 className="mt-3 text-4xl font-black sm:text-5xl">{t("Zamówienia kursów")}</h1>
                <p className="mt-4 max-w-3xl text-slate-300">{t("Potwierdzenie płatności automatycznie tworzy aktywny dostęp do kursu i wysyła powiadomienie uczniowi.")}</p>
                <p className="mt-3 text-sm text-slate-400">{t("Zamówienia odświeżają się automatycznie co 10 sekund oraz po powrocie do tego okna.")}</p>
            </section>

            {error && (
                <div className="rounded-2xl border border-red-500/30 bg-red-500/10 p-4 text-red-200">
                    {t(error)}
                </div>
            )}
            {refreshError && (
                <div role="status" className="rounded-2xl border border-amber-500/30 bg-amber-500/10 p-4 text-amber-100">
                    {t(refreshError)}
                </div>
            )}
            {notice && <p role="status" className="rounded-2xl border border-cyan-500/30 bg-cyan-500/10 p-4 text-cyan-100">{t(notice)}</p>}

            {loading ? (
                <div className="flex min-h-64 items-center justify-center">
                    <div className="h-12 w-12 animate-spin rounded-full border-4 border-blue-400 border-t-transparent" />
                </div>
            ) : orders.length === 0 ? (
                <div className="rounded-3xl border border-dashed border-white/15 p-10 text-center text-slate-500">{t("Brak zamówień kursów.")}</div>
            ) : (
                <div className="space-y-4">
                    {orders.map((order) => (
                        <article key={order.id} className="rounded-3xl border border-white/10 bg-white/[0.04] p-5 sm:p-6">
                            <div className="flex flex-col gap-5 xl:flex-row xl:items-center">
                                <div className={`grid h-12 w-12 shrink-0 place-items-center rounded-2xl ${
                                    order.status === "PAID"
                                        ? "bg-emerald-500/15 text-emerald-300"
                                        : order.status === "CANCELLED"
                                            ? "bg-red-500/15 text-red-300"
                                            : "bg-amber-500/15 text-amber-300"
                                }`}>
                                    {order.status === "PAID"
                                        ? <BsCheckCircleFill />
                                        : order.status === "CANCELLED"
                                            ? <BsXCircle />
                                            : <BsClockHistory />}
                                </div>

                                <div className="min-w-0 flex-1">
                                    <h2 className="truncate text-xl font-black">{order.courseTitle}</h2>
                                    <p className="mt-1 break-all text-sm text-slate-400">{order.userEmail}</p>
                                    <p className="mt-2 font-mono text-xs text-cyan-300">{order.reference}</p>
                                    <p className="mt-2 text-xs font-bold text-violet-300">
                                        {order.purchaseType === "SUBSCRIPTION" ? t("Abonament miesięczny") : t("Zakup jednorazowy")}
                                        {order.accessUntil && t(" · dostęp do {value0}", { value0: new Date(order.accessUntil).toLocaleDateString(dateLocale) })}
                                    </p>
                                </div>

                                <div className="grid grid-cols-2 gap-4 sm:flex sm:items-center">
                                    <div>
                                        <p className="text-xs uppercase tracking-wider text-slate-600">{t("Kwota")}</p>
                                        <p className="mt-1 font-black">{formatPrice(order.amount, dateLocale)}</p>
                                        {Number(order.discountAmount || 0) > 0 && (
                                            <p className="mt-1 text-xs font-bold text-emerald-300">{t("Zniżka: −")}{formatPrice(order.discountAmount, dateLocale)}
                                            </p>
                                        )}
                                    </div>
                                    <div>
                                        <p className="text-xs uppercase tracking-wider text-slate-600">{t("Status")}</p>
                                        <p className="mt-1 font-black">{order.status}</p>
                                    </div>
                                </div>

                                {order.status === "PENDING" && (
                                    <div className="flex gap-2">
                                        <button
                                            type="button"
                                            disabled={busyId !== null}
                                            onClick={() => update(order.id, order.paymentProvider === "STRIPE" ? "stripe" : "confirm")}
                                            className="flex items-center gap-2 rounded-xl bg-emerald-500 px-4 py-2.5 font-black text-emerald-950 disabled:opacity-50"
                                        >
                                            <BsCreditCard />{order.paymentProvider === "STRIPE" ? t("Sprawdź w Stripe") : t(" Potwierdź")}</button>
                                        <button
                                            type="button"
                                            disabled={busyId !== null}
                                            onClick={() => update(order.id, "cancel")}
                                            className="rounded-xl border border-red-500/30 bg-red-500/10 px-4 py-2.5 font-black text-red-200 disabled:opacity-50"
                                        >{t("Anuluj")}</button>
                                    </div>
                                )}
                            </div>
                        </article>
                    ))}
                </div>
            )}
        </div>
    );
}
