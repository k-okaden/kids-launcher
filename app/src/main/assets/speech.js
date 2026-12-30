// WebView には Web Speech API がないので、Android の読み上げにつなぐ
// 絵文字を Android 標準のものにする。ゲームの文字指定の先頭にある名前へ、絵文字の範囲だけを割り当てる
// （ふつうの記号 ★ ▶ → や数字は範囲に入れない）
(() => {
  if (!window.AndroidSpeech || !window.FontFace) return;
  const range = "U+1F000-1F1E5,U+1F200-1FAFF,U+200D,U+FE0F,U+231A-231B,U+23E9-23F3,U+25FD-25FE,U+2601,U+2614-2615,U+2648-2653,U+267F,U+2693,U+2699,U+26A0-26A1,U+26AA-26AB,U+26BD-26BE,U+26C4-26C5,U+26CE,U+26D4,U+26EA,U+26F2-26F5,U+26FA,U+26FD,U+2705,U+270A-270B,U+2716,U+2728,U+274C,U+274E,U+2753-2757,U+2795-2797,U+27B0,U+2B05,U+2B1B-2B1C,U+2B50,U+2B55";
  const f = new FontFace("Zen Maru Gothic", 'url("/educational-game/__emoji.ttf")', { unicodeRange: range, weight: "100 900" });
  document.fonts.add(f); f.load().catch(() => {});
})();

(() => {
  if (window.top !== window || !window.AndroidSpeech) return;
  const live = new Map(); let seq = 0;
  const voices = [
    { name: "Android 日本語", voiceURI: "android-ja", lang: "ja-JP", localService: true, default: true },
    { name: "Android English", voiceURI: "android-en", lang: "en-US", localService: true, default: false },
  ];
  class Utterance extends EventTarget {
    constructor(text = "") { super(); Object.assign(this, { text: String(text), lang: "", voice: null, rate: 1, pitch: 1, volume: 1, onstart: null, onend: null, onerror: null }); }
  }
  class Synth extends EventTarget {
    constructor() { super(); this.onvoiceschanged = null; this.paused = false; }
    get speaking() { return live.size > 0; }
    get pending() { return live.size > 1; }
    getVoices() { return voices.slice(); }
    speak(u) { const id = ++seq; live.set(id, u); AndroidSpeech.speak(id, u.text, u.lang || (u.voice && u.voice.lang) || document.documentElement.lang || "ja-JP", u.rate, u.pitch, u.volume); }
    cancel() { AndroidSpeech.cancel(); for (const id of [...live.keys()]) window.__speechEvent(id, "end"); }
    pause() {} resume() {}
  }
  window.__speechEvent = (id, type) => {
    const u = live.get(id); if (!u) return;
    if (type !== "start") live.delete(id);
    const e = new Event(type); u.dispatchEvent(e);
    const f = u["on" + type]; if (typeof f === "function") f.call(u, e);
  };
  Object.defineProperty(window, "speechSynthesis", { value: new Synth(), configurable: true });
  Object.defineProperty(window, "SpeechSynthesisUtterance", { value: Utterance, configurable: true, writable: true });
})();
