import test from "node:test";
import assert from "node:assert/strict";
import { BULK_RESET_CONFIRMATION, readAdminExamState, previewAllAttemptResets, resetAllExamAttempts } from "../src/utils/adminExamActions.js";
const token = "a".repeat(64);
test("refresh reads list and review without cache and with bounded deadlines", async () => {
    const calls = [];
    const api = async (path, options) => { calls.push({path, options}); return path.endsWith("/review") ? { published:false } : {attempts:[],total:0,nextPage:null}; };
    const result = await readAdminExamState(api, 9);
    assert.equal(result.data.total,0); assert.equal(calls.length,2);
    assert.equal(calls[0].path,"/admin/class-tests/9/attempts?page=0");
    assert.ok(calls.every(c => c.options.cache === "no-store" && c.options.timeoutMs > 0));
});
test("bulk preview is not restricted to the visible attempts page", async () => {
    let path;
    const preview = await previewAllAttemptResets(async p => { path=p; return {total:250,activeAttempts:39,resetToken:token}; }, 9);
    assert.equal(preview.total,250); assert.equal(path,"/admin/class-tests/9/reset-all");
});
test("bulk reset sends one confirmed snapshot and never loops over student rows", async () => {
    const calls=[];
    await resetAllExamAttempts(async (path, options) => {calls.push({path,options}); return {resetAttempts:250};},9,{resetToken:token},"  Nowe podejście dla klasy  ",BULK_RESET_CONFIRMATION);
    assert.equal(calls.length,1); assert.equal(calls[0].path,"/admin/class-tests/9/reset-all");
    assert.equal(calls[0].options.method,"POST"); assert.ok(calls[0].options.timeoutMs > 0);
    assert.deepEqual(JSON.parse(calls[0].options.body),{reason:"Nowe podejście dla klasy",confirmation:BULK_RESET_CONFIRMATION,resetToken:token});
});
test("wrong confirmation or missing reason cannot call reset API", async () => {
    let calls=0; const api=async()=>calls++;
    await assert.rejects(resetAllExamAttempts(api,9,{resetToken:token},"Powód","tak"));
    await assert.rejects(resetAllExamAttempts(api,9,{resetToken:token},"",BULK_RESET_CONFIRMATION));
    assert.equal(calls,0);
});
test("network failure is surfaced and does not retry bulk reset", async () => {
    let calls=0;
    await assert.rejects(resetAllExamAttempts(async()=>{calls++; throw new Error("offline");},9,{resetToken:token},"Powód resetu",BULK_RESET_CONFIRMATION),/offline/);
    assert.equal(calls,1);
});
test("malformed preview cannot reach the confirmation stage", async () => {
    await assert.rejects(previewAllAttemptResets(async()=>({total:39,activeAttempts:0}),9));
    await assert.rejects(readAdminExamState(async()=>({attempts:"bad",total:39}),9));
});
