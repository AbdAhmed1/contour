#!/usr/bin/env python3
"""Generate the option-B icon (house + signal arcs + gold dot) as SVG sources."""
import math, os

CX, CY = 199.5, 305.0
TEAL = "#5EEAD4"
LBLUE = "#9FE1FF"
GOLD = "#FABF24"
WHITE = "#FFFFFF"
G0 = "#1E283C"   # top of the concept gradient
G1 = "#2566E6"   # bottom

ROOF = "M 183,22 L 37.6,148 L 59.9,173.7 L 200,52.2 L 340.1,173.7 L 362.4,148 L 217,22 Z"
WALLS = ("M 70,150 L 70,357 Q 70,371 84,371 L 316,371 Q 330,371 330,357 "
         "L 330,150 L 299,150 L 299,340 L 101,340 L 101,150 Z")

def arc_band(r_in, r_out, a1=25.0, a2=155.0):
    def pt(r, a):
        a = math.radians(a)
        return (CX + r * math.cos(a), CY - r * math.sin(a))
    x1, y1 = pt(r_out, a1)
    x2, y2 = pt(r_out, a2)
    x3, y3 = pt(r_in, a2)
    x4, y4 = pt(r_in, a1)
    return (f"M {x1:.2f},{y1:.2f} A {r_out},{r_out} 0 0 0 {x2:.2f},{y2:.2f} "
            f"L {x3:.2f},{y3:.2f} A {r_in},{r_in} 0 0 1 {x4:.2f},{y4:.2f} Z")

def artwork(fill_house=WHITE, mono=False):
    if mono:
        parts = [f'<path d="{ROOF}" fill="{WHITE}"/>', f'<path d="{WALLS}" fill="{WHITE}"/>',
                 f'<path d="{arc_band(60,86)}" fill="{WHITE}"/>',
                 f'<path d="{arc_band(26,46)}" fill="{WHITE}"/>',
                 f'<circle cx="{CX}" cy="{CY}" r="24" fill="{WHITE}"/>']
    else:
        parts = [f'<path d="{ROOF}" fill="{fill_house}"/>', f'<path d="{WALLS}" fill="{fill_house}"/>',
                 f'<path d="{arc_band(60,86)}" fill="{TEAL}"/>',
                 f'<path d="{arc_band(26,46)}" fill="{LBLUE}"/>',
                 f'<circle cx="{CX}" cy="{CY}" r="24" fill="{GOLD}"/>']
    return "\n  ".join(parts)

def grad_defs(id_, y1, y2, units="userSpaceOnUse"):
    return (f'<linearGradient id="{id_}" gradientUnits="{units}" x1="0" y1="{y1}" x2="0" y2="{y2}" '
            f'spreadMethod="pad"><stop offset="0" stop-color="{G0}"/>'
            f'<stop offset="1" stop-color="{G1}"/></linearGradient>')

def svg(body, size, extra=""):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" '
            f'viewBox="0 0 {size} {size}">{extra}\n  {body}\n</svg>\n')

# 1. legacy tile: rounded square, gradient over the full tile
legacy = svg(
    f'<rect x="0" y="0" width="400" height="400" rx="75" fill="url(#g)"/>\n  ' + artwork(),
    400, f'<defs>{grad_defs("g", 0, 400)}</defs>')

# 2. adaptive background: 108 canvas, gradient only across the visible 72dp window
bg = svg(f'<rect x="0" y="0" width="108" height="108" fill="url(#g)"/>', 108,
         f'<defs>{grad_defs("g", 18, 90)}</defs>')

# 3. adaptive foreground: artwork scaled so the 400-tile maps onto the central 72dp
fg = svg(f'<g transform="translate(18,18) scale(0.18)">\n  {artwork()}\n  </g>', 108)

# 4. monochrome layer (themed icons, API 33+)
mono = svg(f'<g transform="translate(18,18) scale(0.18)">\n  {artwork(mono=True)}\n  </g>', 108)

# 5. play store icon: full-bleed square
play = svg(f'<rect x="0" y="0" width="400" height="400" fill="url(#g)"/>\n  ' + artwork(),
           400, f'<defs>{grad_defs("g", 0, 400)}</defs>')

here = os.path.dirname(os.path.abspath(__file__))
for name, content in [("legacy.svg", legacy), ("bg.svg", bg), ("fg.svg", fg),
                      ("mono.svg", mono), ("play.svg", play)]:
    with open(os.path.join(here, name), "w", encoding="utf-8") as f:
        f.write(content)
print("wrote svgs")
