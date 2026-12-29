"""Draws Laqta's own stickers and icon as SVG and saves them as pictures. Needs Playwright's Chromium.
Usage: make_stickers.py"""
import math
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "src/main/resources"
FONT = (RES / "laqta-fonts/Lalezar-Regular.ttf").as_uri()

def star(cx, cy, r, points=5, inner=.45, rot=-90):
    return " ".join(f"{cx + math.cos(math.radians(rot + 180 * i / points)) * (r if i % 2 == 0 else r * inner):.1f},{cy + math.sin(math.radians(rot + 180 * i / points)) * (r if i % 2 == 0 else r * inner):.1f}" for i in range(points * 2))
W = 'stroke="#fff" stroke-width="22" stroke-linejoin="round" stroke-linecap="round" paint-order="stroke"'
def face(body, base="#ffd23f", deep="#ffa91f"):
    return f'<circle cx="128" cy="128" r="96" fill="{base}" {W}/><circle cx="128" cy="128" r="96" fill="none"/><path d="M36 150a96 96 0 0 0 184 0a100 84 0 0 1-184 0z" fill="{deep}" opacity=".55"/><ellipse cx="98" cy="70" rx="34" ry="16" fill="#fff" opacity=".45" transform="rotate(-24 98 70)"/>{body}'
def word(text, fill, back, w=460, size=110, dark="#0006"):
    return (w, 170, f'<rect x="14" y="14" width="{w - 28}" height="142" rx="44" fill="{back}" stroke="#fff" stroke-width="10"/><rect x="26" y="24" width="{w - 52}" height="52" rx="28" fill="#fff" opacity=".22"/><text x="{w / 2}" y="122" font-size="{size}" text-anchor="middle" fill="{fill}" font-family="L" stroke="{dark}" stroke-width="7" paint-order="stroke">{text}</text>')
def burst(text, fill, back, size=92):
    return (400, 400, f'<polygon points="{star(200, 200, 182, 13, .74)}" fill="{back}" {W} stroke-width="16"/><text x="200" y="233" font-size="{size}" text-anchor="middle" fill="{fill}" font-family="L" stroke="#111" stroke-width="12" paint-order="stroke" transform="rotate(-7 200 200)">{text}</text>')
