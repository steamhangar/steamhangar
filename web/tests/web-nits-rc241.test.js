/**
 * WP WEB-NITS-RC241: CSS pins for the layout nits (CCARD-LOADING-1, TOAST-WIDTH-1,
 * DESIGN-NITS-2, DESIGN-NITS-3). The geometry was measured in Chromium; the
 * behaviour half is in library-owned-wiring, downloads-state-truth,
 * clients-sheet-loading and job-card-design.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const read = (p) => readFileSync(new URL(p, import.meta.url), "utf8");
const strip = (css) => css.replace(/\/\*[\s\S]*?\*\//g, "");
const theme = strip(read("../css/theme.css"));
const kit = strip(read("../css/kit.css"));
const app = strip(read("../css/app.css"));

/** Declarations of every rule in `css` whose selector list contains `sel`. */
function decls(css, sel) {
  return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
    .filter(([, list]) => list.split(",").some((s) => s.trim() === sel))
    .map(([, , body]) => body)
    .join(";");
}
const px = (css, name) => Number(new RegExp(`--${name}:(\\d+)px`).exec(css)[1]);

test("CCARD-LOADING-1: the speed wraps under the title at doubled text, and stays beside it at 100 % in the narrowest box", () => {
  assert.match(decls(kit, ".kit .ccard .now"), /flex-wrap:wrap/);
  const basis = /flex:1 1 (\d+)em; min-width:0/.exec(decls(kit, ".kit .ccard .now > div"));
  assert.ok(basis, "the title's minimum in em");
  // 16px body text; the speed is --fs-4 mono, 0.6em a character.
  const need = (scale) => (Number(basis[1]) * 16 + 11 * 0.6 * px(theme, "fs-4")) * scale + 10; // "1234.5 MB/s"
  const room = (box) => box - 2 * px(theme, "sp-3") - 2;
  assert.ok(need(1) <= room(220), `${need(1)}px fits the 220px zone`);
  assert.ok(need(2) > room(259), "doubled text wraps in the zone of a 908px card");
  // The kit reference has the same rule.
  const ref = read("../../docs/design/rc20/kit.html");
  assert.match(ref, /\.now\{[^}]*flex-wrap:wrap/);
  assert.match(ref, new RegExp(`\\.now>div\\{flex:1 1 ${basis[1]}em;min-width:0\\}`));
});

test("TOAST-WIDTH-1: a long toast may use its whole max-width, not only the half right of left:50%", () => {
  const toast = decls(theme, ".toast");
  assert.match(toast, /left:50%/);
  assert.match(toast, /width:max-content; min-width:220px; max-width:min\(480px, calc\(100% - var\(--sp-7\)\)\)/);
});

test("DESIGN-NITS-2: onboarding's buttons and fields are 44px targets, on touch only", () => {
  const at = app.indexOf("@media (pointer:coarse){");
  const coarse = app.slice(at, app.indexOf("\n}", at));
  const rest = app.replace(coarse, "");
  assert.match(decls(coarse, ".onb .btn"), /position:relative; min-height:var\(--ctl-h\)/);
  assert.match(decls(coarse, ".onb .btn::after"), /top:calc\(50% - var\(--hit\) \/ 2\); bottom:calc\(50% - var\(--hit\) \/ 2\)/);
  for (const sel of [".onb input.inp.txt", ".onb .skiplink"]) assert.match(decls(coarse, sel), /min-height:var\(--hit\)/, sel);
  // The key field's frame does not focus its input, so the input fills it.
  assert.match(decls(coarse, ".onb div.inp"), /padding-block:0/);
  assert.match(decls(coarse, ".onb div.inp input"), /min-height:calc\(var\(--hit\) - 2px\)/);
  assert.equal(decls(rest, ".onb .btn") + decls(rest, ".onb .skiplink"), "");
});

test("DESIGN-NITS-2: in select mode focus stops above the bulk bar", () => {
  assert.match(
    decls(app, ":root:has(body.selecting)"),
    /scroll-padding-bottom:calc\(var\(--bulk-h\) \+ var\(--bulk-gap\) \* 2 \+ var\(--nav-h\) \+ env\(safe-area-inset-bottom, 0px\)\)/,
  );
});

test("DESIGN-NITS-3: the Settings side nav sticks below the topbar", () => {
  assert.match(decls(app, ".topbar"), /position:sticky/);
  assert.match(decls(kit, ".kit.view-settings .snav"), /top:calc\(var\(--topbar-h\) \+ var\(--sp-4\) \+ env\(safe-area-inset-top, 0px\)\)/);
});
