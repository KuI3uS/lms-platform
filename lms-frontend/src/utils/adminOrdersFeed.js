import { withRequestDeadline } from "./authSession.js";

export const ADMIN_ORDERS_REFRESH_MS = 10_000;
export const ADMIN_ORDERS_TIMEOUT_MS = 20_000;

// One reader per mounted page. A mutation invalidates any older read before
// its request is sent, including transports that do not honor cancellation.
export function createAdminOrdersFeed({
    read, onOrders, onError, onSettled,
    isVisible = () => true,
    intervalMs = ADMIN_ORDERS_REFRESH_MS,
    timeoutMs = ADMIN_ORDERS_TIMEOUT_MS,
    schedule = setTimeout, unschedule = clearTimeout
}) {
    let active = false;
    let writing = false;
    let pending = null;
    let timer = null;
    let generation = 0;

    const clearTimer = () => {
        if (timer !== null) unschedule(timer);
        timer = null;
    };
    const cancelRead = () => {
        generation += 1;
        pending?.abort();
        pending = null;
    };

    async function refresh() {
        if (!active || writing || pending || !isVisible()) return false;
        clearTimer();
        const controller = new AbortController();
        pending = controller;
        const requestGeneration = ++generation;
        const current = () => active && !writing && pending === controller
            && generation === requestGeneration;
        try {
            const rows = await withRequestDeadline(
                signal => read({ signal, cache: "no-store", timeoutMs: 0 }),
                { signal: controller.signal, timeoutMs }
            );
            if (!Array.isArray(rows)) throw new Error("Nieprawidłowa odpowiedź listy zamówień.");
            if (!current()) return false;
            onOrders(rows);
            onError(null);
            return true;
        } catch (error) {
            if (current()) onError(error);
            return false;
        } finally {
            if (current()) {
                pending = null;
                onSettled();
                if (isVisible()) timer = schedule(() => { timer = null; void refresh(); }, intervalMs);
            }
        }
    }

    return {
        start() { active = true; return refresh(); },
        stop() { active = false; clearTimer(); cancelRead(); },
        refresh,
        visibilityChanged() {
            if (isVisible()) return refresh();
            clearTimer();
            cancelRead();
            return Promise.resolve(false);
        },
        beginMutation() {
            if (!active || writing) return false;
            writing = true;
            clearTimer();
            cancelRead();
            return true;
        },
        finishMutation() { writing = false; return refresh(); },
        isActive: () => active
    };
}
