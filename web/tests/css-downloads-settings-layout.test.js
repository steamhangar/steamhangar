/**
 * Downloads/Settings desktop layout (WP 4e.5, D-15) — structural CSS pins.
 *
 * The problem, `docs/PROJECT_PLAN.md`'s Phase 4e section: Downloads and
 * Settings were the last two views that "just stretch" — they inherited
 * `.view-root`'s BP-L width (`--w-wall`, 960-2000px, the Library grid's own
 * cap) with no content-shape review of their own. Both are, top to bottom,
 * ROWS (job cards, queue rows, history rows) or a linear FORM (label/input/
 * caption fields) — never tiles that benefit from more columns — so the fix
 * is a capped, centred reading column at `--w-text` (unchanged, 760px from
 * BP-M up), not a new token and not a multi-column arrangement. Full
 * per-view inventory and the reasons a multi-column/hybrid layout was
 * considered and rejected for each view live in `docs/WORKPACKAGES.md`'s
 * D-15 entry and in `css/app.css`'s own comment on the rule this file pins.
 *
 * Same posture as `css-layout-foundation.test.js`/`css-overlay-geometry.
 * test.js`: no jsdom/browser in `web/tests/` (see this directory's README),
 * so this is a structural/value pin over the CSS source text, not a real
 * layout measurement — self-contained parsing utilities, not imported from
 * either sibling file, matching this suite's existing per-file convention.
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.join(__dirname, "..");
const appCss = readFileSync(path.join(webDir, "css", "app.css"), "utf8");
const themeCss = readFileSync(path.join(webDir, "css", "theme.css"), "utf8");

function stripComments(css) {
  return css.replace(/\/\*[\s\S]*?\*\//g, "");
}

/** Same brace-balanced @media splitter css-layout-foundation.test.js/
 * css-overlay-geometry.test.js each carry their own copy of. */
function splitMedia(cssText) {
  const css = stripComments(cssText);
  let topLevel = "";
  const mediaBlocks = [];
  let i = 0;
  while (i < css.length) {
    const atIdx = css.indexOf("@media", i);
    if (atIdx === -1) {
      topLevel += css.slice(i);
      break;
    }
    topLevel += css.slice(i, atIdx);
    const openBrace = css.indexOf("{", atIdx);
    const header = css.slice(atIdx, openBrace + 1).trim();
    let depth = 1;
    let j = openBrace + 1;
    while (depth > 0 && j < css.length) {
      if (css[j] === "{") depth++;
      else if (css[j] === "}") depth--;
      j++;
    }
    mediaBlocks.push({ header, body: css.slice(openBrace + 1, j - 1) });
    i = j;
  }
  return { topLevel, mediaBlocks };
}

/** First top-level-selector rule body matching `selector` in `text`. */
function ruleBody(text, selector) {
  const idx = text.indexOf(selector + "{");
  if (idx === -1) return null;
  const openBrace = idx + selector.length;
  let depth = 1;
  let j = openBrace + 1;
  while (depth > 0 && j < text.length) {
    if (text[j] === "{") depth++;
    else if (text[j] === "}") depth--;
    j++;
  }
  return text.slice(openBrace + 1, j - 1);
}

const { topLevel: appTop, mediaBlocks: appMedia } = splitMedia(appCss);
const { topLevel: themeTop } = splitMedia(themeCss);
const codeOnlyAll = stripComments(themeCss) + "\n" + stripComments(appCss);

function findMediaBlock(minWidthPx) {
  return appMedia.find((b) => new RegExp(`min-width:\\s*${minWidthPx}px`).test(b.header) && !/and/.test(b.header));
}
const bpL = findMediaBlock(1024);
const bpXl = findMediaBlock(1800);

// ---------------------------------------------------------------------
// 1. The layout exists, lives in the BP-L block, and is derived from the
// live --w-text token (never a re-typed literal) — the brief's own pin:
// "each view's BP-L layout exists and is derived from the live tokens
// (mutation: revert the layout block -> dies by name)".
// ---------------------------------------------------------------------

test("BP-L (min-width:1024px) exists and gives .view-downloads/.view-settings their own capped, centred column", () => {
  assert.ok(bpL, "no bare min-width:1024px block found — did the breakpoint move or get renamed?");
  const body = ruleBody(bpL.body, ".view-downloads, .view-settings, .view-clients");
  assert.ok(
    body,
    "no '.view-downloads, .view-settings, .view-clients{...}' rule found in the BP-L block — this is the WP 4e.5 layout itself; reverting/deleting it must fail exactly this test",
  );
  assert.match(body, /max-width:\s*var\(--w-page\)/, "must reference the live --w-page token (LAYOUT-1), never a re-typed literal");
  assert.match(body, /margin:\s*0\s+auto\b/, "must self-centre (margin:0 auto) — without it the capped column would hug the left edge of .view-root's own, wider box instead of sitting centred inside it");
  assert.equal(/\b\d+px\b/.test(body), false, "the rule must contain no bare px literal at all — width comes ONLY from --w-page, not a hand-typed number that could drift from it");
});

