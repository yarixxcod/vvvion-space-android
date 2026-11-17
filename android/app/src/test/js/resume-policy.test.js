/* Run by ResumeBarTest (node): the pure resume-bar policy from vv-bridge.js. Exit code != 0 on failure. */
'use strict';
const fs = require('fs'), assert = require('assert');
const src = fs.readFileSync(process.argv[2], 'utf8');
const a = src.indexOf('/* RESUME-POLICY-BEGIN'), b = src.indexOf('/* RESUME-POLICY-END */');
assert(a > 0 && b > a, 'policy markers missing');
const RS = new Function(src.slice(a, b) + '\nreturn RS;')();
const saved = { has: true, count: 3, index: 1, id: 'https://vvvion.space/api/disk/7', title: 'NERVOUS SYSTEM (feat. X)', artist: 'A', positionMs: 61000, savedAt: 1700 };
const idle = { available: true, active: false, playing: false };
const ctx = (o) => Object.assign({ path: '/c/messages', online: true, shownThisLaunch: false, dismissedKey: '' }, o || {});
// shown in the normal case (AI chat, nothing playing)
assert.strictEqual(RS.allowed(saved, idle, ctx()), true);
assert.strictEqual(RS.allowed(saved, idle, ctx({ path: '/chat/abc' })), true);
// invalid saved state
for (const s of [null, {}, { has: false, title: 'x', id: 'y' }, Object.assign({}, saved, { title: '  ' }), Object.assign({}, saved, { id: '', count: 0 })])
  assert.strictEqual(RS.allowed(s, idle, ctx()), false, JSON.stringify(s));
// something already loaded or playing
assert.strictEqual(RS.allowed(saved, { active: true }, ctx()), false);
assert.strictEqual(RS.allowed(saved, { active: false, playing: true }, ctx()), false);
// at most once per launch
assert.strictEqual(RS.allowed(saved, idle, ctx({ shownThisLaunch: true })), false);
// dismissed for this track -> never again; a newer save (or another track) may show again
assert.strictEqual(RS.allowed(saved, idle, ctx({ dismissedKey: RS.key(saved) })), false);
assert.strictEqual(RS.allowed(Object.assign({}, saved, { savedAt: 1800 }), idle, ctx({ dismissedKey: RS.key(saved) })), true);
assert.strictEqual(RS.allowed(Object.assign({}, saved, { id: 'other' }), idle, ctx({ dismissedKey: RS.key(saved) })), true);
assert.strictEqual(RS.key({ has: false }), '');
// screens where it cannot work
assert.strictEqual(RS.allowed(saved, idle, ctx({ online: false })), false);
assert.strictEqual(RS.allowed(saved, idle, ctx({ path: '/login' })), false);
assert.strictEqual(RS.allowed(saved, idle, ctx({ path: '/login/' })), false);
assert.strictEqual(RS.allowed(saved, idle, ctx({ path: '/loginx' })), true);
// the site's three languages
assert(RS.isBar('Продолжить: NERVOUS SYSTEM (feat.'));
assert(RS.isBar('Continue: x')); assert(RS.isBar('Жалғастыру: x'));
assert(!RS.isBar('Продолжить чтение')); assert(!RS.isBar('')); assert(!RS.isBar(null));
// swipe: horizontal and far enough
assert(RS.swipeOut(150, 10, 360)); assert(RS.swipeOut(-150, 0, 360));
assert(!RS.swipeOut(40, 0, 360)); assert(!RS.swipeOut(120, 110, 360)); assert(!RS.swipeOut(100, 0, 400));
// position: above the composer, above the keyboard, never at 0
assert.strictEqual(RS.bottom(800, 700, 0, 8), 108);
assert.strictEqual(RS.bottom(800, 0, 0, 8), 12);
assert.strictEqual(RS.bottom(800, 0, 300, 8), 308);
assert.strictEqual(RS.bottom(800, 900, 0, 8), 12);
assert.strictEqual(RS.AUTO_HIDE_MS, 8000);
console.log('resume-policy: ok');
