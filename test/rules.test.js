import { test, before, after, beforeEach } from "node:test";
import { readFileSync } from "node:fs";
import { initializeTestEnvironment, assertFails as no, assertSucceeds as ok } from "@firebase/rules-unit-testing";
import { doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs, serverTimestamp } from "firebase/firestore";

const rules = readFileSync("firestore.rules.template", "utf8").replace("[__PARENT_EMAILS__]", "['parent@example.com']");
let env;
const google = (uid, email, verified = true, provider = "google.com") =>
  env.authenticatedContext(uid, { email, email_verified: verified, firebase: { sign_in_provider: provider } }).firestore();
const parent = () => google("p", "parent@example.com");
const tablet = (id = "tab") => env.authenticatedContext(id, { firebase: { sign_in_provider: "anonymous" } }).firestore();
const req = () => ({ code: "123456", name: "d-41A", at: serverTimestamp() });

before(async () => { env = await initializeTestEnvironment({ projectId: "demo-kids", firestore: { rules, host: "127.0.0.1", port: 8787 } }); });
after(() => env.cleanup());
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled((c) => setDoc(doc(c.firestore(), "tablets/tab"), { name: "x", policy: { locked: false } }));
});

test("保護者は一覧・操作できる", async () => {
  await ok(getDocs(collection(parent(), "tablets")));
  await ok(updateDoc(doc(parent(), "tablets/tab"), { "policy.locked": true }));
});
test("他人・未確認メール・Google以外のログインは入れない", async () => {
  for (const db of [google("x", "other@example.com"), google("x", "parent@example.com", false), google("x", "parent@example.com", true, "password"), env.unauthenticatedContext().firestore()]) {
    await no(getDocs(collection(db, "tablets")));
    await no(getDoc(doc(db, "tablets/tab")));
    await no(updateDoc(doc(db, "tablets/tab"), { "policy.locked": true }));
    await no(getDocs(collection(db, "requests")));
  }
});
test("タブレットは自分への指示を読めるが、書きかえられない", async () => {
  await ok(getDoc(doc(tablet(), "tablets/tab")));
  await no(updateDoc(doc(tablet(), "tablets/tab"), { "policy.locked": true }));
  await no(deleteDoc(doc(tablet(), "tablets/tab")));
  await no(getDoc(doc(tablet("other"), "tablets/tab")));
});
test("未登録でも自分の指示の有無は確かめられる", async () => { await ok(getDoc(doc(tablet("new"), "tablets/new"))); });
test("状態を書けるのは承認ずみの本人だけ", async () => {
  await ok(setDoc(doc(tablet(), "tablets/tab/state/now"), { battery: 50 }));
  await no(setDoc(doc(tablet("other"), "tablets/tab/state/now"), { battery: 50 }));
  await no(setDoc(doc(tablet("new"), "tablets/new/state/now"), { battery: 50 }));
});
test("接続の申請は自分の分だけ、決まった形だけ。自分を承認できない", async () => {
  await ok(setDoc(doc(tablet("new"), "requests/new"), req()));
  await no(setDoc(doc(tablet("new"), "requests/else"), req()));
  await no(setDoc(doc(tablet("new"), "requests/new"), { ...req(), extra: 1 }));
  await no(setDoc(doc(tablet("new"), "tablets/new"), { name: "x" }));
});
