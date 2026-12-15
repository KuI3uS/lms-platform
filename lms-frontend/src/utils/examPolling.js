// One request per resource at a time. Never let a slow history or catalog
// request hold the class test list hostage.
export function pollExamData({ read, receive, failed, interval = 5000, immediate = true,
    doc = document, win = window }) {
    const controller = new AbortController();
    const { signal } = controller;
    let pending = false;
    const refresh = async () => {
        if (pending || signal.aborted || doc.visibilityState === "hidden") return;
        pending = true;
        try {
            const data = await read({ cache: "no-store", timeoutMs: 12000, signal });
            if (!signal.aborted) receive(data);
        } catch (error) {
            if (!signal.aborted) failed(error);
        } finally {
            pending = false;
        }
    };
    if (immediate) refresh();
    const timer = win.setInterval(refresh, interval);
    win.addEventListener("focus", refresh);
    doc.addEventListener("visibilitychange", refresh);
    return () => {
        controller.abort();
        win.clearInterval(timer);
        win.removeEventListener("focus", refresh);
        doc.removeEventListener("visibilitychange", refresh);
    };
}