D = "#3b2415"
S = {
 "laugh": face(f'<path d="M66 128h124a62 62 0 0 1-124 0z" fill="{D}"/><path d="M88 172a52 40 0 0 1 80 0a62 62 0 0 1-80 0z" fill="#ff6b6b"/><path d="M62 104q20-26 40 0M154 104q20-26 40 0" fill="none" stroke="{D}" stroke-width="12" stroke-linecap="round"/><path d="M44 118q-26 30-10 44q20 8 18-20zM212 118q26 30 10 44q-20 8-18-20z" fill="#4cc3ff"/>'),
 "cool": face(f'<path d="M44 92h168l-8 34q-6 22-32 22t-34-24l-4-10h-12l-4 10q-8 24-34 24t-32-22z" fill="#1b1d2a"/><path d="M62 102l22 0-16 26zM146 102l22 0-16 26z" fill="#fff" opacity=".35"/><path d="M92 172q40 26 74-8" fill="none" stroke="{D}" stroke-width="12" stroke-linecap="round"/>'),
 "shock": face(f'<circle cx="92" cy="104" r="22" fill="#fff"/><circle cx="164" cy="104" r="22" fill="#fff"/><circle cx="92" cy="106" r="9" fill="{D}"/><circle cx="164" cy="106" r="9" fill="{D}"/><ellipse cx="128" cy="174" rx="24" ry="32" fill="{D}"/><path d="M66 66q18-14 36-6M154 60q18-8 36 6" fill="none" stroke="{D}" stroke-width="10" stroke-linecap="round"/>', "#8fd3ff", "#5aaef0"),
 "love": face(f'<path d="M92 128c-50-34-28-62-10-56 6 2 9 8 10 12 1-4 4-10 10-12 18-6 40 22-10 56zM164 128c-50-34-28-62-10-56 6 2 9 8 10 12 1-4 4-10 10-12 18-6 40 22-10 56z" fill="#ff3b5c"/><path d="M80 148h96a48 48 0 0 1-96 0z" fill="{D}"/>'),
 "angry": face(f'<path d="M60 84l46 22M196 84l-46 22" stroke="{D}" stroke-width="14" stroke-linecap="round"/><circle cx="90" cy="122" r="12" fill="{D}"/><circle cx="166" cy="122" r="12" fill="{D}"/><path d="M84 184q44-44 88 0" fill="none" stroke="{D}" stroke-width="14" stroke-linecap="round"/>', "#ff6a4d", "#d93a24"),
 "sad": face(f'<circle cx="92" cy="114" r="13" fill="{D}"/><circle cx="164" cy="114" r="13" fill="{D}"/><path d="M70 88q14-14 32-14M186 88q-14-14-32-14" fill="none" stroke="{D}" stroke-width="10" stroke-linecap="round"/><path d="M92 182q36-32 72 0" fill="none" stroke="{D}" stroke-width="12" stroke-linecap="round"/><path d="M176 132q22 32 4 44q-22 2-20-20z" fill="#4cc3ff"/>'),
 "think": face(f'<circle cx="96" cy="108" r="12" fill="{D}"/><circle cx="164" cy="102" r="12" fill="{D}"/><path d="M76 84q18-10 36 0M146 70q18-14 38-2" fill="none" stroke="{D}" stroke-width="10" stroke-linecap="round"/><path d="M104 164q26-12 50 0" fill="none" stroke="{D}" stroke-width="12" stroke-linecap="round"/>'),
 "robot": f'<rect x="44" y="66" width="168" height="142" rx="34" fill="#9aa8c7" {W}/><path d="M128 66V36" stroke="#9aa8c7" stroke-width="12"/><circle cx="128" cy="30" r="14" fill="#ff5a4f"/><rect x="64" y="92" width="128" height="60" rx="26" fill="#1d2236"/><circle cx="98" cy="122" r="14" fill="#3ff0c8"/><circle cx="158" cy="122" r="14" fill="#3ff0c8"/><path d="M92 180h72" stroke="#1d2236" stroke-width="14" stroke-linecap="round" stroke-dasharray="10 18"/>',
 "ghost": f'<path d="M48 220V118a80 80 0 0 1 160 0v102l-27-22-26 22-27-22-27 22-26-22z" fill="#e9ecff" {W}/><path d="M182 74a80 80 0 0 1 26 44v102l-27-22z" fill="#b9c0f0"/><circle cx="100" cy="116" r="14" fill="#2a2d4a"/><circle cx="156" cy="116" r="14" fill="#2a2d4a"/><ellipse cx="128" cy="156" rx="14" ry="18" fill="#2a2d4a"/>',
 "skull": f'<path d="M128 34c-58 0-92 38-92 84 0 32 16 48 34 58v34h116v-34c18-10 34-26 34-58 0-46-34-84-92-84z" fill="#f3f3ee" {W}/><circle cx="92" cy="122" r="24" fill="#22242e"/><circle cx="164" cy="122" r="24" fill="#22242e"/><path d="M128 146l12 24h-24z" fill="#22242e"/><path d="M104 188v22M128 188v22M152 188v22" stroke="#22242e" stroke-width="8"/>',
 "heart": f'<path d="M128 216C-20 118 52 26 104 50c14 6 21 18 24 28 3-10 10-22 24-28 52-24 124 68-24 166z" fill="url(#pink)" {W}/><ellipse cx="86" cy="88" rx="26" ry="16" fill="#fff" opacity=".5" transform="rotate(-38 86 88)"/>',
 "star": f'<polygon points="{star(128, 134, 104)}" fill="url(#gold)" {W}/><polygon points="{star(128, 134, 50)}" fill="#fff" opacity=".35"/>',
 "fire": f'<path d="M132 24c10 44 66 62 66 124a70 70 0 0 1-140 4c0-34 20-48 26-78 16 8 22 20 24 34 18-22 28-50 24-84z" fill="url(#fire)" {W}/><path d="M130 124c4 24 34 34 34 62a36 36 0 0 1-72 0c0-20 12-26 14-42 10 4 14 10 14 18 8-10 12-22 10-38z" fill="#ffe27a"/>',
 "bolt": f'<path d="M150 22L52 146h62l-14 88L204 104h-66z" fill="url(#gold)" {W}/>',
 "crown": f'<path d="M36 80l48 44 44-72 44 72 48-44-18 118H54z" fill="url(#gold)" {W}/><rect x="54" y="176" width="148" height="24" rx="8" fill="#e08a00"/><circle cx="128" cy="150" r="13" fill="#ff3b5c"/><circle cx="84" cy="156" r="9" fill="#38bdf8"/><circle cx="172" cy="156" r="9" fill="#38bdf8"/>',
 "gem": f'<path d="M72 50h112l40 54-96 112L32 104z" fill="#37d5f2" {W}/><path d="M72 50l24 54 32-54 32 54 24-54M32 104h192M96 104l32 112 32-112" fill="none" stroke="#fff" stroke-width="7" opacity=".75"/><path d="M160 104h64l-96 112z" fill="#0c9cc4" opacity=".5"/>',
 "trophy": f'<path d="M72 44h112v52a56 56 0 0 1-112 0z" fill="url(#gold)" {W}/><path d="M72 62H36q0 52 44 56M184 62h36q0 52-44 56" fill="none" stroke="#ffb01f" stroke-width="14"/><path d="M116 150h24v30h30v28H86v-28h30z" fill="#e08a00" {W} stroke-width="14"/><polygon points="{star(128, 94, 28)}" fill="#fff" opacity=".85"/>',
 "arrow": f'<path d="M28 168C48 92 104 62 158 78l-8-36 82 62-74 62-6-38C116 114 76 124 28 168z" fill="#ff3b30" {W}/>',
 "arrow_down": f'<path d="M98 30h60v104h48l-78 92-78-92h48z" fill="#ff3b30" {W}/>',
 "circle": '<ellipse cx="128" cy="128" rx="104" ry="88" fill="none" stroke="#fff" stroke-width="30"/><ellipse cx="128" cy="128" rx="104" ry="88" fill="none" stroke="#ff3b30" stroke-width="18"/>',
 "check": f'<circle cx="128" cy="128" r="94" fill="#22c55e" {W}/><path d="M82 132l32 32 62-70" fill="none" stroke="#fff" stroke-width="24" stroke-linecap="round" stroke-linejoin="round"/>',
 "cross": f'<circle cx="128" cy="128" r="94" fill="#ef3e36" {W}/><path d="M92 92l72 72M164 92l-72 72" stroke="#fff" stroke-width="24" stroke-linecap="round"/>',
 "question": f'<circle cx="128" cy="128" r="94" fill="#7c5cff" {W}/><path d="M94 104a34 34 0 1 1 48 32q-14 7-14 24" fill="none" stroke="#fff" stroke-width="22" stroke-linecap="round"/><circle cx="128" cy="190" r="13" fill="#fff"/>',
 "warning": f'<path d="M128 34l104 176H24z" fill="#ffc81f" {W}/><path d="M128 96v52" stroke="#22242e" stroke-width="22" stroke-linecap="round"/><circle cx="128" cy="182" r="13" fill="#22242e"/>',
 "thumb": f'<path d="M36 118h40v96H36z" fill="#2f6bff" {W}/><path d="M84 122l42-84c26 0 32 20 26 42l-8 28h58c18 0 24 16 20 32l-14 54c-4 14-14 20-28 20H84z" fill="#ffd23f" {W}/>',
 "eyes": f'<ellipse cx="84" cy="128" rx="48" ry="66" fill="#fff" stroke="#22242e" stroke-width="10"/><ellipse cx="172" cy="128" rx="48" ry="66" fill="#fff" stroke="#22242e" stroke-width="10"/><circle cx="100" cy="142" r="22" fill="#22242e"/><circle cx="188" cy="142" r="22" fill="#22242e"/><circle cx="108" cy="134" r="7" fill="#fff"/><circle cx="196" cy="134" r="7" fill="#fff"/>',
 "sweat": f'<path d="M128 26q70 92 70 134a70 70 0 0 1-140 0q0-42 70-134z" fill="#4cc3ff" {W}/><path d="M92 160a36 36 0 0 0 30 38" fill="none" stroke="#fff" stroke-width="13" stroke-linecap="round" opacity=".8"/>',
 "boom": f'<polygon points="{star(128, 128, 112, 11, .62)}" fill="#ff7a1a" {W}/><polygon points="{star(128, 128, 74, 11, .6, -80)}" fill="#ffd23f"/><polygon points="{star(128, 128, 36, 9, .6)}" fill="#fff"/>',
 "bubble": f'<path d="M128 40c62 0 104 32 104 76s-42 76-104 76q-14 0-28-2l-44 34 8-48C38 162 24 142 24 116c0-44 42-76 104-76z" fill="#fff" stroke="#22242e" stroke-width="11" stroke-linejoin="round"/>',
 "game": f'<path d="M78 82h100c40 0 56 46 56 86 0 34-36 38-54 12l-10-14H86l-10 14c-18 26-54 22-54-12 0-40 16-86 56-86z" fill="#6d5cff" {W}/><path d="M84 108v36M66 126h36" stroke="#fff" stroke-width="13" stroke-linecap="round"/><circle cx="166" cy="138" r="10" fill="#3ff0c8"/><circle cx="190" cy="114" r="10" fill="#ff5a8a"/>',
 "bell": f'<path d="M128 40c42 0 60 32 60 72 0 40 24 50 24 66H44c0-16 24-26 24-66 0-40 18-72 60-72z" fill="url(#gold)" {W}/><circle cx="128" cy="204" r="17" fill="#e08a00"/><circle cx="190" cy="66" r="24" fill="#ef3e36" stroke="#fff" stroke-width="8"/>',
}
WORDS = {
 "word_wow": burst("WOW!", "#ffe14d", "#ff3d6e"), "word_oops": burst("OOPS", "#fff", "#3b82f6"), "word_gg": burst("GG", "#fff", "#16a34a", 130),
 "word_epic": burst("EPIC", "#ffe14d", "#7c3aed", 100), "word_ar_wow": burst("جامد!", "#ffe14d", "#ff3d6e", 100), "word_ar_laugh": burst("ههههه", "#fff", "#f97316", 92),
 "word_like": word("LIKE", "#fff", "#2f6bff", 330), "word_subscribe": word("SUBSCRIBE", "#fff", "#ef2b2d", 600), "word_follow": word("FOLLOW", "#fff", "#ec4899", 440),
 "word_live": word("LIVE", "#fff", "#ef2b2d", 330), "word_ar_subscribe": word("اشترك", "#fff", "#ef2b2d", 380), "word_ar_like": word("لايك", "#fff", "#2f6bff", 320),
 "word_ar_wait": word("استنى للآخر", "#1b1d2a", "#ffd23f", 560, 104, "#fff0"), "word_part2": word("PART 2", "#1b1d2a", "#3ff0c8", 420, 110, "#fff0"),
}
DEFS = '''<defs><linearGradient id="gold" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe562"/><stop offset="1" stop-color="#ffa51f"/></linearGradient>
<linearGradient id="pink" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ff6f91"/><stop offset="1" stop-color="#ef1e4f"/></linearGradient>
<linearGradient id="fire" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ff4d1f"/><stop offset="1" stop-color="#ff9d1f"/></linearGradient></defs>'''

