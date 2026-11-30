#!/usr/bin/env python3
"""Check the native artwork-theme wiring in an actual patched YouTube Music APK.

Usage: python3 tests/check_artwork_theme.py AAPT2 PATCHED_APK SMALI_DIRECTORY
SMALI_DIRECTORY: apktool d -r output of the patched APK (including all smali* folders).
"""
import re
import subprocess
import sys
from pathlib import Path


aapt, apk, smali = sys.argv[1:]
root = Path(smali)


def dump(*args):
    return subprocess.check_output([aapt, "dump", *args, apk], text=True)


resources = dump("resources")


def entry(kind, name):
    section = re.search(rf"^    resource (0x[\da-f]+) {kind}/{re.escape(name)}\n"
                        r"((?:^      .*\n)*)", resources, re.M)
    assert section, (kind, name)
    resource_id, value = section.groups()
    path = re.search(r"\(file\) (\S+)", value)
    return resource_id, path[1] if path else None


expected = {
    "main_activity": ("main",),
    "pivot_bar": ("pivot",),
    "top_level_browse_fragment": ("canvas", "chrome_empty"),
    "browse_fragment": ("canvas", "chrome_empty"),
    "browse_unlimited_fragment": ("canvas", "chrome_empty"),
    "explore_browse_fragment": ("canvas",),
    "library_browse_fragment": ("library", "chrome_empty"),
    "search_input_fragment": ("canvas", "chrome_black"),
    "search_result_fragment": ("canvas", "chrome_black"),
    "detail_page_header": ("chrome_black", "chrome_header"),
    "detail_page_tabbed_fragment": ("canvas", "chrome_empty"),
    "preference_activity": ("preferences", "chrome_preferences"),
    "two_pane_preference_activity": ("preferences", "chrome_preferences"),
    "bottom_sheet_modal_container_round_corners": ("sheet_rounded",),
    "bottom_sheet_modal_container_square_corners": ("sheet_square",),
}

for layout, names in expected.items():
    _, path = entry("layout", layout)
    tree = dump("xmltree", "--file", path)
    for name in names:
        drawable, drawable_path = entry("drawable", "ym_artwork_" + name)
        assert re.search(rf":background\(0x010100d4\)=@{drawable}\b", tree), (layout, name)
        xml = dump("xmltree", "--file", drawable_path)
        assert "E: app.morphe.extension.ym.ArtworkSurfaceDrawable" in xml, name
        assert ":drawable(0x01010199)=" in xml and ":level(" in xml, name
        if name in {"main", "sheet_square"}:
            assert ":drawable(0x01010199)=?" in xml and ":color(0x010101a5)=@" in xml, name

# The top-level Home screen owns its own app bar, gradient and scrim outside browse_fragment.
def element_background(tree, element_id):
    """The drawable the element with this id draws as its own background."""
    lines = tree.splitlines()
    for index, line in enumerate(lines):
        if not line.lstrip().startswith("E: "):
            continue
        block = []
        for following in lines[index + 1:]:
            if following.lstrip().startswith("E: "):
                break
            block.append(following)
        if any(f"=@{element_id}" in entry for entry in block):
            for entry in block:
                match = re.search(r":background\(0x010100d4\)=@(0x[0-9a-f]+)", entry)
                if match:
                    return match[1]
            return None
    raise AssertionError(f"no element with id {element_id}")


home_id, home = entry("layout", "top_level_browse_fragment")
home_tree = dump("xmltree", "--file", home)
canvas_id, canvas_path = entry("drawable", "ym_artwork_canvas")
chrome_empty_id, _ = entry("drawable", "ym_artwork_chrome_empty")
library_id, library_path = entry("drawable", "ym_artwork_library")
gradient_id, gradient_path = entry("drawable", "ym_artwork_browse_gradient")
stock_gradient_id, stock_gradient_path = entry("drawable", "ym_artwork_stock_browse_gradient")
for element, expected in (("coordinator_layout", canvas_id),
                          ("app_bar", chrome_empty_id),
                          ("background_overlay_gradient", gradient_id),
                          ("background_scrim", library_id)):
    element_id, _ = entry("id", element)
    assert element_background(home_tree, element_id) == expected, (element, expected)

# The wrapper keeps the stock multi-stop shape so each stop's alpha stays intact.
gradient_tree = dump("xmltree", "--file", gradient_path)
assert "E: app.morphe.extension.ym.ArtworkSurfaceDrawable" in gradient_tree, "browse gradient wrapper"
assert f":drawable(0x01010199)=@{stock_gradient_id}" in gradient_tree, "browse gradient keeps its stops"
stock_tree = dump("xmltree", "--file", stock_gradient_path)
assert "E: shape" in stock_tree and "E: gradient" in stock_tree, "stock gradient preserved"

# Detail header elements that used to stay on their stock colors.
_, header = entry("layout", "detail_page_header")
header_tree = dump("xmltree", "--file", header)
chrome_header_id, _ = entry("drawable", "ym_artwork_chrome_header")
chrome_black_id, _ = entry("drawable", "ym_artwork_chrome_black")
for element, expected in (("entity_header_scrim", chrome_header_id), ("alert_container", chrome_black_id)):
    element_id, _ = entry("id", element)
    assert element_background(header_tree, element_id) == expected, element

