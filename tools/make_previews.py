"""Draws the two sample scenes used for the small previews in the editor. PreviewSheets.java turns them into sheets.
Usage: make_previews.py output-folder"""
import os, random, sys
from pathlib import Path
from playwright.sync_api import sync_playwright

def ridge(seed, y, rough, w=1500):
    r = random.Random(seed); pts = [(0, y)]
    x = 0
    while x < w: x += r.randint(60, 150); pts.append((x, y + r.randint(-rough, rough)))
    return f"M0 720L" + "L".join(f"{a} {b}" for a, b in pts) + f"L{w} 720Z"
def tree(x, y, s, c): return f'<g transform="translate({x} {y}) scale({s})"><path d="M0-120L38-50H18L48 0H-48L-18-50H-38Z" fill="{c}"/><rect x="-7" y="0" width="14" height="26" fill="#3b2415"/></g>'
def scene(sky, sun, far, mid, near, seed, hero):
    r = random.Random(seed)
    trees = "".join(tree(r.randint(20, 1480), 610 + r.randint(-14, 40), r.uniform(.7, 1.25), near) for _ in range(15))
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="1500" height="720"><defs><linearGradient id="s" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{sky[0]}"/><stop offset="1" stop-color="{sky[1]}"/></linearGradient></defs>
<rect width="1500" height="720" fill="url(#s)"/><circle cx="960" cy="230" r="150" fill="{sun}" opacity=".25"/><circle cx="960" cy="230" r="92" fill="{sun}"/>
<g fill="#fff" opacity=".75"><ellipse cx="330" cy="150" rx="110" ry="26"/><ellipse cx="400" cy="128" rx="70" ry="30"/><ellipse cx="1230" cy="110" rx="100" ry="22"/></g>
<path d="{ridge(seed, 400, 90)}" fill="{far}"/><path d="{ridge(seed + 1, 500, 60)}" fill="{mid}"/>{trees}<rect y="640" width="1500" height="80" fill="{near}"/>
<g transform="translate(620 600)"><ellipse cx="0" cy="52" rx="70" ry="12" fill="#0004"/><rect x="-46" y="-120" width="92" height="110" rx="34" fill="{hero}"/><rect x="-34" y="-96" width="68" height="40" rx="18" fill="#101626"/><circle cx="-14" cy="-76" r="7" fill="#fff"/><circle cx="14" cy="-76" r="7" fill="#fff"/><rect x="-36" y="-14" width="28" height="60" rx="12" fill="{hero}"/><rect x="8" y="-14" width="28" height="60" rx="12" fill="{hero}"/></g></svg>'''
out = Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
S = {"a": scene(("#3a7bd5", "#ffd9a0"), "#fff1c2", "#6a7fb5", "#3f6d6a", "#24513f", 5, "#ff5a4f"), "b": scene(("#2b1055", "#ff7e8a"), "#ffd166", "#6b3fa0", "#43286f", "#221540", 21, "#35e0c5")}
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=os.environ.get("CHROMIUM")); page = b.new_page(viewport={"width": 1500, "height": 720})
    for n, svg in S.items(): page.set_content(f"<style>*{{margin:0}}svg{{display:block}}</style>{svg}"); page.screenshot(path=str(out / f"{n}.png"))
    b.close()
