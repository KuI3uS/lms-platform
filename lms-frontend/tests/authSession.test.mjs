import test from "node:test";
import assert from "node:assert/strict";
import { authFailureMessage, authRequestTimeout, restoreAuthSession, withRequestDeadline } from "../src/utils/authSession.js";
import { apiFetch } from "../src/api/api.js";

const user = { id: 7, email: "student@example.test", role: "STUDENT" };

function mockSessionStorage(t) {
    const previous = Object.getOwnPropertyDescriptor(globalThis, "sessionStorage");
    Object.defineProperty(globalThis, "sessionStorage", { value: { getItem: () => "test-csrf" }, configurable: true });
    t.after(() => {
        if (previous) Object.defineProperty(globalThis, "sessionStorage", previous);
        else delete globalThis.sessionStorage;
    });
}

test("session restoration uses one cancellable deadline and disables caching", async () => {
    const calls = [];
    const restored = await restoreAuthSession(async (url, options) => {
        calls.push({ url, options });
        return url === "/me" ? user : { csrfToken: "test-csrf" };
    });
    assert.deepEqual(restored, { user, csrfToken: "test-csrf" });
    assert.deepEqual(calls.map(x => x.url), ["/auth/csrf", "/me"]);
    assert.equal(calls[0].options.signal, calls[1].options.signal);
    assert.equal(calls[0].options.cache, "no-store");
    assert.equal(calls[1].options.skipAuthRedirect, true);
});

test("only a completed /me 401 means logged out", async () => {
    assert.deepEqual(await restoreAuthSession(async (url) => {
        if (url === "/me") throw Object.assign(new Error("Unauthorized"), { status: 401 });
        return { csrfToken: "test-csrf" };
    }), { user: null, csrfToken: "test-csrf" });
});

test("502, 403, network failures and HTML errors are not mistaken for anonymous sessions", async () => {
    for (const error of [Object.assign(new Error("Bad gateway"), { status: 502 }), Object.assign(new Error("Forbidden"), { status: 403 }), new TypeError("Failed to fetch"), Object.assign(new Error("HTML"), { code: "UNEXPECTED_HTML_RESPONSE" })]) {
        await assert.rejects(restoreAuthSession(async (url) => {
            if (url === "/me") throw error;
            return { csrfToken: "test-csrf" };
        }), thrown => thrown === error);
    }
});

test("a csrf endpoint failure does not start /me or turn into a logged-out session", async () => {
    const calls = [];
    await assert.rejects(restoreAuthSession(async (url) => {
        calls.push(url);
        throw Object.assign(new Error("Unauthorized"), { status: 401 });
    }), { status: 401 });
    assert.deepEqual(calls, ["/auth/csrf"]);
});

test("invalid csrf and user response bodies fail closed", async () => {
    for (const invalid of [null, {}, { csrfToken: "" }, { csrfToken: " " }]) {
        await assert.rejects(restoreAuthSession(async () => invalid), /Invalid session/);
    }
    for (const invalid of [null, {}, { email: "student@example.test" }]) {
        await assert.rejects(restoreAuthSession(async (url) => url === "/me" ? invalid : { csrfToken: "csrf" }), /Invalid user/);
    }
});

test("a hung csrf request settles and aborts even when the transport ignores cancellation", async () => {
    let requestSignal;
    await assert.rejects(restoreAuthSession((_url, options) => {
        requestSignal = options.signal;
        return new Promise(() => {});
    }, { timeoutMs: 15 }), { code: "REQUEST_TIMEOUT" });
    assert.equal(requestSignal.aborted, true);
});

test("a hung /me request is bounded by the same overall deadline", async () => {
    await assert.rejects(restoreAuthSession(async (url) => {
        if (url === "/auth/csrf") return { csrfToken: "csrf" };
        return new Promise(() => {});
    }, { timeoutMs: 15 }), { code: "REQUEST_TIMEOUT" });
});

test("caller abort cancels the operation without being labeled a server timeout", async () => {
    const controller = new AbortController();
    const pending = withRequestDeadline(() => new Promise(() => {}), { signal: controller.signal });
    controller.abort();
    await assert.rejects(pending, { name: "AbortError" });
    await assert.rejects(withRequestDeadline(() => assert.fail("must not run"), { signal: controller.signal }), { name: "AbortError" });
});

test("an earlier success or rejection wins without a dangling timer", async () => {
    assert.equal(await withRequestDeadline(async () => 42, { timeoutMs: 1000 }), 42);
    const error = new Error("Network");
    await assert.rejects(withRequestDeadline(async () => { throw error; }), thrown => thrown === error);
});

test("only login and session requests get the default deadline, not long-running tasks or imports", () => {
    for (const path of ["/auth/csrf", "/me", "/auth/login", "/auth/logout"]) assert.equal(authRequestTimeout(path), 15000);
    for (const path of ["/tasks/1/run", "/lessons/1/import", "/questions/import", "/auth/register"]) assert.equal(authRequestTimeout(path), 0);
    assert.match(authFailureMessage({ code: "REQUEST_TIMEOUT" }), /nie odpowiedział/);
    assert.match(authFailureMessage({ status: 502 }), /Nie oznacza to/);
});

test("apiFetch deadline also bounds a response body that never finishes, without replaying POST", async (t) => {
    t.mock.method(globalThis, "fetch", async (_url, options) => {
        assert.equal(options.method, "POST");
        assert.equal(options.body, '{"test":true}');
        assert.ok(options.signal);
        assert.ok(!("timeoutMs" in options));
        return { ok: true, text: () => new Promise(() => {}) };
    });
    mockSessionStorage(t);
    await assert.rejects(apiFetch("/auth/login", { method: "POST", body: '{"test":true}', timeoutMs: 15 }), { code: "REQUEST_TIMEOUT" });
    assert.equal(globalThis.fetch.mock.callCount(), 1);
});

test("apiFetch keeps custom headers and credentials on bounded requests", async (t) => {
    mockSessionStorage(t);
    t.mock.method(globalThis, "fetch", async (_url, options) => {
        assert.equal(options.credentials, "include");
        assert.equal(options.headers["X-Test"], "ok");
        assert.equal(options.headers["X-EDUHUB-CSRF"], "test-csrf");
        return { ok: true, text: async () => JSON.stringify(user) };
    });
    assert.deepEqual(await apiFetch("/auth/login", { method: "POST", headers: { "X-Test": "ok" }, timeoutMs: 1000 }), user);
});
