/**
 * WP DESIGN-FIX-1b (design check 2026-12-25, findings E-5, E-6, E-7, E-11,
 * E-12, E-13, E-14, E-15, plus the top scroll padding found by 1a): CSS pins
 * for text tones, line length and focus room. The contrast ratios are
 * computed from docs/design/tokens.json; geometry was measured in Chromium.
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
const { color } = JSON.parse(read("../../docs/design/tokens.json"));

/** Declarations of every rule in `css` whose selector list contains `sel`. */
function decls(css, sel) {
  return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
    .filter(([, list]) => list.split(",").some((s) => s.trim() === sel))
    .map(([, , body]) => body)
    .join(";");
}

const rgb = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const mix = (top, a, under) => top.map((v, i) => v * a + under[i] * (1 - a));
function ratio(a, b) {
  const lum = (c) => {
    const [r, g, bl] = c.map((v) => (v / 255 <= 0.04045 ? v / 255 / 12.92 : ((v / 255 + 0.055) / 1.055) ** 2.4));
    return 0.2126 * r + 0.7152 * g + 0.0722 * bl;
  };
  const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

test("E-5: every placeholder is --dim-2, 4.5:1 or more on the field's --bg, and no rule sets another tone", () => {
  assert.match(decls(theme, "::placeholder"), /color:var\(--dim-2\);\s*opacity:1/);
  assert.ok(ratio(rgb(color["dim-2"]), rgb(color.bg)) >= 4.5);
  assert.doesNotMatch(app + kit, /::placeholder/);
});

test("E-6: a notification's time stays 4.5:1 on the strongest point of the unread row's gradient", () => {
  assert.match(decls(app, ".notif .nwhen"), /color:var\(--dim\)/);
  const glow = /--accent-glow:rgba\((\d+),(\d+),(\d+),([.\d]+)\)/.exec(theme);
  const ground = mix(glow.slice(1, 4).map(Number), Number(glow[4]), rgb(color.surface));
  assert.ok(ratio(rgb(color.dim), ground) >= 4.5);
  assert.ok(ratio(rgb(color["dim-2"]), ground) < 4.5, "why it is not --dim-2");
});

test("E-7: the Filters count stays 4.5:1 on the hovered button", () => {
  assert.match(decls(kit, ".kit .fcount"), /color:var\(--dim\)/);
  assert.match(decls(kit, ".kit .btn:hover"), /background:var\(--raised-2\)/);
  assert.ok(ratio(rgb(color.dim), rgb(color["raised-2"])) >= 4.5);
});

test("E-11: the page tells the browser it is dark, so native controls are drawn dark", () => {
  assert.match(decls(theme, ":root"), /color-scheme:dark/);
});

test("E-12: running text is capped at a readable line; a narrower or centred hint keeps its own rule", () => {
  for (const sel of [".foot-note", ".lede"]) assert.match(decls(app, sel), /max-width:62ch/, sel);
  for (const sel of [".kit :where(p).hint", ".kit .sec-blurb"]) assert.match(decls(kit, sel), /max-width:62ch/, sel);
  // `:where` leaves the cap at (0,2,0), so the later `.dl-bulk-note` wins.
  assert.ok(kit.indexOf(".kit .dl-bulk-note{ max-width:44ch") > kit.indexOf(".kit :where(p).hint"));
  assert.match(decls(kit, ".kit .dl-history .rowlist > .hint"), /max-width:none; text-align:center/);
});

test("E-13: segments, tabs and the expert switch answer the pointer with --text; the selected ones keep their tone", () => {
  assert.match(decls(kit, ".kit .seg button:hover:not(:disabled)"), /color:var\(--text\)/);
  assert.match(decls(app, ".tab:hover"), /color:var\(--text\)/);
  assert.ok(app.indexOf('.tab[aria-selected="true"]') > app.indexOf(".tab:hover"), "equal specificity: the selected tab comes later");
  assert.match(decls(kit, '.kit.view-settings .exp:hover .sw:not([aria-checked="true"])::after'), /background:var\(--text\)/);
});

test("E-14: the two year fields share the row instead of a fixed width that cuts the placeholder", () => {
  const year = decls(kit, ".kit .lib-meta-year");
  assert.match(year, /flex:1 1 100px; min-width:0/);
  assert.doesNotMatch(year, /(^|[;\s])width:/);
});

test("E-15: the /kit page's grids may shrink below the 400px frame", () => {
  for (const sel of [".kit.kit-page", ".kit .kit-section"]) {
    assert.match(decls(kit, sel), /grid-template-columns:minmax\(0, 1fr\)/, sel);
  }
});

test("Shift+Tab: the root's top scroll padding is the topbar's height plus a gap", () => {
  assert.match(decls(app, ":root"), /scroll-padding-top:calc\(var\(--topbar-h\) \+ var\(--sp-3\) \+ env\(safe-area-inset-top, 0px\)\)/);
  const height = /--topbar-h:(\d+)px/.exec(decls(theme, ":root"));
  assert.ok(height, "--topbar-h on :root");
  const bar = decls(app, ".topbar");
  const padding = Number(/padding:(\d+)px var\(--sp-4\)/.exec(bar)[1]);
  const border = Number(/border-bottom:(\d+)px/.exec(bar)[1]);
  const bell = Number(/height:(\d+)px/.exec(decls(app, ".iconbtn"))[1]);
  assert.equal(Number(height[1]), bell + 2 * padding + border);
});
