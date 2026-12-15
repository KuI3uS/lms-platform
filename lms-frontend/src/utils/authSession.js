export const AUTH_REQUEST_TIMEOUT_MS = 15_000;

export function authRequestTimeout(url) {
    return ["/auth/csrf", "/me", "/auth/login", "/auth/logout"].includes(url)
        ? AUTH_REQUEST_TIMEOUT_MS : 0;
}

export function authFailureMessage(error) {
    if (error?.code === "REQUEST_TIMEOUT") {
        return "Serwer EduHub nie odpowiedział na czas. Spróbuj ponownie za chwilę.";
    }
    return "Nie udało się połączyć z EduHubem. Nie oznacza to, że Twoje hasło jest niepoprawne. Spróbuj ponownie za chwilę.";
}

// The deadline covers headers AND the response body. It also settles when a
// transport ignores abort, so a connection failure cannot lock the UI forever.
export async function withRequestDeadline(operation, { signal, timeoutMs = AUTH_REQUEST_TIMEOUT_MS } = {}) {
    if (signal?.aborted) throw signal.reason || new DOMException("Aborted", "AbortError");
    if (!(timeoutMs > 0)) return operation(signal);

    const controller = new AbortController();
    let timer;
    let onAbort;
    const cancellation = new Promise((_, reject) => {
        const cancel = (reason) => {
            controller.abort(reason);
            reject(reason);
        };
        onAbort = () => cancel(signal.reason || new DOMException("Aborted", "AbortError"));
        signal?.addEventListener("abort", onAbort, { once: true });
        timer = setTimeout(() => {
            const error = new Error("Serwer EduHub nie odpowiedział na czas. Spróbuj ponownie za chwilę.");
            error.code = "REQUEST_TIMEOUT";
            cancel(error);
        }, timeoutMs);
    });

    try {
        return await Promise.race([
            Promise.resolve().then(() => {
                if (controller.signal.aborted) throw controller.signal.reason;
                return operation(controller.signal);
            }),
            cancellation
        ]);
    } finally {
        clearTimeout(timer);
        signal?.removeEventListener("abort", onAbort);
    }
}

export async function restoreAuthSession(request, options) {
    return withRequestDeadline(async (signal) => {
        const requestOptions = { signal, timeoutMs: 0, skipAuthRedirect: true, cache: "no-store" };
        const csrf = await request("/auth/csrf", requestOptions);
        if (typeof csrf?.csrfToken !== "string" || !csrf.csrfToken.trim()) {
            throw new Error("Invalid session response");
        }
        try {
            const user = await request("/me", requestOptions);
            if (!user || typeof user.email !== "string" || !user.role) {
                throw new Error("Invalid user response");
            }
            return { user, csrfToken: csrf.csrfToken };
        } catch (error) {
            // Only a completed 401 means anonymous. A 502, a timeout or HTML
            // must NOT masquerade as an expired session or trigger a logout.
            if (error?.status === 401) return { user: null, csrfToken: csrf.csrfToken };
            throw error;
        }
    }, options);
}