# The icon: clear glass over soft light, with a play sign and a recording drop. No game pictures.
def icon(px):
    small = px <= 48  # tiny versions keep only the strong shapes
    edge = 26 if small else 10
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="{'110 110 804 804' if small else '0 0 1024 1024'}" width="{px}" height="{px}"><defs>
<linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#1a2b6b"/><stop offset="1" stop-color="#0a0f2e"/></linearGradient>
<radialGradient id="a"><stop offset="0" stop-color="#25e6cf"/><stop offset="1" stop-color="#25e6cf" stop-opacity="0"/></radialGradient>
<radialGradient id="b"><stop offset="0" stop-color="#8d5bff"/><stop offset="1" stop-color="#8d5bff" stop-opacity="0"/></radialGradient>
<radialGradient id="c"><stop offset="0" stop-color="#3fa2ff"/><stop offset="1" stop-color="#3fa2ff" stop-opacity="0"/></radialGradient>
<linearGradient id="glass" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".42"/><stop offset=".5" stop-color="#fff" stop-opacity=".12"/><stop offset="1" stop-color="#fff" stop-opacity=".22"/></linearGradient>
<linearGradient id="rim" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".95"/><stop offset=".5" stop-color="#fff" stop-opacity=".25"/><stop offset="1" stop-color="#fff" stop-opacity=".75"/></linearGradient>
<linearGradient id="play" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#cfe9ff" stop-opacity=".82"/></linearGradient>
<radialGradient id="red" cx=".36" cy=".3" r=".8"><stop offset="0" stop-color="#ffb3a6"/><stop offset=".35" stop-color="#ff5648"/><stop offset="1" stop-color="#d9142e"/></radialGradient>
<filter id="soft" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="26"/></filter><filter id="glow" x="-80%" y="-80%" width="260%" height="260%"><feGaussianBlur stdDeviation="34"/></filter>
<clipPath id="card"><rect x="172" y="172" width="680" height="680" rx="200"/></clipPath></defs>
<rect {'x="110" y="110" width="804" height="804" rx="190"' if small else 'width="1024" height="1024" rx="236"'} fill="url(#bg)"/>
<rect x="184" y="214" width="656" height="668" rx="196" fill="#02041a" opacity=".6" filter="url(#soft)"/>
<g clip-path="url(#card)"><rect x="172" y="172" width="680" height="680" fill="#1c3a86"/><circle cx="270" cy="700" r="420" fill="url(#a)"/><circle cx="810" cy="690" r="420" fill="url(#b)"/><circle cx="420" cy="260" r="380" fill="url(#c)"/>
<rect x="172" y="172" width="680" height="680" fill="url(#glass)"/><path d="M172 172h680v210q-330-60-680 120z" fill="#fff" opacity=".16"/></g>
<rect x="{172 + edge / 2}" y="{172 + edge / 2}" width="{680 - edge}" height="{680 - edge}" rx="{200 - edge / 2}" fill="none" stroke="url(#rim)" stroke-width="{edge}"/>
<path d="M432 392L672 530q18 12 0 24L432 690q-26 12-26-16V408q0-28 26-16z" fill="#03103f" opacity=".45" filter="url(#soft)" transform="translate(6 24)"/>
<path d="M432 384L672 522q18 12 0 24L432 682q-26 12-26-16V400q0-28 26-16z" fill="url(#play)" stroke="#fff" stroke-width="26" stroke-linejoin="round"/>
<circle cx="700" cy="330" r="{92 if small else 74}" fill="#ff4a3d" opacity=".75" filter="url(#glow)"/><circle cx="700" cy="330" r="{88 if small else 66}" fill="url(#red)"/>
<ellipse cx="680" cy="304" rx="24" ry="14" fill="#fff" opacity=".75" transform="rotate(-30 680 304)"/></svg>'''

if __name__ == "__main__":
    out = RES / "laqta-stickers"; out.mkdir(parents=True, exist_ok=True)
    items = [(n, 256, 256, b) for n, b in S.items()] + [(n, *v) for n, v in WORDS.items()]
    with sync_playwright() as p:
        browser = p.chromium.launch(executable_path=__import__('os').environ.get('CHROMIUM')); page = browser.new_page(device_scale_factor=1.5)
        page.goto((RES / "laqta-fonts").as_uri())
        def shot(svg, w, h, path):
            page.set_viewport_size({"width": w, "height": h})
            page.evaluate("""async ([svg, font]) => { document.body.innerHTML = '<style>@font-face{font-family:L;src:url(' + font + ')}*{margin:0;padding:0}svg{display:block}html,body{background:transparent!important}</style>' + svg; document.fonts.load('20px L'); await document.fonts.ready; }""", [svg, FONT])
            page.screenshot(path=str(path), omit_background=True, clip={"x": 0, "y": 0, "width": w, "height": h})
        for name, w, h, body in items:
            shot(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}">{DEFS}{body}</svg>', w, h, out / f"{name}.png")
        page.close(); page = browser.new_page(device_scale_factor=1); page.goto((RES / "laqta-fonts").as_uri())
        icons = ROOT / "desktop/icon"; icons.mkdir(parents=True, exist_ok=True)
        for px in (16, 24, 32, 48, 64, 128, 256, 512, 1024): shot(icon(px), px, px, icons / f"{px}.png")
        browser.close()
    (out / "list.txt").write_text("\n".join(n for n, *_ in items) + "\n")
    print(len(items), "stickers", sum(f.stat().st_size for f in out.iterdir()) // 1024, "KB")
