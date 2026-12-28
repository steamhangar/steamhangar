"""WP RN2-8: every place shows the SAME logo proposal (docs/design/logo).

The picked proposal is not named here: a swap (LOGO-2) replaces files only,
and this fails while one of the places still shows another drawing.
"""

from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
LOGO = REPO_ROOT / "docs" / "design" / "logo"
DRAWABLE = REPO_ROOT / "app" / "app" / "src" / "main" / "res" / "drawable"
MANIFEST = REPO_ROOT / "app" / "app" / "src" / "main" / "AndroidManifest.xml"
ANDROID = "{http://schemas.android.com/apk/res/android}"
SVG = "{http://www.w3.org/2000/svg}"

README_SOURCES = re.findall(
    r'(?:srcset|src)="(docs/design/logo/[^"]+)"',
    (REPO_ROOT / "README.md").read_text(encoding="utf-8"),
)


def _picked() -> Path:
    """The folder the README header points at."""
    folders = {(REPO_ROOT / src).parent for src in README_SOURCES}
    assert len(folders) == 1, f"the README header mixes proposals: {folders}"
    return folders.pop()


def _svg_paths(path: Path) -> list[tuple[str, str, bool]]:
    """(fill, d, evenodd) of every path."""
    return [
        (p.get("fill", ""), p.get("d", ""), p.get("fill-rule") == "evenodd")
        for p in ET.parse(path).getroot().iter(f"{SVG}path")
    ]


def _vector_paths(path: Path) -> list[tuple[str, str, bool]]:
    root = ET.parse(path).getroot()
    assert root.tag == "vector"
    return [
        (
            p.get(f"{ANDROID}fillColor", ""),
            p.get(f"{ANDROID}pathData", ""),
            p.get(f"{ANDROID}fillType") == "evenOdd",
        )
        for p in root.iter("path")
    ]


def test_readme_header_files_exist() -> None:
    assert [Path(src).name for src in README_SOURCES] == ["header-dark.svg", "header-light.svg"]
    for src in README_SOURCES:
        assert (REPO_ROOT / src).is_file(), src
    assert _picked().parent == LOGO


@pytest.mark.parametrize("name", ["icon.svg", "icon-dark.svg"])
def test_web_logo_is_a_copy_of_the_picked_proposal(name: str) -> None:
    assert (REPO_ROOT / "web" / "img" / name).read_bytes() == (_picked() / name).read_bytes()


def test_launcher_foreground_draws_the_dark_icon() -> None:
    expected = _svg_paths(_picked() / "icon-dark.svg")
    assert expected
    assert _vector_paths(DRAWABLE / "ic_launcher_foreground.xml") == expected


@pytest.mark.parametrize("name", ["ic_launcher_monochrome.xml", "ic_notification.xml"])
def test_one_colour_drawables_draw_the_mono_icon_in_white(name: str) -> None:
    expected = [("#FFFFFF", d, rule) for _, d, rule in _svg_paths(_picked() / "icon-mono.svg")]
    assert expected
    assert _vector_paths(DRAWABLE / name) == expected


def test_launcher_group_uses_the_documented_scale_and_translate() -> None:
    text = (LOGO / "README.md").read_text(encoding="utf-8")
    match = re.search(
        r"`scaleX` and\s+`scaleY`\s+([\d.]+),\s+`translateX`\s+([\d.]+),\s+`translateY`\s+([\d.]+)\.\s",
        text,
    )
    assert match, "the logo README no longer documents the launcher group"
    scale, x, y = (float(value) for value in match.groups())
    expected = {"scaleX": scale, "scaleY": scale, "translateX": x, "translateY": y}
    for name in ("ic_launcher_foreground.xml", "ic_launcher_monochrome.xml"):
        group = ET.parse(DRAWABLE / name).getroot().find("group")
        assert {k.removeprefix(ANDROID): float(v) for k, v in group.attrib.items()} == expected, name


def test_adaptive_icon_layers_and_notification_icon_exist() -> None:
    icon = ET.parse(MANIFEST).getroot().find("application").get(f"{ANDROID}icon")
    assert icon == "@mipmap/ic_launcher"
    adaptive = ET.parse(DRAWABLE.parent / "mipmap-anydpi" / "ic_launcher.xml").getroot()
    assert [layer.tag for layer in adaptive] == ["background", "foreground", "monochrome"]
    for layer in adaptive:
        name = layer.get(f"{ANDROID}drawable").removeprefix("@drawable/")
        assert (DRAWABLE / f"{name}.xml").is_file(), name
    poster = REPO_ROOT / "app/app/src/main/java/dev/steamvault/app/notifications/NotificationPoster.kt"
    assert ".setSmallIcon(R.drawable.ic_notification)" in poster.read_text(encoding="utf-8")