test(".view-library is deliberately excluded from the capped-column rule — it still needs --w-wall for its own auto-fill tile grid", () => {
  const body = ruleBody(bpL.body, ".view-downloads, .view-settings, .view-clients");
  assert.ok(body);
  assert.equal(/view-library/.test(bpL.body.slice(bpL.body.indexOf(".view-downloads, .view-settings, .view-clients"), bpL.body.indexOf(".view-downloads, .view-settings, .view-clients") + 200)), false);
  // WP WEB-FIX-UPD-VIS removed .view-library's own BP-L grid (the toolbar
  // row is `.lib-bar`'s flexbox now, css-layout-foundation.test.js); the
  // library still must not appear in this capped-column list anywhere.
  assert.equal(/\.view-library\b/.test(body), false);
});

// ---------------------------------------------------------------------
// 2. --w-text stays FLAT past BP-M (the whole reason it, not --w-wall, was
// picked for this cap) — mutation-protects against a future BP-L/BP-XL
// redefinition silently widening Downloads/Settings again without anyone
// touching THIS rule at all.
// ---------------------------------------------------------------------

test("--w-text has exactly two assignments anywhere (theme.css :root base, app.css BP-M) — never redeclared at BP-L or BP-XL", () => {
  const assignments = [...codeOnlyAll.matchAll(/--w-text\s*:\s*([^;]+);/g)].map((m) => m[1].trim());
  assert.equal(
    assignments.length,
    2,
    `expected exactly 2 --w-text assignments (:root base, BP-M), found ${assignments.length}: ${JSON.stringify(assignments)} — a third assignment inside BP-L/BP-XL would silently change Downloads'/Settings' own cap without touching their rule at all`,
  );
  assert.equal(assignments[0], "960px");
  assert.equal(assignments[1], "760px");
});

test("theme.css's :root base --w-text is 960px, unaffected by this WP (sanity: the token itself was not touched, only its consumer)", () => {
  assert.match(themeTop, /--w-text:\s*960px/);
});

test("BP-XL (min-width:1800px) does not touch --w-text or .view-downloads/.view-settings — the cap must not widen past BP-L", () => {
  assert.ok(bpXl, "no bare min-width:1800px block found");
  assert.equal(/--w-text/.test(bpXl.body), false, "BP-XL must not redeclare --w-text");
  assert.equal(/view-downloads|view-settings/.test(bpXl.body), false, "BP-XL must not add its own override for either view");
});

// ---------------------------------------------------------------------
// 3. No cascade tie was created: nothing else in app.css targets
// `.view-downloads`/`.view-settings` at all, anywhere — the new rule is the
// ONLY declaration touching either class, so there is nothing for it to
// tie with. A future second rule touching either class should have to
// walk through (and update) this assertion deliberately, not land silently
// alongside an existing max-width/margin pair.
// ---------------------------------------------------------------------

test("no cascade tie: .view-downloads is referenced exactly twice in app.css (the BP-L cap and the DOWNLOADS-2 BP-M wide page)", () => {
  const dlCount = (codeOnlyAll.match(/\.view-downloads\b/g) || []).length;
  assert.equal(dlCount, 2, `".view-downloads" appears ${dlCount} times in theme.css+app.css — expected exactly 2 (the BP-L capped-column selector and the BP-M :has() rule of WP DOWNLOADS-2); a third occurrence means some other rule now also targets it and needs a deliberate cascade review`);
});

test("WP DOWNLOADS-2: at BP-M only Downloads leaves the 760px column (a deliberate LAYOUT-1 departure), via --w-page", () => {
  const bpM = findMediaBlock(720);
  assert.ok(bpM, "no bare min-width:720px block found");
  const body = ruleBody(bpM.body, ".view-root:has(> .view-downloads)");
  assert.ok(body, "no '.view-root:has(> .view-downloads){...}' rule in the BP-M block");
  assert.match(body, /max-width:\s*var\(--w-page\)/);
  // The rule names Downloads only: no other view is widened at BP-M.
  const hasRules = [...bpM.body.matchAll(/([^{}]*:has\([^)]*\)[^{}]*)\{/g)].map((m) => m[1].trim());
  assert.deepEqual(hasRules, [".view-root:has(> .view-downloads)"]);
  assert.equal(/view-(settings|clients|library)/.test(bpM.body), false, "BP-M must not widen any other view");
});

