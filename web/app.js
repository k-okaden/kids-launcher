"use strict";
const auth = firebase.auth(), db = firebase.firestore(), TS = firebase.firestore.FieldValue.serverTimestamp;
const app = document.getElementById("app"), logout = document.getElementById("logout");
const VIDEOS = { ytkids: "YouTube Kids", youtube: "YouTube", unext: "U-NEXT" };
const NOW = { home: "ホーム画面", game: "あそびのひろば で遊んでいます", parent: "親モード", off: "画面は消えています",
  locked: "ロック中", bedtime: "おやすみ時間", limit: "今日の時間を使い切りました" };
const DEFAULTS = { volumeMax: 60, dailyLimitMin: 120, bedStart: 1200, bedEnd: 390, locked: false };
const newId = () => crypto.randomUUID();
const hm = (m) => String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0");
const toMin = (s) => { const [h, m] = s.split(":").map(Number); return h * 60 + m; };

function el(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) k in e ? (e[k] = v) : e.setAttribute(k, v);
  e.append(...kids.filter((x) => x != null)); return e;
}
let toastTimer;
function toast(s) { const t = document.getElementById("toast"); t.textContent = s; t.classList.add("on"); clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove("on"), 3000); }
async function run(btn, f, done) {
  if (btn) btn.disabled = true;
  try { await f(); toast(done); } catch (e) { console.error(e); toast("送れませんでした：" + (e.code || e.message)); }
  if (btn) btn.disabled = false;
}
const button = (text, cls, f, done) => el("button", { className: cls, textContent: text, onclick: (e) => run(e.currentTarget, f, done) });

let unsub = [], tablets = {}, states = {}, stateSubs = {}, requests = {}, loaded = false;
function stop() { unsub.forEach((f) => f()); Object.values(stateSubs).forEach((f) => f()); unsub = []; stateSubs = {}; tablets = {}; states = {}; requests = {}; loaded = false; }

logout.onclick = () => auth.signOut();
auth.onAuthStateChanged((u) => {
  stop(); logout.hidden = !u;
  if (!u) return app.replaceChildren(el("section", {}, el("h2", { textContent: "保護者のログイン" }),
    el("button", { className: "primary", textContent: "Googleでログイン", onclick: () => auth.signInWithPopup(new firebase.auth.GoogleAuthProvider()).catch((e) => toast("ログインできませんでした：" + e.code)) })));
  app.replaceChildren(el("p", { className: "muted", textContent: "読み込み中…" }));
  const denied = (e) => { stop(); app.replaceChildren(el("section", {}, el("h2", { textContent: e.code === "permission-denied" ? "このアカウントには権限がありません" : "読み込めませんでした" }),
    el("p", { className: "muted", textContent: e.code === "permission-denied" ? "登録した保護者のGoogleアカウントでログインし直してください。" : e.message }))); };
  unsub.push(db.collection("tablets").onSnapshot((s) => {
    tablets = {}; s.forEach((d) => (tablets[d.id] = d.data({ serverTimestamps: "estimate" }))); loaded = true;
    for (const id of Object.keys(tablets)) stateSubs[id] ||= db.doc(`tablets/${id}/state/now`).onSnapshot((d) => { states[id] = d.data({ serverTimestamps: "estimate" }); draw(); }, console.error);
    for (const id of Object.keys(stateSubs)) if (!tablets[id]) { stateSubs[id](); delete stateSubs[id]; delete states[id]; }
    draw();
  }, denied));
  unsub.push(db.collection("requests").orderBy("at", "desc").limit(5).onSnapshot((s) => { requests = {}; s.forEach((d) => (requests[d.id] = d.data())); draw(); }, () => {}));
});
setInterval(() => loaded && draw(), 30000);

function draw() {
  // 入力中に描き直すと値が消えるので待つ
  if (!loaded || (document.activeElement && document.activeElement.matches("main input"))) return;
  const out = [];
  for (const [id, r] of Object.entries(requests)) if (!tablets[id]) out.push(requestCard(id, r));
  const list = Object.entries(tablets).sort((a, b) => label(a[1]).localeCompare(label(b[1]), "ja"));
  if (list.length > 1) out.push(allCard(list.map(([id]) => id)));
  for (const [id, t] of list) out.push(tabletGroup(id, t, states[id]));
  if (!out.length) out.push(el("section", {}, el("h2", { textContent: "タブレットがまだつながっていません" }), el("p", { className: "muted", textContent: "タブレットをネットにつなぎ、親モードの「遠隔操作」に6桁の番号が出たら、ここに承認ボタンが出ます。" })));
  app.replaceChildren(...out);
}

const label = (t) => t.label || t.name || "タブレット";
const grant = (app, minutes) => ({ grant: { id: newId(), app, minutes, at: TS() } });
async function toAll(ids, make) { const b = db.batch(); for (const id of ids) b.update(db.doc("tablets/" + id), make()); await b.commit(); }

function allCard(ids) {
  const c = el("section", { className: "all" }, el("h2", { textContent: `${ids.length}台まとめて` }));
  for (const [k, name] of Object.entries(VIDEOS)) c.append(el("div", { textContent: name }),
    el("div", { className: "row" }, ...[15, 30, 60, 120].map((m) => button(m + "分", "", () => toAll(ids, () => grant(k, m)), `${ids.length}台に ${name}を${m}分 許可しました`))));
  c.append(el("div", { className: "two" }, button("動画をすべて終わる", "stop", () => toAll(ids, () => grant("", 0)), "全部に終了を送りました"),
    button("すべてロック", "stop", () => toAll(ids, () => ({ "policy.locked": true })), "全部にロックを送りました")));
  return c;
}