# Popup, menu and sheet drawables are wrapped in place so every existing reference is themed.
for name in ("context_menu_background", "bg_dialog_rounded", "modern_dialog_background",
             "contextual_sheet_background"):
    drawable_id, drawable_path = entry("drawable", name)
    xml = dump("xmltree", "--file", drawable_path)
    assert "E: app.morphe.extension.ym.ArtworkSurfaceDrawable" in xml, name
    assert ":drawable(0x01010199)=@0x" in xml, name

_, watch = entry("layout", "watch_while_layout")
watch_tree = dump("xmltree", "--file", watch)
background, _ = entry("id", "player_page_background")
assert watch_tree.index(f"=@{background}") < watch_tree.index("E: app.morphe.extension.ym.ArtworkGradientView")
assert watch_tree.count("E: app.morphe.extension.ym.ArtworkGradientView") == 1


def dex_file(path):
    candidates = list(root.glob(f"smali*/{path}.smali"))
    assert len(candidates) == 1, (path, candidates)
    return candidates[0].read_text()


def method(path, signature):
    text = dex_file(path)
    match = re.search(rf"^\.method[^\n]* {re.escape(signature)}\n(.*?)^\.end method", text, re.M | re.S)
    assert match, (path, signature)
    return match[1]


owner = "Lapp/morphe/extension/ym/ArtworkTheme;->"
source = method("rtw", "a(Lqhq;)V")
assert source.count(owner + "onNativePalette(II)V") == 1
assert source.count(owner + "onNativePaletteUnavailable()V") == 1
assert all(f"Lqhq;->{marker}:Lqhq;" in source for marker in "cdef")
assert re.search(r"Lqhq;->c:Lqhq;\s+invoke-virtual \{v0, p1\}, Ljava/lang/Object;->equals", source)
assert source.index("Lckkd;->a:I") < source.index(owner + "onNativePalette(II)V")
assert source.index("Lckkd;->d:I") < source.index(owner + "onNativePalette(II)V")
assert source.index(owner + "onNativePaletteUnavailable()V") < source.index("YTM_PLAYER_COLOR_SAMPLE_PALETTE_ENTITY_KEY")
assert "Lrtw;->a(Lqhq;)V" in method("rtu", "a(Ljava/lang/Object;)V")

player = method("rxx", "B(IIJ)V")
assert player.count(owner + "protectPlayerStops([I)V") == 3
assert player.count(owner + "readablePlayerBackground(I)I") == 2
assert "iput p1, p0, Lrxx;->aY:I" in player and "iput p2, p0, Lrxx;->aZ:I" in player
assert owner + "readablePlayerBackground(I)I" in method("rxu", "b(I)V")
assert owner + "updateLithoPaint(" in method("xjy", "draw(Landroid/graphics/Canvas;)V")
assert owner + "initialize(Landroid/content/Context;)V" in method("jbg", "onCreate()V")

# Runtime TabLayout.setBackgroundColor calls must go through the surface wrapper, otherwise the
# pivot bar and the in-app tab strips fall back to their stock grey/black after the first pass.
for path, signature in (("lmv", "r()V"),
                        ("com/google/android/apps/youtube/music/ui/tabs/TabbedView", "D(Lcom/google/android/material/tabs/TabLayout;)V"),
                        ("com/google/android/apps/youtube/music/ui/tabs/TabbedView", "z(I)V")):
    hooked = method(path, signature)
    assert "Lcom/google/android/material/tabs/TabLayout;->setBackgroundColor(I)V" not in hooked, signature
    assert owner + "applyChromeSurfaceBackground(Landroid/view/View;I)V" in hooked, signature
assert method("lmv", "r()V").count(owner + "applyChromeSurfaceBackground(Landroid/view/View;I)V") == 2

# The lifecycle fixes: a loader change and a failed/null artwork frame drop the sampled tile,
# and the player gradient drops its cached blur with it.
assert "ArtworkGradientView;->dropCachedPlaybackArtwork()V" in method(
    "app/morphe/extension/ym/ArtworkTheme", "clearSampledArtwork()V")
assert "clearSampledArtwork()V" in method(
    "app/morphe/extension/ym/ArtworkTheme", "bindPlaybackArtwork(Ljava/lang/Object;)V")
assert "clearSampledArtwork()V" in method(
    "app/morphe/extension/ym/ArtworkTheme", "onPlaybackArtwork(Ljava/lang/Object;Landroid/graphics/Bitmap;Landroid/graphics/Bitmap;)V")
# The Activity window hook must be registered from initialize().
assert "Landroid/app/Application;->registerActivityLifecycleCallbacks" in method(
    "app/morphe/extension/ym/ArtworkTheme", "initialize(Landroid/content/Context;)V")

for extension in ("ArtworkTheme", "ArtworkSurfaceDrawable", "ArtworkPalette"):
    dex_file("app/morphe/extension/ym/" + extension)

print("OK: live artwork surfaces, native publisher/reset, runtime tab strips, Home gradient,")
print("    detail header, popups/dialogs, Activity windows, Litho and contrast sinks in patched APK")
