import { useLocale } from "../context/LocaleContext";
import CourseLanguageNotice from "../components/CourseLanguageNotice";
import { useEffect, useMemo, useState } from "react";
import { useNavigate, useParams } from "react-router-dom";
import { QRCodeSVG } from "qrcode.react";
import {
    BsArrowLeft,
    BsCheckCircleFill,
    BsClipboardCheck,
    BsCreditCard,
    BsGem,
    BsHourglassSplit,
    BsLockFill,
    BsShieldCheck
} from "react-icons/bs";
import { apiFetch } from "../api/api";
import { fetchLearningStats } from "../api/learningStats";
import { getCourseCover } from "../utils/courseCover";
import { resolveCoursePaymentUrl } from "../utils/paymentLinks";
import { usesStripeCheckout } from "../utils/stripeCheckout";

function formatPrice(value, dateLocale) {
    return new Intl.NumberFormat(dateLocale, {
        style: "currency",
        currency: "PLN"
    }).format(Number(value || 0));
}

export default function CourseCheckoutPage() {
    const { t, dateLocale } = useLocale();
    const { courseId } = useParams();
    const navigate = useNavigate();
    const [course, setCourse] = useState(null);
    const [order, setOrder] = useState(null);
    const [learningStats, setLearningStats] = useState(null);
    const [purchaseType, setPurchaseType] = useState("ONE_TIME");
    const [selectedDiscountPercent, setSelectedDiscountPercent] = useState(0);
    const [loading, setLoading] = useState(true);
    const [busy, setBusy] = useState(false);
    const [copied, setCopied] = useState(false);
    const [error, setError] = useState("");
    const [syncError, setSyncError] = useState(false);
    const stripeCheckout = usesStripeCheckout(course, order);
    const pendingOrderId = order?.id;
    const pendingOrderStatus = order?.status;

    const title = useMemo(
        () => course?.title || course?.name || t("Kurs EduHub"),
        [course, t]
    );
    const paymentUrl = useMemo(
        () => resolveCoursePaymentUrl(course, order),
        [course, order]
    );
    const selectedPrice = purchaseType === "SUBSCRIPTION"
        ? Number(course?.monthlyPrice || 0)
        : Number(course?.price || 0);
    const voucherOptions = useMemo(() => [
        { percent: 5, count: Number(learningStats?.voucher5Count || 0) },
        { percent: 10, count: Number(learningStats?.voucher10Count || 0) },
        { percent: 20, count: Number(learningStats?.voucher20Count || 0) }
    ], [learningStats]);
    const previewDiscount = selectedPrice * selectedDiscountPercent / 100;
    const amountDue = order?.amount ?? Math.max(
        0,
        selectedPrice - previewDiscount
    );

    useEffect(() => {
        let active = true;

        Promise.all([
            apiFetch(`/courses/${courseId}`),
            apiFetch("/course-orders/my"),
            fetchLearningStats()
        ])
            .then(([courseData, orders, statsData]) => {
                if (!active) return;
                const pendingOrder = (orders || []).find(
                    (item) => String(item.courseId) === String(courseId)
                        && item.status === "PENDING"
                ) || null;
                const initialPurchaseType = pendingOrder?.purchaseType
                    || (courseData.billingMode === "SUBSCRIPTION"
                        || (new URLSearchParams(window.location.search).get("plan")==="subscription"
                            && ["FLEXIBLE","MONTHLY_OPTIONS"].includes(courseData.billingMode))
                        ? "SUBSCRIPTION"
                        : courseData.billingMode === "MONTHLY_OPTIONS"
                            ? "THIRTY_DAYS"
                            : "ONE_TIME");
                setCourse(courseData);
                setOrder(pendingOrder);
                setPurchaseType(initialPurchaseType);
                setSelectedDiscountPercent(Number(pendingOrder?.discountPercent || 0));
                setLearningStats(statsData);
            })
            .catch((loadError) => {
                if (active) setError(loadError.message || "Nie udało się pobrać zamówienia.");
            })
            .finally(() => {
                if (active) setLoading(false);
            });

        return () => {
            active = false;
        };
    }, [courseId]);

    useEffect(() => {
        if (!pendingOrderId || pendingOrderStatus !== "PENDING") return undefined;
        let active = true;
        let pending = false;
        const controller = new AbortController();
        const refresh = async () => {
            if (pending || document.visibilityState === "hidden") return;
            pending = true;
            try {
                const result = await apiFetch(stripeCheckout ? `/payments/stripe/sync/${pendingOrderId}` : "/course-orders/my", {
                    method: stripeCheckout ? "POST" : "GET", signal: controller.signal, timeoutMs: 15000
                });
                const current = stripeCheckout ? result : (result || []).find(item => item.id === pendingOrderId);
                if (!active || !current) return;
                setOrder(current);
                setSyncError(false);
                if (current.status === "PAID") setCourse(value => value ? { ...value, canAccess: true } : value);
            } catch {
                if (active && !controller.signal.aborted) setSyncError(true);
            } finally { pending = false; }
        };
        refresh();
        const timer = window.setInterval(refresh, 10000);
        document.addEventListener("visibilitychange", refresh);
        return () => { active = false; controller.abort(); window.clearInterval(timer); document.removeEventListener("visibilitychange", refresh); };
    }, [pendingOrderId, pendingOrderStatus, stripeCheckout]);

    const createOrder = async () => {
        try {
            setBusy(true);
            setError("");
            const created = await apiFetch(`/course-orders/course/${courseId}`, {
                method: "POST",
                body: JSON.stringify({
                    discountPercent: selectedDiscountPercent,
                    purchaseType
                })
            });
            setOrder(created);

            if (created.status === "PAID") {
                navigate(`/modules/${courseId}`, { replace: true });
                return;
            }
            if (usesStripeCheckout(course, created)) {
                await openStripeCheckout(created.id);
            }
        } catch (purchaseError) {
            setError(purchaseError.message || "Nie udało się utworzyć zamówienia.");
        } finally {
            setBusy(false);
        }
    };

    const openStripeCheckout = async (orderId) => {
        const checkout = await apiFetch(`/payments/stripe/checkout/${orderId}`, { method: "POST" });
        if (!checkout?.url) throw new Error("Nie udało się utworzyć bezpiecznej płatności.");
        window.location.assign(checkout.url);
    };

    const copyPaymentLink = async () => {
        if (!paymentUrl) return;
        try {
            await navigator.clipboard.writeText(paymentUrl);
            setCopied(true);
            window.setTimeout(() => setCopied(false), 2000);
        } catch {
            setError("Nie udało się skopiować linku. Otwórz płatność i skopiuj adres z przeglądarki.");
        }
    };

    if (loading) {
        return (
            <div className="flex min-h-[55vh] items-center justify-center">
                <div className="h-12 w-12 animate-spin rounded-full border-4 border-cyan-400 border-t-transparent" />
            </div>
        );
    }

    return (
        <div className="mx-auto max-w-6xl space-y-7 text-white">
            <CourseLanguageNotice course={course} />
            {!course?.canAccess && course?.billingMode !== "FREE" && <button type="button" onClick={() => navigate("/access-code")} className="rounded-xl border border-cyan-400/30 bg-cyan-400/5 px-4 py-2 text-sm font-bold text-cyan-200">{t("Mam kod promocyjny lub kod dostępu")}</button>}
            <button
                type="button"
                onClick={() => navigate("/courses")}
                className="inline-flex items-center gap-2 rounded-xl px-3 py-2 font-bold text-slate-400 transition hover:bg-white/5 hover:text-white"
            >
                <BsArrowLeft />{" "}{t("Wróć do katalogu")}</button>

            {error && (
                <div className="rounded-2xl border border-red-500/30 bg-red-500/10 p-4 text-red-200">
                    {t(error)}
                </div>
            )}

            <div className="grid gap-7 lg:grid-cols-[minmax(0,1fr)_380px]">
                <section className="overflow-hidden rounded-[34px] border border-white/10 bg-white/[0.04]">
                    <div className="relative">
                        <img
                            src={getCourseCover(course || {})}
                            alt={t("Okładka kursu {value1}", { value1: title })}
                            className="aspect-[16/7] w-full object-cover"
                        />
                        <div className="absolute inset-0 bg-gradient-to-t from-slate-950 via-slate-950/25 to-transparent" />
                        <div className="absolute bottom-0 left-0 p-7 sm:p-10">
                            <p className="text-xs font-black uppercase tracking-[0.3em] text-cyan-300">{t("EduHub • bezpieczny dostęp")}</p>
                            <h1 className="mt-3 text-3xl font-black sm:text-5xl">{title}</h1>
                        </div>
                    </div>

                    <div className="grid gap-4 p-6 sm:grid-cols-3 sm:p-8">
                        <Info
                            icon={<BsLockFill />}
                            title={purchaseType === "SUBSCRIPTION" ? t("Abonament miesięczny") : purchaseType === "THIRTY_DAYS" ? t("Dostęp na 30 dni") : t("Dostęp na stałe")}
                            text={purchaseType === "SUBSCRIPTION" ? t("Odnawia się automatycznie co miesiąc.") : purchaseType === "THIRTY_DAYS" ? t("Jedna płatność bez automatycznego odnowienia.") : t("Kurs zostaje w Twojej bibliotece.")}
                        />
                        <Info icon={<BsShieldCheck />} title={t("Bezpieczna aktywacja")} text={t("Dostęp zostanie aktywowany po potwierdzeniu wpłaty.")} />
                        <Info icon={<BsCheckCircleFill />} title={t("Pełna zawartość")} text={t("Lekcje, egzaminy i certyfikat.")} />
                    </div>
                </section>

                <aside className="h-fit rounded-[30px] border border-cyan-500/20 bg-slate-900/80 p-6 shadow-2xl shadow-cyan-950/20 sm:p-7">
                    {["FLEXIBLE", "MONTHLY_OPTIONS"].includes(course?.billingMode) && !order && !course?.canAccess && (
                        <div className="mb-6">
                            <p className="text-xs font-black uppercase tracking-[0.18em] text-slate-500">{t("Wybierz dostęp")}</p>
                            <div className="mt-3 grid grid-cols-2 gap-2">
                                <button type="button" onClick={() => { setPurchaseType(course.billingMode === "MONTHLY_OPTIONS" ? "THIRTY_DAYS" : "ONE_TIME"); setSelectedDiscountPercent(0); }} className={`rounded-xl border p-3 text-left transition ${["ONE_TIME", "THIRTY_DAYS"].includes(purchaseType) ? "border-cyan-300 bg-cyan-300/10" : "border-white/10 bg-black/20"}`}>
                                    <span className="block text-sm font-black">{course.billingMode === "MONTHLY_OPTIONS" ? t("30 dni bez odnowienia") : t("Na stałe")}</span>
                                    <span className="mt-1 block text-xs text-slate-500">{formatPrice(course.price, dateLocale)}</span>
                                </button>
                                <button type="button" onClick={() => { setPurchaseType("SUBSCRIPTION"); setSelectedDiscountPercent(0); }} className={`rounded-xl border p-3 text-left transition ${purchaseType === "SUBSCRIPTION" ? "border-violet-300 bg-violet-300/10" : "border-white/10 bg-black/20"}`}>
                                    <span className="block text-sm font-black">{t("Abonament miesięczny")}</span>
                                    <span className="mt-1 block text-xs text-slate-500">{formatPrice(course.monthlyPrice, dateLocale)}{" "}{t("/ mies.")}</span>
                                </button>
                            </div>
                        </div>
                    )}
                    <p className="text-sm font-bold text-slate-400">{t("Do zapłaty")}</p>
                    <p className="mt-2 text-4xl font-black text-white">{formatPrice(amountDue, dateLocale)}</p>
                    {purchaseType === "SUBSCRIPTION" && <p className="mt-1 text-xs font-bold text-violet-300">{t("odnawiane automatycznie co miesiąc")}</p>}
                    {purchaseType === "THIRTY_DAYS" && <p className="mt-1 text-xs font-bold text-cyan-300">{t("jedna płatność, bez odnowienia")}</p>}
                    {purchaseType !== "SUBSCRIPTION" && Number(order?.discountAmount || previewDiscount) > 0 && (
                        <div className="mt-3 flex items-center justify-between rounded-xl bg-emerald-500/10 px-3 py-2 text-sm">
                            <span className="text-slate-400">{t("Cena przed nagrodą:")}{" "}{formatPrice(order?.originalAmount ?? selectedPrice, dateLocale)}
                            </span>
                            <strong className="text-emerald-300">
                                −{formatPrice(order?.discountAmount ?? previewDiscount, dateLocale)}
                            </strong>
                        </div>
                    )}

                    {course?.canAccess || order?.status === "PAID" ? (
                        <div className="mt-7">
                            <div className="rounded-2xl border border-emerald-500/30 bg-emerald-500/10 p-4 text-emerald-200">
                                <div className="flex items-center gap-3 font-black">
                                    <BsCheckCircleFill />{" "}{t("Dostęp aktywny")}</div>
                                <p className="mt-2 text-sm text-emerald-100/70">{t("Kurs znajduje się już w Twojej bibliotece.")}</p>
                            </div>
                            <button
                                type="button"
                                onClick={() => navigate(`/modules/${courseId}`)}
                                className="mt-4 w-full rounded-2xl bg-gradient-to-r from-cyan-500 to-blue-600 px-5 py-4 font-black"
                            >{t("Przejdź do kursu")}</button>
                        </div>
                    ) : order?.status === "PENDING" ? (
                        <div className="mt-7 space-y-4">
                            <div className="rounded-2xl border border-amber-500/30 bg-amber-500/10 p-4 text-amber-100">
                                <div className="flex items-center gap-3 font-black">
                                    <BsHourglassSplit />{" "}{t("Oczekuje na potwierdzenie")}</div>
                                <p className="mt-2 text-sm text-amber-100/70">{stripeCheckout ? t("Po potwierdzeniu wpłaty przez Stripe zamówienie zostanie opłacone, a kurs odblokuje się automatycznie. Status sprawdzamy co 10 sekund.") : <>{t("Po płatności administrator potwierdzi zamówienie, a")}{" "}{purchaseType === "SUBSCRIPTION" ? t("miesięczny ") : ""}{t("dostęp włączy się automatycznie.")}</>}</p>
                                {stripeCheckout && syncError && <p role="status" className="mt-2 text-sm text-amber-100">{t("Nie udało się teraz sprawdzić wpłaty. Ponowimy sprawdzenie automatycznie. Jeśli już zapłacono, poczekaj na potwierdzenie.")}</p>}
                            </div>
                            <div className="rounded-2xl bg-black/25 p-4">
                                <p className="text-xs uppercase tracking-wider text-slate-500">{t("Numer zamówienia")}</p>
                                <p className="mt-1 break-all font-mono font-bold text-cyan-300">{order.reference}</p>
                            </div>
                            {stripeCheckout ? (
                                <button type="button" disabled={busy} onClick={async () => { try { setBusy(true); setError(""); await openStripeCheckout(order.id); } catch (paymentError) { setError(paymentError.message); } finally { setBusy(false); } }} className="flex w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-violet-500 to-blue-600 px-5 py-4 font-black disabled:opacity-60">
                                    <BsCreditCard />{" "}{t("Wznów bezpieczną płatność")}</button>
                            ) : paymentUrl ? (
                                <>
                                    <div className="rounded-3xl border border-white/10 bg-white p-4">
                                        <QRCodeSVG
                                            value={paymentUrl}
                                            size={224}
                                            level="H"
                                            marginSize={2}
                                            title={t("Płatność za kurs {value1}", { value1: title })}
                                            className="mx-auto h-auto w-full max-w-56"
                                        />
                                    </div>
                                    <p className="text-center text-sm leading-6 text-slate-400">{t("Zeskanuj kod aparatem telefonu albo otwórz płatność w nowej karcie.")}</p>
                                    <a
                                        href={paymentUrl}
                                        target="_blank"
                                        rel="noopener noreferrer"
                                        className="flex w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-violet-500 to-blue-600 px-5 py-4 font-black"
                                    >
                                        <BsCreditCard />{" "}{t("Otwórz płatność Revolut")}</a>
                                    <button
                                        type="button"
                                        onClick={copyPaymentLink}
                                        className="flex w-full items-center justify-center gap-2 rounded-2xl border border-white/10 bg-white/5 px-5 py-3 font-bold text-slate-300 transition hover:border-cyan-400/40 hover:text-white"
                                    >
                                        <BsClipboardCheck />
                                        {copied ? t("Link skopiowany") : t("Skopiuj link do płatności")}
                                    </button>
                                </>
                            ) : (
                                Number(order.discountAmount || 0) > 0 ? (
                                    <p className="rounded-2xl border border-amber-500/20 bg-amber-500/10 p-4 text-sm leading-6 text-amber-100">{t("Zniżka została zarezerwowana. Stały link Revolut ma zapisaną pełną cenę, dlatego nie otwieramy go, aby nie pobrać za dużo. Administrator potwierdzi płatność obniżonej kwoty:")}{" "}{formatPrice(order.amount, dateLocale)}.
                                    </p>
                                ) : (
                                    <p className="rounded-2xl border border-red-500/20 bg-red-500/10 p-4 text-sm text-red-200">{t("Administrator nie skonfigurował jeszcze linku do płatności dla tego kursu.")}</p>
                                )
                            )}
                        </div>
                    ) : (
                        <div className="mt-7 space-y-4">
                            {purchaseType !== "SUBSCRIPTION" && <div className="rounded-2xl border border-cyan-400/15 bg-cyan-400/[0.055] p-4">
                                <div className="flex items-center justify-between gap-3">
                                    <div className="flex items-center gap-2 font-black text-cyan-100">
                                        <BsGem className="text-cyan-300" />{" "}{t("Kupon za klejnoty")}</div>
                                    <span className="text-xs font-bold text-slate-500">{t("wybierz jeden")}</span>
                                </div>
                                <div className="mt-3 grid grid-cols-4 gap-2">
                                    <button
                                        type="button"
                                        onClick={() => setSelectedDiscountPercent(0)}
                                        className={`rounded-xl border px-2 py-3 text-xs font-black transition ${selectedDiscountPercent === 0 ? "border-white/30 bg-white/10 text-white" : "border-white/[0.07] text-slate-500"}`}
                                    >{t("Bez kuponu")}</button>
                                    {voucherOptions.map((voucher) => (
                                        <button
                                            key={voucher.percent}
                                            type="button"
                                            disabled={voucher.count <= 0}
                                            onClick={() => setSelectedDiscountPercent(voucher.percent)}
                                            className={`rounded-xl border px-2 py-3 text-xs font-black transition ${selectedDiscountPercent === voucher.percent ? "border-cyan-300 bg-cyan-300/15 text-cyan-100" : "border-white/[0.07] text-slate-400"} disabled:cursor-not-allowed disabled:opacity-35`}
                                        >
                                            −{voucher.percent}%
                                            <span className="mt-1 block text-[10px] font-bold opacity-70">{t("masz")}{" "}{voucher.count}</span>
                                        </button>
                                    ))}
                                </div>
                                <p className="mt-3 text-xs leading-5 text-slate-500">{t("Kupon zostanie pobrany po utworzeniu zamówienia. Platforma zawsze chroni minimum 25% ceny bazowej.")}</p>
                            </div>}
                            <button
                                type="button"
                                disabled={busy}
                                onClick={createOrder}
                                className="flex w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-violet-500 to-blue-600 px-5 py-4 font-black shadow-lg shadow-blue-600/20 transition hover:brightness-110 disabled:opacity-60"
                            >
                                {busy
                                    ? <span className="h-5 w-5 animate-spin rounded-full border-2 border-white border-t-transparent" />
                                    : <BsCreditCard />}
                                {busy ? t("Tworzenie płatności...") : purchaseType === "SUBSCRIPTION" ? t("Włącz abonament") : purchaseType === "THIRTY_DAYS" ? t("Kup dostęp na 30 dni") : t("Kup kurs na stałe")}
                            </button>
                        </div>
                    )}

                    <p className="mt-5 text-xs leading-5 text-slate-500">{t("Dostęp nie jest aktywowany przez sam frontend. Status płatności i uprawnienie do kursu są przechowywane w backendzie.")}</p>
                </aside>
            </div>
        </div>
    );
}

function Info({ icon, title, text }) {
    return (
        <div className="rounded-2xl border border-white/5 bg-black/20 p-4">
            <div className="text-xl text-cyan-300">{icon}</div>
            <p className="mt-3 font-black">{title}</p>
            <p className="mt-1 text-sm leading-6 text-slate-500">{text}</p>
        </div>
    );
}
