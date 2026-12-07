import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { runInNewContext } from "node:vm";

const source = readFileSync(new URL("../android/app/src/main/assets/app/vv-bridge.js", import.meta.url), "utf8");
const start = source.indexOf("(function installMessageHold()");
const end = source.indexOf("  /* ---------- 3.0.0: native player", start);
assert.ok(start >= 0 && end > start);
const implementation = source.slice(start, end);

function fixture({ label = "Действия с сообщением", skip = false, consume = true, reduced = false } = {}) {
  const events = new Map();
  const timers = new Map();
  const emitted = [];
  const haptics = [];
  let nextTimer = 0;
  let selected = false;
  let open = false;
  let enabled = true;
  const element = {
    nodeType: 1,
    isConnected: true,
    closest(selector) {
      if (selector.includes("group/msg")) return group;
      return skip ? this : null;
    },
    dispatchEvent(event) {
      emitted.push(event);
      if (consume) { open = true; event.preventDefault(); }
    },
  };
  const body = { contains: (target) => target === element };
  const trigger = {
    get disabled() { return !enabled; },
    closest: () => group,
    parentElement: { previousElementSibling: body },
    getAttribute: (key) => key === "aria-label" ? label : String(open),
  };
  const group = { querySelectorAll: () => [trigger] };
  const document = {
    hidden: false,
    addEventListener: (event, fn, options) => events.set(event, { fn, options }),
  };
  const window = {
    getSelection: () => ({ isCollapsed: !selected }),
    setTimeout(fn, delay) { timers.set(++nextTimer, { fn, delay }); return nextTimer; },
    clearTimeout: (id) => timers.delete(id),
    matchMedia: () => ({ matches: reduced }),
    addEventListener: document.addEventListener,
  };
  class MouseEvent {
    defaultPrevented = false;
    constructor(type, init) { Object.assign(this, init, { type }); }
    preventDefault() { this.defaultPrevented = true; }
  }
  runInNewContext(implementation, {
    document, window, MouseEvent, H: { classList: { contains: () => false } }, App: { haptic: (type) => haptics.push(type) },
  });
  const touch = (x = 80, y = 106, id = 4) => ({ clientX: x, clientY: y, identifier: id });
  const send = (type, overrides = {}) => {
    const event = {
      target: element,
      touches: [touch()],
      isTrusted: true,
      defaultPrevented: false,
      stopped: false,
      preventDefault() { this.defaultPrevented = true; },
      stopPropagation() { this.stopped = true; },
      ...overrides,
    };
    events.get(type)?.fn(event);
    return event;
  };
  const flush = () => {
    for (const [id, timer] of timers) {
      timers.delete(id);
      timer.fn();
    }
  };
  return { events, timers, emitted, haptics, element, send, touch, flush,
    select: () => { selected = true; },
    expand: () => { open = true; },
    disable: () => { enabled = false; },
  };
}

for (const label of ["Действия с сообщением", "Message actions", "Хабарлама әрекеттері"]) {
  test(`existing ${label} menu gets one contextmenu at the touch anchor`, () => {
    const f = fixture({ label });
    assert.equal(f.send("touchstart").defaultPrevented, false);
    assert.deepEqual([...f.timers.values()].map((timer) => timer.delay), [420]);
    // Android may cancel pointer tracking before native text recognition; the
    // touch fallback still completes if no actual touch event was canceled.
    f.send("pointercancel");
    f.flush();
    assert.deepEqual(f.emitted.map(({ type, clientX, clientY }) => [type, clientX, clientY]), [["contextmenu", 80, 106]]);
    assert.deepEqual(f.haptics, ["heavy"]);
    const native = f.send("contextmenu");
    assert.ok(native.defaultPrevented && native.stopped);
  });
}

test("tap, swipe, multi-touch, scroll, visibility change and cancellation don't open actions", () => {
  for (const [type, overrides] of [
    ["touchend"], ["touchmove", (f) => ({ touches: [f.touch(96)] })],
    ["touchstart", (f) => ({ touches: [f.touch(), f.touch(100, 110, 8)] })],
    ["touchcancel"], ["scroll"], ["visibilitychange"], ["pagehide"],
  ]) {
    const f = fixture();
    f.send("touchstart");
    assert.equal(f.send(type, overrides?.(f)).defaultPrevented, false, type);
    f.flush();
    assert.equal(f.emitted.length, 0, type);
  }
});

test("inputs/links/images, unknown triggers, synthetic events, activated menu and native text selection keep their original behavior", () => {
  for (const setup of [{ skip: true }, { label: "Something else" }]) {
    const f = fixture(setup);
    f.send("touchstart");
    f.flush();
    assert.equal(f.emitted.length, 0);
  }
  const synthetic = fixture();
  synthetic.send("touchstart", { isTrusted: false });
  synthetic.flush();
  assert.equal(synthetic.emitted.length, 0);
  for (const state of ["expand", "select", "disable"]) {
    const f = fixture();
    f.send("touchstart");
    f[state]();
    f.flush();
    assert.equal(f.emitted.length, 0, state);
    assert.equal(f.send("contextmenu").defaultPrevented, false, state);
  }
});

test("no haptic when the site doesn't handle the event or reduce motion is enabled", () => {
  for (const setup of [{ consume: false }, { reduced: true }]) {
    const f = fixture(setup);
    f.send("touchstart");
    f.flush();
    assert.equal(f.emitted.length, 1);
    assert.equal(f.haptics.length, 0);
  }
});
