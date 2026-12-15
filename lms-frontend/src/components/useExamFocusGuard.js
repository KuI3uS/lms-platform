import { useEffect, useState } from "react";
import { apiFetch } from "../api/api";
import { createExamFocusGuard } from "../utils/examFocusGuard.js";

export function useExamFocusGuard({ attemptId, enabled, initialCount, limit, onClosed, onUnavailable }) {
    const [state, setState] = useState({ count: 0, pending: false, failed: false });
    useEffect(() => {
        if (!enabled) return undefined;
        let storage;
        try { storage = window.sessionStorage; } catch { storage = { getItem: () => null, setItem() {}, removeItem() {} }; }
        return createExamFocusGuard({ doc: document, win: window, storage, attemptId,
            initialCount, limit, onUpdate: setState, onClosed, onUnavailable,
            read: options => apiFetch(`/exams/${attemptId}/focus-events`, options),
            send: event => apiFetch(`/exams/${attemptId}/focus-events`, {
                method: "POST", keepalive: true, body: JSON.stringify(event)
            }) });
    }, [attemptId, enabled, initialCount, limit, onClosed, onUnavailable]);
    return state;
}
