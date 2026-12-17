export const BULK_RESET_CONFIRMATION = "RESETUJ WSZYSTKIE";
export const ADMIN_EXAM_READ_TIMEOUT_MS = 20000;

export async function readAdminExamState(api, moduleId, page = 0) {
    const options = { cache: "no-store", timeoutMs: ADMIN_EXAM_READ_TIMEOUT_MS };
    const [data, review] = await Promise.all([
        api(`/admin/class-tests/${moduleId}/attempts?page=${page}`, options),
        api(`/admin/class-tests/${moduleId}/review`, options)
    ]);
    if (!Array.isArray(data?.attempts) || !Number.isSafeInteger(data.total) || data.total < 0 || !review) {
        throw new Error("Nieprawidłowa odpowiedź serwera. Odśwież listę podejść.");
    }
    return { data, review };
}

export async function previewAllAttemptResets(api, moduleId) {
    const preview = await api(`/admin/class-tests/${moduleId}/reset-all`, {
        cache: "no-store", timeoutMs: ADMIN_EXAM_READ_TIMEOUT_MS
    });
    if (!Number.isSafeInteger(preview?.total) || preview.total < 0
        || !Number.isSafeInteger(preview.activeAttempts) || preview.activeAttempts < 0
        || !/^[a-f0-9]{64}$/.test(preview.resetToken || "")) {
        throw new Error("Nieprawidłowa odpowiedź serwera. Odśwież listę podejść.");
    }
    return preview;
}

export async function resetAllExamAttempts(api, moduleId, preview, reason, confirmation) {
    const cleanReason = reason.trim();
    if (confirmation !== BULK_RESET_CONFIRMATION || cleanReason.length < 5 || cleanReason.length > 500) {
        throw new Error("Podaj powód i wpisz RESETUJ WSZYSTKIE, aby potwierdzić reset.");
    }
    // Exactly one server-side operation; never a loop over the currently visible page.
    // Do not automatically retry a mutation after a network error.
    return api(`/admin/class-tests/${moduleId}/reset-all`, {
        method: "POST", timeoutMs: 45000,
        body: JSON.stringify({ reason: cleanReason, confirmation, resetToken: preview.resetToken })
    });
}
