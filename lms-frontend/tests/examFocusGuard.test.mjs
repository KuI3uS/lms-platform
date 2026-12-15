import assert from "node:assert/strict";
import test from "node:test";
import { createExamFocusGuard } from "../src/utils/examFocusGuard.js";
import { pollExamData } from "../src/utils/examPolling.js";

const settle = async () => { for (let i = 0; i < 12; i++) await Promise.resolve(); };
function fixture(overrides = {}) {
    const doc = new EventTarget(); doc.visibilityState = "visible"; doc.focused = true; doc.hasFocus = () => doc.focused;
    const win = new EventTarget(); let now = 0; let next = 0; const timers = new Map();
    win.setTimeout = (fn, delay) => { const id = ++next; timers.set(id, { fn, at: now + delay }); return id; };
    win.clearTimeout = id => timers.delete(id);
    win.setInterval = (fn, delay) => { const id = ++next; timers.set(id, { fn, at: now + delay, repeat: delay }); return id; };
    win.clearInterval = win.clearTimeout;
    const advance = ms => {
        const end = now + ms;
        for (;;) {
            const entry = [...timers].filter(([, timer]) => timer.at <= end).sort((a, b) => a[1].at - b[1].at)[0];
            if (!entry) break;
            const [id, timer] = entry; now = timer.at; timers.delete(id);
            if (timer.repeat) timers.set(id, { ...timer, at: now + timer.repeat });
            timer.fn();
        }
        now = end;
    };
    const values = new Map();
    const storage = { getItem: key => values.get(key) || null, setItem: (key, value) => values.set(key, value), removeItem: key => values.delete(key) };
    let serial = 0; const seen = new Set(); const sent = []; const states = []; const results = [];
    const options = { doc, win, storage, attemptId: "attempt", initialCount: 0, limit: 3,
        uuid: () => `00000000-0000-4000-8000-${String(++serial).padStart(12, "0")}`,
        send: async event => {
            sent.push(event); seen.add(event.eventId);
            return { status: seen.size >= 3 ? "SUBMITTED" : "IN_PROGRESS", tabSwitchCount: seen.size, focusTerminated: seen.size >= 3 };
        }, onUpdate: state => states.push(state), onClosed: result => results.push(result), ...overrides };
    const start = () => createExamFocusGuard(options);
    const hide = () => { doc.focused = false; win.dispatchEvent(new Event("blur")); doc.visibilityState = "hidden"; doc.dispatchEvent(new Event("visibilitychange")); };
    const back = () => { doc.focused = true; doc.visibilityState = "visible"; doc.dispatchEvent(new Event("visibilitychange")); win.dispatchEvent(new Event("focus")); };
    return { doc, win, storage, advance, sent, states, results, start, options, hide, back };
}

test("blur and hidden count once per departure, first two warn and the third closes", async () => {
    const f = fixture(); const dispose = f.start();
    for (let i = 1; i <= 3; i++) {
        f.hide(); f.advance(1500); await settle();
        assert.equal(f.sent.length, i); assert.equal(f.states.at(-1).count, i);
        if (i < 3) { assert.equal(f.results.length, 0); f.back(); }
    }
    assert.equal(f.results.length, 1); assert.equal(f.results[0].focusTerminated, true);
    f.back(); f.hide(); await settle(); assert.equal(f.sent.length, 3); dispose();
});

test("brief focus transfers do not count but a sustained window blur does", async () => {
    const f = fixture(); const dispose = f.start();
    f.doc.focused = false; f.win.dispatchEvent(new Event("blur")); f.advance(500); f.back(); f.advance(1000);
    assert.equal(f.sent.length, 0);
    f.doc.focused = false; f.win.dispatchEvent(new Event("blur")); f.advance(1000); await settle();
    assert.equal(f.sent.length, 1); assert.equal(f.sent[0].reason, "BLUR"); dispose();
});

test("pending reports survive refresh and retries reuse the same event ID", async () => {
    const f = fixture({ send: async () => { throw new Error("offline"); } });
    let dispose = f.start(); f.hide(); await settle();
    const saved = JSON.parse(f.storage.getItem("eduhub-exam-focus:attempt"));
    assert.equal(saved.length, 1); assert.equal(f.states.at(-1).failed, true); dispose();
    const ids = []; f.options.send = async event => { ids.push(event.eventId); return { status: "IN_PROGRESS", tabSwitchCount: 1 }; };
    dispose = f.start(); await settle();
    assert.deepEqual(ids, [saved[0].eventId]); assert.equal(f.storage.getItem("eduhub-exam-focus:attempt"), null);
    assert.equal(f.states.at(-1).count, 1); dispose();
});

test("offline events stop locally at three without creating an unbounded queue", async () => {
    const f = fixture({ send: async () => { throw new Error("offline"); } }); const dispose = f.start();
    for (let i = 0; i < 6; i++) { f.hide(); await settle(); f.back(); }
    assert.equal(f.states.at(-1).count, 3);
    assert.equal(JSON.parse(f.storage.getItem("eduhub-exam-focus:attempt")).length, 3); dispose();
});

test("server closure from another window is observed and cleanup removes listeners", async () => {
    const f = fixture({ read: async () => ({ status: "SUBMITTED", tabSwitchCount: 3, focusTerminated: true }) });
    const dispose = f.start(); f.advance(10000); await settle();
    assert.equal(f.results.length, 1); assert.equal(f.states.at(-1).count, 3); dispose();
    f.back(); f.hide(); f.advance(20000); await settle(); assert.equal(f.sent.length, 0);
});

test("a page initially in the background is armed only once it becomes active", async () => {
    const f = fixture(); f.doc.visibilityState = "hidden"; f.doc.focused = false;
    const dispose = f.start(); f.hide(); await settle(); assert.equal(f.sent.length, 0);
    f.back(); f.hide(); await settle(); assert.equal(f.sent.length, 1); dispose();
});

test("a slow or failing history request never delays tests and polls cannot pile up", async () => {
    const f = fixture();
    const received = [];
    let historyReads = 0, rejectHistory;
    const opts = { win: f.win, doc: f.doc, receive: data => received.push(data), failed: () => received.push("error") };
    const stopHistory = pollExamData({ ...opts, read: () => new Promise((_, reject) => {
        historyReads++;
        rejectHistory = reject;
    }) });
    const stopList = pollExamData({ ...opts, read: async () => "ready" });
    await settle(); f.advance(5000); await settle();
    assert.deepEqual(received, ["ready", "ready"]);
    assert.equal(historyReads, 1);
    rejectHistory(new Error("502")); await settle();
    f.hide(); f.advance(20000); await settle();
    assert.deepEqual(received, ["ready", "ready", "error"]);
    f.back(); await settle();
    assert.equal(historyReads, 2);
    assert.equal(received.at(-1), "ready");
    stopList(); stopHistory();
    rejectHistory(new Error("aborted")); f.advance(5000); await settle();
    assert.equal(received.length, 4);
});

test("the focus guard observes a teacher closing the test on the first status tick", async () => {
    let closed = 0;
    const f = fixture({ read: async () => { throw { status: 410 }; },
        onUnavailable: error => { if (error.status === 410) closed++; return true; } });
    const stop = f.start();
    f.advance(5000); await settle(); assert.equal(closed, 1);
    f.advance(5000); await settle(); assert.equal(closed, 1);
    stop();
});
