import test from "node:test";
import assert from "node:assert/strict";
import { createAdminOrdersFeed, ADMIN_ORDERS_REFRESH_MS } from "../src/utils/adminOrdersFeed.js";

const flush = () => new Promise(resolve => setImmediate(resolve));
function fixture(t, read, options = {}) {
    const orders = [], errors = [], timers = new Map();
    let settled = 0, visible = true, nextTimer = 0;
    const feed = createAdminOrdersFeed({
        read, onOrders: rows => orders.push(rows), onError: e => errors.push(e),
        onSettled: () => settled++, isVisible: () => visible,
        schedule: (callback, delay) => { const id = ++nextTimer; timers.set(id, { callback, delay }); return id; },
        unschedule: id => timers.delete(id), ...options
    });
    t.after(() => feed.stop());
    return { feed, orders, errors, timers, settled: () => settled,
        visible: value => { visible = value; },
        tick() { const [id, timer] = timers.entries().next().value; timers.delete(id); timer.callback(); }
    };
}
test("first read bypasses cache; a scheduled read brings Stripe payment into the list", async t => {
    let count = 0;
    const f = fixture(t, async options => {
        assert.equal(options.cache, "no-store"); assert.ok(options.signal instanceof AbortSignal);
        return [{ id: 7, status: ++count === 1 ? "PENDING" : "PAID" }];
    });
    await f.feed.start();
    assert.equal(f.orders[0][0].status, "PENDING");
    assert.equal([...f.timers.values()][0].delay, ADMIN_ORDERS_REFRESH_MS);
    f.tick(); await flush();
    assert.equal(f.orders[1][0].status, "PAID"); assert.equal(f.timers.size, 1);
});
test("focus refreshes immediately; a slow read never overlaps another read", async t => {
    const wait = Promise.withResolvers(); let count = 0;
    const f = fixture(t, async () => ++count === 1 ? [] : wait.promise);
    await f.feed.start(); const second = f.feed.refresh(); await flush();
    await f.feed.refresh(); await f.feed.refresh();
    assert.equal(count, 2); assert.equal(f.timers.size, 0);
    wait.resolve([]); await second; assert.equal(f.timers.size, 1);
});
test("hidden tab pauses reads and becomes current immediately on return", async t => {
    let count = 0; const f = fixture(t, async () => { count++; return []; });
    await f.feed.start(); f.visible(false); await f.feed.visibilityChanged();
    assert.equal(f.timers.size, 0); await f.feed.refresh(); assert.equal(count, 1);
    f.visible(true); await f.feed.visibilityChanged(); assert.equal(count, 2);
});
test("a failed refresh preserves existing orders and retries", async t => {
    let count = 0; const f = fixture(t, async () => { if (++count === 2) throw Error("offline"); return [{status:"PAID"}]; });
    await f.feed.start(); await f.feed.refresh();
    assert.equal(f.orders.length, 1); assert.equal(f.errors.at(-1).message, "offline");
    f.tick(); await flush();
    assert.equal(f.orders.length, 2); assert.equal(f.errors.at(-1), null);
});
test("invalid response does not erase the existing list", async t => {
    let count = 0; const f = fixture(t, async () => ++count === 1 ? [{id:1}] : {});
    await f.feed.start(); await f.feed.refresh();
    assert.equal(f.orders.length, 1); assert.ok(f.errors.at(-1) instanceof Error);
});
test("confirmation invalidates an older read even if transport ignores abort", async t => {
    const old = Promise.withResolvers(); let count = 0;
    const f = fixture(t, async () => ++count === 1 ? old.promise : [{status:"PAID"}]);
    const first = f.feed.start(); await flush();
    assert.equal(f.feed.beginMutation(), true);
    assert.equal(f.feed.beginMutation(), false);
    await f.feed.refresh(); assert.equal(count, 1);
    await f.feed.finishMutation(); old.resolve([{status:"PENDING"}]); await first; await flush();
    assert.deepEqual(f.orders, [[{status:"PAID"}]]);
});
test("returning after a hidden pending request cannot publish its stale response", async t => {
    const old = Promise.withResolvers(); let count = 0;
    const f = fixture(t, async () => ++count === 1 ? old.promise : [{status:"PAID"}]);
    const first = f.feed.start(); await flush(); f.visible(false); await f.feed.visibilityChanged();
    f.visible(true); await f.feed.visibilityChanged(); old.resolve([{status:"PENDING"}]); await first;
    assert.deepEqual(f.orders, [[{status:"PAID"}]]);
});
test("unmount aborts read, clears scheduled work and suppresses callbacks", async t => {
    const wait = Promise.withResolvers(); let signal;
    const f = fixture(t, async options => { signal = options.signal; return wait.promise; });
    const pending = f.feed.start(); await flush(); f.feed.stop();
    assert.equal(signal.aborted, true); wait.resolve([]); await pending;
    assert.equal(f.orders.length, 0); assert.equal(f.errors.length, 0); assert.equal(f.settled(), 0);
    assert.equal(f.timers.size, 0);
});
test("a deadline unlocks a hung refresh and schedules the next attempt", async t => {
    const f = fixture(t, () => new Promise(() => {}), {timeoutMs: 5});
    await f.feed.start();
    assert.equal(f.errors[0].code, "REQUEST_TIMEOUT"); assert.equal(f.timers.size, 1);
    assert.equal(f.settled(), 1);
});
test("StrictMode cleanup followed by a fresh feed cannot revive the old page", async t => {
    const old = Promise.withResolvers();
    const first = fixture(t, () => old.promise); const pending = first.feed.start(); await flush(); first.feed.stop();
    const second = fixture(t, async () => [{status:"PAID"}]); await second.feed.start();
    old.resolve([{status:"PENDING"}]); await pending;
    assert.equal(first.orders.length, 0); assert.equal(first.timers.size, 0);
    assert.deepEqual(second.orders, [[{status:"PAID"}]]);
});
