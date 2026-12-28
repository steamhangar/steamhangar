/**
 * WP RN2-8: the logo in the tab, the top bar and the onboarding.
 *
 * That every place shows the same proposal is pinned in
 * api/tests/test_rn2_8_logo.py; how the files are served in
 * api/tests/test_webui.py.
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const webDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const read = (...parts) => readFileSync(path.join(webDir, ...parts), "utf8");
const indexHtml = read("index.html");
const onboardingJs = read("js", "onboarding.js");

test("the favicon is an SVG file under web/", () => {
  const link = /<link rel="icon" href="([^"]+)" type="image\/svg\+xml"/.exec(indexHtml);
  assert.ok(link, 'no <link rel="icon"> in index.html');
  assert.ok(existsSync(path.join(webDir, link[1])), link[1]);
});

test("the top bar mark is an existing file, has fixed dimensions and is hidden from screen readers", () => {
  const img = /<img class="brand-mark"[^>]*>\s*<span class="brand">/.exec(indexHtml);
  assert.ok(img, "the mark must stand right before the name");
  assert.match(img[0], / alt=""/);
  assert.match(img[0], / width="24" height="24"/);
  assert.ok(existsSync(path.join(webDir, / src="([^"]+)"/.exec(img[0])[1])));
});

test("the onboarding mark is an existing file with an empty alt", () => {
  assert.match(onboardingJs, /mark\.setAttribute\("alt", ""\)/);
  const src = /mark\.setAttribute\("src", "([^"]+)"\)/.exec(onboardingJs);
  assert.ok(src, "no src on the onboarding mark");
  assert.ok(existsSync(path.join(webDir, src[1])), src[1]);
});

test("the logo files hold no script and no outside reference", () => {
  for (const name of ["icon.svg", "icon-dark.svg"]) {
    const svg = read("img", name).replace('xmlns="http://www.w3.org/2000/svg"', "");
    assert.doesNotMatch(svg, /<script|\son\w+\s*=|@import|href|url\(|https?:/i, name);
  }
});