function tabletGroup(id, t, s) {
  const rename = el("button", { className: "link", textContent: "名前を変える", onclick: () => {
    const v = prompt("だれのタブレットですか？", t.label || ""); if (v === null) return;
    run(null, () => db.doc("tablets/" + id).update({ label: v.trim().slice(0, 20) }), "名前を変えました"); } });
  return el("div", { className: "group" }, el("div", { className: "grouphead" }, el("h2", { textContent: label(t) }), rename), ...tabletCards(id, t, s));
}

function requestCard(id, r) {
  const who = el("input", { type: "text", maxLength: 20, placeholder: "例：1ごう、あおいろ" });
  return el("section", {}, el("h2", { textContent: `${r.name} がつながろうとしています` }), el("div", { className: "code", textContent: r.code }),
    el("p", { className: "muted", textContent: "タブレットの親モードに出ている番号と同じときだけ承認してください。" }),
    el("label", {}, "だれのタブレット？", who),
    el("div", { className: "two" },
      button("承認する", "primary", async () => { const b = db.batch(); b.set(db.doc("tablets/" + id), { name: r.name, label: who.value.trim(), policy: DEFAULTS, createdAt: TS() }); b.delete(db.doc("requests/" + id)); await b.commit(); }, "つなぎました"),
      button("断る", "stop", () => db.doc("requests/" + id).delete(), "断りました")));
}

function tabletCards(id, t, s) {
  const ref = db.doc("tablets/" + id), p = { ...DEFAULTS, ...t.policy };
  const age = s?.at ? Math.floor((Date.now() - s.at.toMillis()) / 60000) : null;
  const active = s && VIDEOS[s.grantApp] && s.grantUntil > Date.now();
  const save = (k, v) => run(null, () => ref.update({ ["policy." + k]: v }), "保存しました");
  const missing = (s?.missing || []).map((k) => VIDEOS[k]).filter(Boolean);
  const status = el("section", {}, el("div", { className: "now", textContent: s ? (VIDEOS[s.current] ? VIDEOS[s.current] + " を見ています" : NOW[s.current] || s.current) : "状態を待っています" }),
    s && el("p", { className: "muted", textContent: `${t.name}・電池 ${s.battery}%${s.charging ? "（充電中）" : ""}・今日 ${s.usedMin}分・${age < 2 ? "いま更新" : age + "分前に更新"}` }),
    active ? el("p", { className: "muted", textContent: `${VIDEOS[s.grantApp]} を ${new Date(s.grantUntil).toLocaleTimeString("ja-JP", { hour: "numeric", minute: "2-digit" })} まで許可中` }) : null,
    age >= 5 && s.current !== "off" ? el("p", { className: "muted", textContent: "しばらく連絡がありません。操作は、次にネットにつながったときに届きます。" }) : null);

  const video = el("section", {}, el("h2", { textContent: "動画を見せる" }));
  for (const [k, name] of Object.entries(VIDEOS)) {
    video.append(el("div", { textContent: name + (missing.includes(name) ? "（タブレットに未インストール）" : "") }),
      el("div", { className: "row" }, ...[15, 30, 60, 120].map((m) => button(m + "分", "", () => ref.update(grant(k, m)), `${name}を${m}分 許可しました`))));
  }
  video.append(button("動画を今すぐ終わる", "stop", () => ref.update(grant("", 0)), "終了を送りました"));

  const time = (k) => el("input", { type: "time", value: hm(p[k]), onchange: (e) => e.target.value && save(k, toMin(e.target.value)) });
  const limits = el("section", {}, el("h2", { textContent: "制限" }),
    el("label", {}, "1日の利用時間（分・0で制限なし）", el("input", { type: "number", min: 0, max: 1440, step: 10, value: p.dailyLimitMin, onchange: (e) => save("dailyLimitMin", Math.min(1440, Math.max(0, Math.round(+e.target.value || 0)))) })),
    el("label", {}, "おやすみ開始", time("bedStart")), el("label", {}, "おやすみ終了", time("bedEnd")),
    el("label", {}, "音量の上限", el("input", { type: "range", min: 0, max: 100, step: 5, value: p.volumeMax, onchange: (e) => { save("volumeMax", +e.target.value); e.target.blur(); } })),
    el("p", { className: "muted", textContent: "動画を許可した時間は、おやすみ時間や1日の上限より優先されます。" }));

  const device = el("section", {}, el("h2", { textContent: "タブレット" }), el("div", { className: "two" },
    p.locked ? button("ロックを解除", "primary", () => ref.update({ "policy.locked": false }), "解除を送りました") : button("今すぐロック", "stop", () => ref.update({ "policy.locked": true }), "ロックを送りました"),
    s?.current === "parent" ? button("こどもモードに戻す", "", () => ref.update({ parentMode: { id: newId(), on: false, at: TS() } }), "送りました")
      : button("親モードを15分開く", "", async () => { if (!confirm("PINなしで親モードを開きます。タブレットは手元にありますか？")) throw { code: "取り消しました" }; await ref.update({ parentMode: { id: newId(), on: true, at: TS() } }); }, "親モードを送りました")));
  return [status, video, limits, device];
}