test("no cascade tie: .view-settings is referenced exactly once in app.css — nothing else sets max-width/margin on the bare class", () => {
  // WP SETTINGS-2 removed the old `.view-settings h4.sec:first-of-type`
  // descendant rule (the page has no h4.sec any more); the page's own kit
  // rules live in kit.css under `.kit.view-settings` and set neither
  // max-width nor margin on the section.
  const stCount = (codeOnlyAll.match(/\.view-settings\b/g) || []).length;
  assert.equal(
    stCount,
    1,
    `".view-settings" appears ${stCount} times in theme.css+app.css — expected exactly 1 (this WP's own selector); a second occurrence means some other rule now ALSO targets it and needs a deliberate cascade review`,
  );
});

// ---------------------------------------------------------------------
// 4. Mobile/base rules for the actual Downloads/Settings content — a
// representative cross-section of the inventory named in app.css's own
// comment — keep every pre-WP property value (same naming convention as
// css-overlay-geometry.test.js's "keeps every pre-WP property value" pins:
// this proves the SHAPE this WP reasoned about is still exactly what
// shipped before it, not that the files are byte-identical end to end).
// ---------------------------------------------------------------------

test("base .dl-head/.dl-sub keep every pre-WP property value", () => {
  const headBody = ruleBody(appTop, ".dl-head");
  assert.ok(headBody, ".dl-head rule not found at top level");
  assert.match(headBody, /margin-bottom:\s*2px/);
  const subBody = ruleBody(appTop, ".dl-sub");
  assert.ok(subBody, ".dl-sub rule not found at top level");
  assert.match(subBody, /font-size:\s*11px/);
});

test("base .jobcard/.jobtop keep every pre-WP property value (the Active/Paused card shape)", () => {
  const cardBody = ruleBody(appTop, ".jobcard");
  assert.ok(cardBody, ".jobcard rule not found at top level");
  assert.match(cardBody, /border-radius:\s*var\(--r-m\)/);
  assert.match(cardBody, /padding:\s*var\(--sp-3\)/); // 12px (DESIGN-NITS-1: written as a token)
  const topBody = ruleBody(appTop, ".jobtop");
  assert.ok(topBody, ".jobtop rule not found at top level");
  assert.match(topBody, /display:\s*flex/);
  assert.match(topBody, /justify-content:\s*space-between/, "the header row must still spread name/badge apart — this WP caps the COLUMN, not this row's own internal layout");
});

test("WP DOWNLOADS-2: the Queue and History row shapes moved from app.css to kit.css (scoped under .kit)", () => {
  // The old app.css rules are gone (no second copy that could tie or drift).
  assert.equal(ruleBody(appTop, ".qrow"), null, "app.css still has a .qrow rule");
  assert.equal(ruleBody(appTop, ".hrow"), null, "app.css still has a .hrow rule");
  assert.equal(/\.hrow\b|\.qrow\b/.test(stripComments(appCss)), false, "app.css still styles .hrow/.qrow");
  const kitCss = stripComments(readFileSync(path.join(webDir, "css", "kit.css"), "utf8"));
  // Queue row = the kit attention row (.jr grid) + the grip/name lead.
  assert.match(ruleBody(kitCss, ".kit .jr") ?? "", /grid-template-columns:\s*minmax\(0,\s*1fr\)\s+auto\s+72px/);
  assert.match(ruleBody(kitCss, ".kit .qrow .qlead") ?? "", /display:\s*flex/);
  // History row = a full-width button; its panel hangs under it.
  const hrow = ruleBody(kitCss, ".kit .hrow") ?? "";
  assert.match(hrow, /display:\s*flex/);
  assert.match(hrow, /width:\s*100%/);
  assert.match(ruleBody(kitCss, ".kit .hpanel") ?? "", /border-top:\s*0/);
});

test("base .field/.srow keep every pre-WP property value (the Settings form shape)", () => {
  const fieldBody = ruleBody(appTop, ".field");
  assert.ok(fieldBody, ".field rule not found at top level");
  assert.match(fieldBody, /margin-bottom:\s*11px/);
  const srowBody = ruleBody(appTop, ".srow");
  assert.ok(srowBody, ".srow rule not found at top level");
  assert.match(srowBody, /display:\s*flex/);
  assert.match(srowBody, /border-radius:\s*var\(--r-m\)/);
});

test("the capped-column rule exists ONLY inside the BP-L block, never at the top level", () => {
  // This checks specifically for the WP 4e.5 selector pair, not any
  // reference to either class.
  assert.equal(appTop.includes(".view-downloads, .view-settings, .view-clients{"), false, "the capped-column selector must not exist outside @media — the base/mobile column width for both views is unaffected by this WP, exactly as before");
});

