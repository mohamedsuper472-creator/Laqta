"""Turns Lucide icons (ISC licence) into plain lines the editor can draw at any size.
Usage: make_icons.py <folder with lucide svg files>"""
import sys
from pathlib import Path
from svgelements import SVG, Path as P, Shape, Move, Line, Close

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/laqta-ui/icons.txt"
NAMES = """play pause square circle scissors trash-2 copy plus minus x check undo-2 redo-2 download upload share-2 folder folder-open
settings film image images type music volume-2 volume-x mic mic-off sticker sparkles wand-sparkles palette layers layout-template sliders-horizontal
gauge rewind snowflake crop flip-horizontal-2 rotate-cw move zoom-in zoom-out magnet diamond diamond-plus eye blend circle-dashed pipette
camera monitor video history clock house search pencil chevron-left chevron-right chevron-down skip-back skip-forward maximize clipboard
heart star zap flame audio-lines audio-waveform captions message-square-text timer square-split-horizontal arrow-left link unlink
keyboard languages hard-drive info refresh-cw merge activity drum smile monitor-smartphone aperture""".split()

lines = []
for name in NAMES:
    file = Path(sys.argv[1]) / f"{name}.svg"
    if not file.exists():
        print("missing", name); continue
    parts = []
    for shape in SVG.parse(str(file)).elements():
        if not isinstance(shape, Shape): continue
        path = P(shape); path.reify()
        current = []
        for seg in path:
            if isinstance(seg, Move):
                if len(current) > 1: parts.append(current)
                current = [(seg.end.x, seg.end.y)]
            elif isinstance(seg, (Line, Close)):
                if seg.end is not None: current.append((seg.end.x, seg.end.y))
            else:
                n = max(3, min(16, int(seg.length() / 0.9)))
                current += [(p.x, p.y) for p in (seg.point((i + 1) / n) for i in range(n))]
        if len(current) > 1: parts.append(current)
    # The files are parsed at 24x24; some versions of the parser scale, so check.
    assert all(-1 <= v <= 25 for part in parts for p in part for v in p), name
    lines.append(name + "|" + ";".join(" ".join(f"{x:.2f},{y:.2f}" for x, y in part) for part in parts))
OUT.write_text("\n".join(lines) + "\n")
print(len(lines), "icons", OUT.stat().st_size, "bytes")
