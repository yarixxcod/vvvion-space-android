// Only the capability-scoped bridge evaluates this factory. It never reads a
// network stream or passes chat content to Android.
function installTypingHaptics(nativeApi) {
  var KEY = "__vvTypingHapticsInstalled";
  var ROOT = "[data-chat-transcript]";
  var ACTIVE = "article.msg-live .vv-stream-answer";
  if (window[KEY] || !document.documentElement || !window.MutationObserver) return;
  window[KEY] = true;

  var target = null, length = 0, timer = null, lastPulse = -200;
  function clear() {
    if (timer !== null) clearTimeout(timer);
    target = null;
    timer = null;
    length = 0;
  }
  function visible(node) {
    var root = node.closest(ROOT);
    if (!root) return false;
    var rect = node.getBoundingClientRect(), clip = root.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0
      && rect.bottom > Math.max(0, clip.top) && rect.top < Math.min(window.innerHeight, clip.bottom);
  }
  function sample() {
    timer = null;
    if (document.hidden) { clear(); return; }
    var next = document.querySelector(ROOT + " " + ACTIVE);
    if (!next || !visible(next)) { clear(); return; }
    var size = (next.textContent || "").length;
    if (target !== next || size < length) { target = next; length = size; return; }
    var now = performance.now();
    if (size - length < 3 || now - lastPulse < 180) return;
    length = size;
    lastPulse = now;
    nativeApi.haptic("typing");
  }
  function schedule() {
    if (!document.hidden && timer === null) timer = setTimeout(sample, 90);
  }
  function inLiveAnswer(record) {
    var node = record.target.nodeType === 1 ? record.target : record.target.parentElement;
    if (!node) return false;
    if (target && (!target.isConnected || !target.closest("article.msg-live"))) return true;
    if (node.closest("article.msg-live")) return true;
    if (!node.closest(ROOT)) return false;
    if (record.type !== "childList") return false;
    for (var i = 0; i < record.addedNodes.length; i++) {
      var child = record.addedNodes[i];
      if (child.nodeType === 1 && (child.matches("article.msg-live") || child.querySelector("article.msg-live"))) return true;
    }
    return false;
  }
  var observer = new window.MutationObserver(function(records) {
    if (!document.hidden && records.some(inLiveAnswer)) schedule();
  });
  function observe() {
    clear();
    observer.disconnect();
    if (document.hidden) return;
    observer.observe(document.documentElement, { subtree: true, childList: true,
      characterData: true, attributes: true, attributeFilter: ["class"] });
    schedule();
  }
  document.addEventListener("visibilitychange", observe);
  window.addEventListener("pagehide", function() { observer.disconnect(); clear(); });
  window.addEventListener("pageshow", observe);
  observe();
}
