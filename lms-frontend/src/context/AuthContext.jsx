/* eslint-disable react-refresh/only-export-components */
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import { apiFetch, clearClientSession, setCsrfToken } from "../api/api";
import { restoreAuthSession } from "../utils/authSession.js";

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
    const [state, setState] = useState({ user: null, loading: true, error: null });
    const [attempt, setAttempt] = useState(0);
    const bootstrapController = useRef(null);

    useEffect(() => {
        let active = true;
        const controller = new AbortController();
        bootstrapController.current = controller;
        localStorage.removeItem("token");

        restoreAuthSession(apiFetch, { signal: controller.signal })
            .then((session) => {
                if (!active || controller.signal.aborted) return;
                setCsrfToken(session.csrfToken);
                setState({ user: session.user, loading: false, error: null });
            })
            .catch((error) => {
                if (!active || controller.signal.aborted) return;
                setState((current) => ({ ...current, loading: false, error }));
            });

        return () => { active = false; controller.abort(); };
    }, [attempt]);

    const retrySession = useCallback(() => {
        setState((current) => ({ ...current, loading: true, error: null }));
        setAttempt((current) => current + 1);
    }, []);

    const value = useMemo(() => ({
        user: state.user,
        loading: state.loading,
        authError: state.error,
        retrySession,
        completeLogin(session) {
            bootstrapController.current?.abort();
            setCsrfToken(session?.csrfToken);
            setState({ user: session?.user || null, loading: false, error: null });
        },
        async logout() {
            bootstrapController.current?.abort();
            try {
                await apiFetch("/auth/logout", {
                    method: "POST",
                    skipAuthRedirect: true
                });
            } finally {
                clearClientSession();
                setState({ user: null, loading: false, error: null });
            }
        }
    }), [state, retrySession]);

    return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
    const context = useContext(AuthContext);
    if (!context) throw new Error("useAuth wymaga AuthProvider");
    return context;
}
