const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const timers = new Map();
const callbacks = new Map();
let observer, clock = 200, seq = 0, pulses = 0, showing = true, live = true;
const byName = new Map();
const clip = { getBoundingClientRect: () => ({ top: 40, bottom: 560 }) };
const answer = {
  nodeType: 1,
  isConnected: true,
  textContent: "Начало",
  closest: (selector) => selector === "[data-chat-transcript]" ? clip : live ? answer : null,
  getBoundingClientRect: () => ({ width: 200, height: 150, top: showing ? 100 : 600, bottom: showing ? 250 : 750 }),
};
const document = {
  documentElement: {},
  hidden: false,
  querySelector: () => live ? answer : null,
  addEventListener: (name, fn) => byName.set(name, fn),
};
const window = {
  innerHeight: 620,
  MutationObserver: class {
    constructor(fn) { observer = fn; }
    observe() {}
    disconnect() {}
  },
  addEventListener: (name, fn) => callbacks.set(name, fn),
};
const factory = vm.runInNewContext("(" + fs.readFileSync(path.join(__dirname,
  "../android/app/src/main/assets/app/typing-haptics.js"), "utf8") + ")", {
  document, window, performance: { now: () => clock },
  setTimeout(fn) { timers.set(++seq, fn); return seq; },
  clearTimeout(id) { timers.delete(id); },
});
factory({ haptic(kind) { assert.equal(kind, "typing"); pulses++; } });
function flush(ms = 100) {
  clock += ms;
  for (const [id, fn] of [...timers]) { timers.delete(id); fn(); }
}
function change(text, ms) {
  answer.textContent = text;
  observer([{ target: answer, type: "childList", addedNodes: [] }]);
  flush(ms);
}
flush();
assert.equal(pulses, 0, "initial text never vibrates");
change("Начало и продолжение", 100);
assert.equal(pulses, 1);
change("Начало и продолжение пишется", 70);
assert.equal(pulses, 1, "fast chunks are coalesced");
change("Начало и продолжение пишется дальше", 120);
assert.equal(pulses, 2);
showing = false;
change("Невидимый ответ не беспокоит человека", 200);
assert.equal(pulses, 2);
showing = true;
document.hidden = true;
byName.get("visibilitychange")();
change("Ответ в фоне", 500);
assert.equal(pulses, 2);
document.hidden = false;
byName.get("visibilitychange")();
flush();
assert.equal(pulses, 2, "opening the app does not replay background output");
change("Ответ в фоне и продолжение", 200);
assert.equal(pulses, 3);
live = false;
change("Последняя часть готового ответа", 250);
assert.equal(pulses, 3, "no pulse after generation finishes");
callbacks.get("pagehide")();
assert.equal(timers.size, 0);
console.log("Typing haptics: active text growth only, throttle, background and offscreen suppression.");
