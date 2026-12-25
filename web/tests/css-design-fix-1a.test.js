/**
 * WP DESIGN-FIX-1a (design check 2026-12-25, findings E-1, E-2, E-8, E-9,
 * E-10): CSS pins for popover anchors, touch hit areas and focus. node has
 * no layout engine, so the geometry itself was measured in Chromium; these
 * pins keep the load-bearing declarations from silently disappearing. The
 * popover's look is held by the web-shot case `library-filters-400`.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const read = (p) => readFileSync(new URL(p, import.meta.url), "utf8");
const strip = (css) => css.replace(/\/\*[\s\S]*?\*\//g, "");
const kit = strip(read("../css/kit.css"));
const app = strip(read("../css/app.css"));

/** Bodies of every `<prelude>{ ... }` block, brace-balanced. */
function blocks(css, prelude) {
  const out = [];
  for (let at = css.indexOf(`${prelude}{`); at >= 0; at = css.indexOf(`${prelude}{`, at + 1)) {
    const open = css.indexOf("{", at);
    let depth = 0;
    for (let i = open; i < css.length; i += 1) {
      if (css[i] === "{") depth += 1;
      else if (css[i] === "}" && (depth -= 1) === 0) { out.push(css.slice(open + 1, i)); break; }
    }
  }
  return out;
}

/** Declarations of the rules in `css` whose selector list contains `sel`. */
function decls(css, sel) {
  return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
    .filter(([, list]) => list.split(",").some((s) => s.trim() === sel))
    .map(([, , body]) => body)
    .join(";");
}

const RING = /outline:2px solid var\(--accent\); outline-offset:2px/;

test("E-1: on a phone the Filters popover and the update menu hang on the full row, not on their button", () => {
  const phone = blocks(kit, "@container lib (max-width:560px)").join("\n");
  assert.ok(phone, "the Library's phone container block");
  for (const sel of [".kit .lib-filtersbtn", ".kit .lib-split"]) assert.match(decls(phone, sel), /position:static/, sel);
  for (const sel of [".kit .lib-tools", ".kit .lib-head"]) assert.match(decls(phone, sel), /position:relative/, sel);
  assert.match(decls(phone, ".kit .lib-meta.pop"), /left:0; right:auto/);
  // DESIGN-NITS-2: from 441px a fixed inset lines it up with the button. It
  // is still placed on the row, and inset + width fit the narrowest one.
  const [, min, body] = /@container lib \(min-width:(\d+)px\) and \(max-width:560px\)\{([^}]*\})/.exec(kit);
  const inset = /^\s*\.kit \.lib-meta\.pop\{ left:(\d+)px; \}$/.exec(body);
  assert.ok(inset, "only the inset changes there");
  const width = /width:(\d+)px/.exec(decls(kit, ".kit .lib-meta.pop"));
  assert.ok(Number(inset[1]) + Number(width[1]) <= Number(min));
  // The popover never outgrows that row.
  assert.match(decls(kit, ".kit .lib-meta.pop"), /max-width:calc\(100cqi - 2 \* var\(--sp-2\)\)/);
});

test("E-2: the search field's touch extender lies behind the field's own controls, and Clear search is 44px", () => {
  const [coarse] = blocks(kit, "@media (pointer:coarse)");
  assert.match(decls(coarse, ".kit .lib-search::after"), /position:absolute/, "the extender exists");
  assert.match(decls(coarse, ".kit .lib-search::after"), /z-index:-1/);
  assert.match(decls(coarse, ".kit .lib-search"), /isolation:isolate/, "without it the -1 drops behind the page");
  assert.match(decls(coarse, ".kit .lib-search .qx"), /width:var\(--hit\); height:var\(--hit\)/);
});

test("E-8: the root always keeps focus above the bottom nav; the save-bar rule still wins while the bar is up", () => {
  // The same declaration at top level, not inside a media block.
  let top = app;
  for (const m of new Set(app.match(/@(?:media|container|supports)[^{]*(?=\{)/g))) {
    for (const body of blocks(app, m)) top = top.replace(body, "");
  }
  assert.match(decls(top, ":root"), /scroll-padding-bottom:calc\(var\(--nav-h\) \+ var\(--sp-3\) \+ env\(safe-area-inset-bottom, 0px\)\)/);
  assert.match(decls(top, ":root:has(.savebar-up)"), /scroll-padding-bottom:calc\(var\(--savebar-h\)/);
});

test("E-9: search, sort and .inp fields draw the 2px accent ring while their control is :focus-visible", () => {
  assert.match(decls(app, ".search:has(input:focus-visible)"), RING);
  assert.match(decls(app, ".inp:has(input:focus-visible)"), RING);
  assert.match(decls(app, "input.inp.txt:focus-visible"), RING);
  assert.match(decls(kit, ".kit .sortg:has(select:focus-visible)"), RING);
  // The onboarding steps scroll: without the side padding the box clips
  // the ring of its full-width fields.
  assert.match(decls(app, ".onb .rest"), /padding-inline:var\(--sp-1\); margin-inline:calc\(-1 \* var\(--sp-1\)\)/);
});

test("E-10: bell, banner buttons and the key field's eye are 44px targets, on touch only", () => {
  const [coarse] = blocks(app, "@media (pointer:coarse)");
  for (const sel of [".topbar .iconbtn::after", ".banner .acts button::after", ".banner .banner-x::after"]) {
    const d = decls(coarse, sel);
    assert.match(d, /content:""; position:absolute/, sel);
    assert.match(d, /top:calc\(50% - var\(--hit\) \/ 2\); bottom:calc\(50% - var\(--hit\) \/ 2\)/, sel);
    assert.match(d, /left:min\(0px, calc\(50% - var\(--hit\) \/ 2\)\)/, sel);
  }
  // Each extender needs its button as the containing block.
  assert.match(decls(app, ".topbar .iconbtn"), /position:relative/);
  for (const sel of [".banner .acts button", ".banner .banner-x"]) assert.match(decls(coarse, sel), /position:relative/, sel);
  assert.match(decls(coarse, ".inp button"), /width:var\(--hit\); height:var\(--hit\)/);
  assert.doesNotMatch(decls(app.replace(coarse, ""), ".inp button"), /var\(--hit\)/);
});