test("--w-page (LAYOUT-1) is declared once, as 1400px, in theme.css and never redeclared in any breakpoint", () => {
  const assignments = [...codeOnlyAll.matchAll(/--w-page\s*:\s*([^;]+);/g)].map((m) => m[1].trim());
  assert.deepEqual(assignments, ["1400px"]);
  assert.match(themeTop, /--w-page:\s*1400px/);
  assert.equal(/--w-page/.test(bpXl.body), false, "BP-XL must not redeclare --w-page");
  const wall = ruleBody(bpL.body, ".view-root");
  assert.ok(wall && /max-width:\s*var\(--w-wall\)/.test(wall), "Library/.view-root keeps --w-wall");
});

// CLIENTS-4 replaces CLIENTS-2's auto-fill card grid: one card per row
// (operator decision 2026-10-17), three zones that stack by CONTAINER width.
test("CLIENTS-4: one card per row; the card's three zones stack under 806px / tighten at 460px container width", () => {
  const kitCss = stripComments(readFileSync(path.join(webDir, "css", "kit.css"), "utf8"));
  assert.equal(/\.cl-list\s*\{/.test(stripComments(appCss)), false, "the CLIENTS-2 auto-fill .cl-list rule is gone");
  const list = kitCss.match(/\.kit \.ccards\{([^}]*)\}/);
  assert.ok(list, "no .kit .ccards rule");
  assert.match(list[1], /container-type:\s*inline-size/, "the list is the container the zones query");
  assert.match(list[1], /display:\s*grid/);
  assert.equal(/grid-template-columns/.test(list[1]), false, "a single column: no auto-fill/auto-fit tracks");
  const card = kitCss.match(/\.kit \.ccard\{([^}]*)\}/);
  assert.ok(card, "no .kit .ccard rule");
  assert.match(card[1], /grid-template-columns:\s*minmax\(260px,\s*1\.1fr\)\s*minmax\(220px,\s*1fr\)\s*minmax\(220px,\s*1fr\)/, "three zones per kit.html");
  const stack = kitCss.match(/@container \(width < 806px\)\{([\s\S]*?)\n\}/);
  assert.ok(stack, "no 806px container query");
  assert.match(stack[1], /\.kit \.ccard\{\s*grid-template-columns:\s*1fr;/, "zones stack below 806px");
  const c460 = kitCss.match(/@container \(max-width:\s*460px\)\{([\s\S]*?)\n\}/);
  assert.ok(c460, "no 460px container query");
  assert.match(c460[1], /\.kit \.ccard \.cf \.acts\{[^}]*width:\s*100%/);
  const kitMedia = splitMedia(kitCss).mediaBlocks.filter((b) => /\.ccard/.test(b.body));
  assert.deepEqual(kitMedia, [], "no viewport media query for the card");
});

// CCARD-FIT-1: with the switch at 700px the card stayed 806px wide on a list
// of 701-805px, and the footer's "Remove agent" was cut off the page.
test("CCARD-FIT-1: the client card gets three columns exactly where they fit: minimums + gaps + padding + border", () => {
  const kitCss = stripComments(readFileSync(path.join(webDir, "css", "kit.css"), "utf8"));
  const px = (value) => {
    const token = value.match(/^var\((--[\w-]+)\)$/);
    const literal = token ? themeTop.match(new RegExp(`${token[1]}\\s*:\\s*([^;]+);`))?.[1].trim() : value;
    const m = literal?.match(/^(\d+(?:\.\d+)?)px$/);
    assert.ok(m, `not a px length: ${value}`);
    return Number(m[1]);
  };
  const decls = Object.fromEntries((ruleBody(kitCss, ".kit .ccard") ?? "").split(";").filter((d) => d.includes(":"))
    .map((d) => [d.slice(0, d.indexOf(":")).trim(), d.slice(d.indexOf(":") + 1).trim()]));
  const minimums = [...decls["grid-template-columns"].matchAll(/minmax\(([^,]+),/g)].map((m) => px(m[1].trim()));
  assert.equal(minimums.length, 3, "three minmax() columns");
  const columnGap = px(decls.gap.split(/\s+/)[1]);
  const sidePadding = px(decls.padding.split(/\s+/)[1]);
  const border = px(decls.border.split(/\s+/)[0]);
  const needed = minimums.reduce((a, b) => a + b, 0) + 2 * columnGap + 2 * sidePadding + 2 * border;
  const stacked = [...kitCss.matchAll(/@container \(width < (\d+)px\)\{\s*\.kit \.ccard\{\s*grid-template-columns:\s*1fr;/g)];
  assert.equal(stacked.length, 1, "one container query stacks the zones");
  assert.equal(Number(stacked[0][1]), needed, "the stacking threshold is the width the three columns need");
});
