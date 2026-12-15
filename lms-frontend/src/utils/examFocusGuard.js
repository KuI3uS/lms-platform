import { pollExamData } from "./examPolling.js";

/** Browser activity signals are advisory, not a way to identify another app or URL. */
export function createExamFocusGuard({ doc, win, storage, attemptId, initialCount = 0, limit = 3,
    send, read, onUpdate, onClosed, onUnavailable, uuid = () => win.crypto.randomUUID() }) {
    const key = `eduhub-exam-focus:${attemptId}`;
    let queue = [];
    try {
        const saved = JSON.parse(storage.getItem(key) || "[]");
        if (Array.isArray(saved)) queue = saved.filter(item => /^[0-9a-f-]{36}$/i.test(item?.eventId)
            && ["BLUR", "HIDDEN", "PAGEHIDE"].includes(item.reason)).slice(0, limit);
    } catch { /* Restricted storage must not break an examination. */ }
    let count = initialCount;
    let disposed = false;
    let sending = false;
    let closed = false;
    let away = false;
    let armed = doc.visibilityState !== "hidden" && doc.hasFocus();
    let blurTimer;
    let retryTimer;
    const persist = () => { try { queue.length ? storage.setItem(key, JSON.stringify(queue)) : storage.removeItem(key); } catch { /* Best effort only. */ } };
    const update = failed => { if (!disposed) onUpdate({ count: Math.min(limit, count + queue.length), pending: queue.length > 0, failed }); };
    const flush = async () => {
        if (sending || closed || disposed || !queue.length) return;
        sending = true;
        try {
            while (queue.length && !disposed && !closed) {
                const event = queue[0];
                const result = await send(event);
                if (disposed) return;
                queue = queue.filter(item => item.eventId !== event.eventId);
                count = Math.max(count, result.tabSwitchCount || 0);
                if (result.status !== "IN_PROGRESS") { closed = true; queue = []; }
                persist(); update(false);
                if (closed && !disposed) onClosed(result);
            }
        } catch (error) {
            if (!disposed && onUnavailable?.(error)) { closed = true; return; }
            update(true);
            if (!disposed) retryTimer = win.setTimeout(() => { retryTimer = undefined; flush(); }, 3000);
        } finally { sending = false; }
    };
    const leave = reason => {
        win.clearTimeout(blurTimer);
        if (!armed || away || closed || disposed) return;
        away = true;
        if (count + queue.length >= limit) return;
        queue.push({ eventId: uuid(), reason }); persist(); update(false); flush();
    };
    const returnToExam = () => {
        win.clearTimeout(blurTimer);
        if (doc.visibilityState !== "hidden" && doc.hasFocus()) { armed = true; away = false; }
        flush();
    };
    const visibility = () => doc.visibilityState === "hidden" ? leave("HIDDEN") : returnToExam();
    const blur = () => {
        win.clearTimeout(blurTimer);
        // Avoid counting very brief focus transfers. Blur + visibilitychange is one departure.
        blurTimer = win.setTimeout(() => { if (!doc.hasFocus()) leave("BLUR"); }, 1000);
    };
    const pagehide = () => leave("PAGEHIDE");
    const stopPolling = read && pollExamData({
        doc, win, immediate: false,
        read: options => closed || sending || queue.length ? null : read(options),
        receive: result => {
            if (!result || closed) return;
            count = Math.max(count, result.tabSwitchCount || 0);
            if (result.status !== "IN_PROGRESS") { closed = true; queue = []; persist(); onClosed(result); }
            update(false);
        },
        failed: error => { if (onUnavailable?.(error)) closed = true; }
    });
    doc.addEventListener("visibilitychange", visibility);
    win.addEventListener("blur", blur);
    win.addEventListener("focus", returnToExam);
    win.addEventListener("online", returnToExam);
    win.addEventListener("pagehide", pagehide);
    update(false); flush();
    return () => {
        disposed = true; win.clearTimeout(blurTimer); win.clearTimeout(retryTimer);
        stopPolling?.();
        doc.removeEventListener("visibilitychange", visibility);
        win.removeEventListener("blur", blur);
        win.removeEventListener("focus", returnToExam);
        win.removeEventListener("online", returnToExam);
        win.removeEventListener("pagehide", pagehide);
    };
}
