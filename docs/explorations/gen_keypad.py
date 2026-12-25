# Chosen by Ben on 2026-12-24: names left, a two by two key pad right. Three sizes. Keys come from gen_buttons.key().
from gen_buttons import L, D, R4, fig, key, name, say
Q = ["pause", "resume", "dock", "logo"]
T = {"pause": "Pause", "resume": "Resume", "dock": "Dock", "logo": None}
def card(c, w, h, body): return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}"><rect width="{w}" height="{h}" rx="28" fill="{c["bg"]}"/>{body}</svg>'
def pad(c, x, y, w, h, g, k, lab=None, **kw):
    return "".join(key(c, x+(i%2)*(w+g), y+(i//2)*(h+g), w, h, q, (lab.get(q, T[q]) if lab is not None else None), k.get(q), **kw) for i, q in enumerate(Q))
def chip(c, x, y, w, h, r, s, a, b):
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="12" fill="{c["fail"]}"/><text x="{x+9}" y="{y+h/2-1}" font-size="{a}" font-weight="500" letter-spacing="-.2" fill="{c["onfail"]}">{r}</text><text x="{x+9}" y="{y+h/2+b+2}" font-size="{b}" font-weight="500" fill="{c["onfail"]}">{s}</text>'
def compact(c, st={}, k={}, msg=None):
    o = "".join(chip(c, 7, 2+i*44, 92, 40, r, st[r], 14.5, 11) if st.get(r) == "Check vacuum" else name(c, 16, 22+i*44, r, st.get(r)) for i, r in enumerate(R4))
    o += pad(c, 104, 14, 52, 60, 6, k, size=25, r=14)
    return card(c, 226, 176, o + (say(c, 159, 161, *msg) if msg else ""))
def narrow(c, k={}, msg=None):
    return card(c, 146, 176, pad(c, 14, 14, 56, 60, 6, k, size=26, r=14) + (say(c, 73, 161, *msg) if msg else ""))
def wide(c, st={}, k={}, lab={}):
    o = ""
    for i, r in enumerate(R4):
        m = 12+49.5*(i+.5); s = st.get(r)
        o += f'<text x="20" y="{m-1 if s else m+6.5}" font-size="18" font-weight="500" letter-spacing="-.2" fill="{c["ink"]}">{r}</text>'
        if s: o += f'<circle cx="24" cy="{m+11.5}" r="3.5" fill="#F26A2A"/><text x="33" y="{m+16}" font-size="12.5" font-weight="500" fill="{c["sent"]}">{s}</text>'
    return card(c, 356, 222, o + pad(c, 150, 16, 91, 91, 8, k, lab, size=27, r=18, fs=13.5, dy=(-11, 25)))
S = [("Resting", compact(L)), ("Dark", compact(D)), ("Routine sent", compact(L, st={"Corridor": "Sent"})), ("Pausing", compact(D, k={"pause": "down"}, msg=("Pausing", False))),
     ("Paused", compact(D, k={"pause": "lit"}, msg=("Paused", True))), ("Resume refused", compact(L, k={"resume": "bad"}, msg=("Nothing paused", False))), ("No clear answer", compact(D, st={"Bathroom": "Check vacuum"})), ("Dock failed", compact(L, k={"dock": "bad"}, msg=("No internet", False)))]
Z = [("Two cells wide: keys only", narrow(L)), ("Two cells, paused", narrow(D, k={"pause": "lit"}, msg=("Paused", True))), ("Four or five cells wide: labels", wide(L, st={"Corridor": "Sent"})), ("Wide, dark, docking", wide(D, k={"dock": "lit"}, lab={"dock": "Docking"}))]
sec = lambda t, F: f'<section><h2>{t}</h2><div>{"".join(fig(a, b) for a, b in F)}</div></section>'
open("widget-keypad.html", "w").write(f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Widget key pad</title><link href="https://fonts.googleapis.com/css2?family=Inter:wght@400..700&display=swap" rel="stylesheet">
<style>body{{margin:0;padding:32px 40px;background:#CBC5BE;color:#292524;font:15px/1.5 Inter,sans-serif}}h2{{font-size:19px;font-weight:600;margin:0 0 14px}}section{{margin-bottom:30px}}div{{display:flex;flex-wrap:wrap;gap:26px;align-items:flex-start}}figure{{margin:0}}svg{{display:block;filter:drop-shadow(0 6px 14px #3a332c2b)}}figcaption{{margin-top:8px;font-size:13px}}</style>{sec("Default: three cells wide, two tall", S)}{sec("Other sizes", Z)}</html>''')
