# GameHangar logo: briefing and three proposals

Package RN2-7 of v0.2.0 (`docs/planning/v0.2.0.md`, section 3.6). Proposal 1
is built in by RN2-8; the operator picks later, and another pick only swaps
files (LOGO-2).

## Briefing

**Idea.** GameHangar is a LAN cache for games on a home server. The games are
parked at home, ready to go. The logo shows a hangar with something in it, not
a cloud, a download arrow or a gamepad.

**Audience.** People who run a home server. The mark sits among many small
icons in a browser tab bar or a dashboard, so the outline has to do the work.

**Where it is used**

| Use | File |
| --- | --- |
| Browser tab (favicon) | `icon.svg` |
| Web sidebar and top bar (the web UI is dark only) | `icon-dark.svg` or `wordmark-dark.svg` |
| Android launcher and themed icon | paths of `icon-dark.svg` and `icon-mono.svg`, see below |
| Repo README | `header-light.svg` and `header-dark.svg` |
| Print, stickers, one-colour contexts | `*-mono.svg` |

**Constraints**
- Colours only from [`tokens.json`](../tokens.json); no gradients or effects.
- Nothing close to the logo of a game platform or console maker.
- Readable at 16 px, icon shapes at least 3:1 on their ground.
- Plain SVG: no script, no external reference, no embedded raster, no font.

## The three proposals

| | 1 Arch and ship | 2 G bay | 3 Cartridge gate |
| --- | --- | --- | --- |
| Folder | [`1-arch-ship`](1-arch-ship/) | [`2-g-bay`](2-g-bay/) | [`3-cartridge-gate`](3-cartridge-gate/) |
| Idea | Barrel-roof hangar, a pixel ship parked inside | The letter G as a hangar: round roof, flat floor, open side | A game cartridge whose lower edge is a hangar gate |
| Wordmark | Icon next to the name | The icon is the G of the name | Icon next to the name in two lines |
| Header | A row of hangars on one ground line: two occupied, one free | Large name | Icon and name |
| Says "hangar" | yes, at once | only once explained | partly, can read as a gate or a building |
| Says "game" | yes, the ship | no | yes at 48 px, weak at 16 px |
| At 16 px | clear | clearest | readable, the parked tile is 2 px wide |
| Android safe zone | fits, wide shape | fits | fits, but tall and small in the circle |
| Weak point | an arch is a common shape; the ship makes it ours | a bold G is generic next to other G logos | busiest shape |

**Proposal 1 is the recommendation**: it is the only one that says both halves
of the name without text, its outline survives at 16 px, and one drawing
covers the favicon, the launcher and the one-colour version.

None of the three was checked against a trademark register.

## Files and variants

Every folder holds `icon`, `wordmark` and `header`, each in four variants:

| Variant | Ground | How it works |
| --- | --- | --- |
| `X.svg` | follows the system | light colours, switched by `prefers-color-scheme` inside the file |
| `X-light.svg` | light | fixed colours |
| `X-dark.svg` | dark | fixed colours |
| `X-mono.svg` | any | one colour, `currentColor`: black as an image, the text colour when inlined |

All grounds are transparent.

- **Favicon: use `icon.svg`.** If a browser or a content security policy drops
  the `<style>` in the file, the light version is shown.
- **GitHub: use the separate files with `<picture>`.** The query inside an SVG
  follows the system setting, not the theme chosen on GitHub:

  ```html
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/design/logo/1-arch-ship/header-dark.svg">
    <img alt="GameHangar: self-hosted LAN cache for your games" src="docs/design/logo/1-arch-ship/header-light.svg">
  </picture>
  ```

- **Web UI: use the `-dark` files.** It is dark whatever the system says, and
  its policy forbids inline `<style>`, so do not paste `X.svg` into the HTML.
- In light use, mark 1 is a filled hangar with an aqua ship, because aqua on
  white is only 1.76:1. In dark and one-colour use it is an open arch.
- Keep free space of an eighth of the icon width around the mark. The icon
  file of proposal 1 fills its box from side to side to stay on the 16 px grid.

## Android adaptive icon (proposal 1)

Canvas 108 x 108, background `bg` `#081113`. Put the paths of `icon-dark.svg`
into a group with `scaleX` and `scaleY` 1.75, `translateX` 26, `translateY`
20.75. The farthest point is then 32.1 from the centre, inside the safe circle
(radius 33). The monochrome layer uses the path of `icon-mono.svg` with the
same group.

## Swapping the logo (LOGO-2)

Proposal 1 is built in. No code changes for another pick, only these files:

| Place | File | Source in the picked folder |
| --- | --- | --- |
| Browser tab | `web/img/icon.svg` | `icon.svg`, copied |
| Web top bar and onboarding | `web/img/icon-dark.svg` | `icon-dark.svg`, copied |
| Android launcher | `ic_launcher_foreground.xml` | paths and colours of `icon-dark.svg` |
| Android themed icon | `ic_launcher_monochrome.xml` | paths of `icon-mono.svg`, white |
| Android notification | `ic_notification.xml` | paths of `icon-mono.svg`, white |
| Repo README | the two paths in the header of `README.md` | `header-light.svg`, `header-dark.svg` |

The Android files are in `app/app/src/main/res/drawable/`. Work out a new scale
and translate for the launcher group (safe circle: radius 33 around 54,54),
write them into the Android section above (a test compares them) and
add `android:fillType="evenOdd"` where the SVG has `fill-rule="evenodd"`.
`api/tests/test_rn2_8_logo.py` fails while the places show different proposals.
Then record the web goldens again; no app golden shows the logo.

There is no PNG favicon: current Chrome, Edge, Firefox and Safari show the SVG,
an older browser shows its default icon, and a raster would be one more file to
keep in step.

## Contrast

Measured from pixels rendered in Chromium. The floor is 3:1 for icon shapes
and 4.5:1 for text.

| Element | White | `#F6F8FA` | GitHub dark `#0D1117` | GitHub dimmed `#212830` | App `bg` |
| --- | --- | --- | --- | --- | --- |
| Mark, light files (`bg`) | 19.09 | 17.93 | - | - | - |
| Mark, dark files (`accent`) | - | - | 10.75 | 8.46 | 10.85 |
| Name, ship and tile, dark files (`text`) | - | - | 16.20 | 12.74 | 16.35 |
| Tagline and the row of hangars, light files (`line-strong`) | 4.98 | 4.68 | - | - | - |
| Tagline and the row of hangars, dark files (`dim`) | - | - | 7.02 | 5.52 | 7.08 |

The ship of mark 1 in light use stands on the filled hangar: 10.85.

## Lettering and licence

The letters are drawn for this project from straight lines and arcs, as stroked
paths. They do not come from a font, so there is no font licence to follow and
nothing to install. The round tops of n, m and the A of "LAN" repeat the
hangar arch. The drawings are under the licence of this repository.
