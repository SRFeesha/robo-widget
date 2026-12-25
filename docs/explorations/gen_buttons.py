# Simple keys instead of the round control. Default size, 226x176dp. Same materials as gen_robot.py.
from gen_robot import L, D, P, LOGO, R4, fig
W, H = 226, 176
n = 0
def key(c, x, y, w, h, k, label=None, state=None, r=13, size=22, side=False, fs=10.5, dy=(-8, 15)):
    """One key. state: None, 'down' (sending), 'lit' (done), 'bad' (failed)."""
    global n; n += 1; u = f"b{n}"; red = k == "logo"
    down, bad = state == "down", state == "bad"; ty = 1.5 if down else 0
    o = f'''<defs><linearGradient id="{u}f" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{'#E90027' if red else '#F1F0EE'}"/><stop offset="1" stop-color="{'#C90022' if red else '#FFFFFF'}"/></linearGradient>
<filter id="{u}s" x="-20%" y="-20%" width="140%" height="160%"><feGaussianBlur stdDeviation="2"/></filter></defs>
<rect x="{x+1}" y="{y+2.5}" width="{w-2}" height="{h-1}" rx="{r}" fill="#191612" opacity="{c['sh']*.75}" filter="url(#{u}s)"/><rect x="{x-.75}" y="{y-.75}" width="{w+1.5}" height="{h+1.5}" rx="{r+.75}" fill="{c['ring']}"/><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="#CCCAC5"/>'''
    face = "#292524" if bad else "#DAD8D3" if down else f"url(#{u}f)"; ink = "#FAF9F7" if bad else "#292524"
    o += f'<rect x="{x+2}" y="{y+2+ty}" width="{w-4}" height="{h-4-ty}" rx="{r-2}" fill="{face}"/>'
    cx, cy = x + w/2, y + h/2 + ty
    if side: ix, iy = x + 20, cy
    else: ix, iy = cx, cy + (dy[0] if label else 0)
    if k == "none": pass
    elif red:
        o += f'<g transform="translate({ix} {iy}) scale({size/343*.95}) translate(-256.5 -256) translate(0 512) scale(.1 -.1)"><path d="{LOGO}" fill="#fff"/></g>'
    else:
        o += f'<g transform="translate({ix-size/2} {iy-size/2}) scale({size/20})" fill="none" stroke="{ink}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">{P[k]}</g>'
    if label:
        fill = "#fff" if red else "#9A3A0C" if state == "lit" else ink
        if side: o += f'<text x="{x+35}" y="{cy+4.3}" font-size="12.5" font-weight="500" fill="{fill}">{label}</text>'
        else: o += f'<text x="{cx}" y="{cy+dy[1]}" text-anchor="middle" font-size="{fs}" font-weight="500" fill="{fill}">{label}</text>'
    if state == "lit": o += f'<circle cx="{x+w-9}" cy="{y+9}" r="3" fill="#F26A2A"/>'
    return o
def name(c, x, y, r, s=None):
    if not s: return f'<text x="{x}" y="{y+5}" font-size="14.5" font-weight="500" letter-spacing="-.2" fill="{c["ink"]}">{r}</text>'
    return f'<text x="{x}" y="{y-1}" font-size="14.5" font-weight="500" letter-spacing="-.2" fill="{c["ink"]}">{r}</text><circle cx="{x+3}" cy="{y+10}" r="3" fill="#F26A2A"/><text x="{x+11}" y="{y+14}" font-size="11" font-weight="500" fill="{c["sent"]}">{s}</text>'
def card(c, body): return f'<svg width="{W}" height="{H}" viewBox="0 0 {W} {H}"><rect width="{W}" height="{H}" rx="28" fill="{c["bg"]}"/>{body}</svg>'
def say(c, x, y, text, good):
    dot = f'<circle cx="{x-len(text)*3.1-3}" cy="{y-4}" r="3" fill="#F26A2A"/>' if good else ""
    return dot + f'<text x="{x+(5 if good else 0)}" y="{y}" text-anchor="middle" font-size="11.5" font-weight="500" fill="{c["sent"] if good else c["ink"]}">{text}</text>'
def pad(c, st={}, k={}, msg=None):
    # A: four square keys, two by two
    o = "".join(name(c, 16, 22+i*44, r, st.get(r)) for i, r in enumerate(R4)); s, g, x0 = 52, 6, 104
    y0 = 16 if msg else 16
    for i, q in enumerate(["pause", "resume", "dock", "logo"]): o += key(c, x0+(i%2)*(s+g), y0+(i//2)*(s+g+4)+(0), s, s+4, q, state=k.get(q), size=24)
    if msg: o += say(c, x0+s+g/2, 160, *msg)
    return card(c, o)
def stack(c, st={}, k={}, lab={}):
    # B: a column of labelled keys, one per row
    o = "".join(name(c, 16, 22+i*44, r, st.get(r)) for i, r in enumerate(R4)); T = {"pause": "Pause", "resume": "Resume", "dock": "Dock"}
    for i, q in enumerate(["pause", "resume", "dock"]): o += key(c, 112, 12+i*52, 102, 48, q, lab.get(q, T[q]), k.get(q), r=14, size=20, side=True)
    return card(c, o)
def bar(c, st={}, k={}, lab={}):
    # C: names in a two by two grid, one row of keys along the bottom
    o = "".join(name(c, 18+(i%2)*104, 32+(i//2)*42, r, st.get(r)) for i, r in enumerate(R4)); T = {"pause": "Pause", "resume": "Resume", "dock": "Dock", "logo": None}
    for i, q in enumerate(["pause", "resume", "dock", "logo"]): o += key(c, 12+i*51.3, 108, 48, 56, q, lab.get(q, T[q]), k.get(q), r=16 if i in (0, 3) else 12, size=20 if q != "logo" else 24)
    return card(c, o)
def row(title, note, *cards): return f'<section><h2>{title}</h2><p>{note}</p><div>{"".join(fig(t, s) for t, s in cards)}</div></section>'
body = row("A. Key pad", "Four square keys. The logo becomes the fourth key.",
    ("Resting", pad(L)), ("Dark", pad(D)), ("Paused", pad(D, k={"pause": "lit"}, msg=("Paused", True))), ("Resume refused", pad(L, st={"Corridor": "Sent"}, k={"resume": "bad"}, msg=("Nothing paused", False))))
body += row("B. Column", "Three wide keys with labels. No room for the logo key.",
    ("Resting", stack(L)), ("Dark", stack(D)), ("Paused", stack(D, k={"pause": "lit"}, lab={"pause": "Paused"})), ("Resume refused", stack(L, st={"Corridor": "Sent"}, k={"resume": "bad"}, lab={"resume": "Not paused"})))
body += row("C. Bottom row", "Names on top, one row of labelled keys below.",
    ("Resting", bar(L)), ("Dark", bar(D)), ("Paused", bar(D, k={"pause": "lit"}, lab={"pause": "Paused"})), ("Pausing", bar(L, st={"Corridor": "Sent"}, k={"pause": "down"}, lab={"pause": "Pausing"})))
open("widget-buttons.html", "w").write(f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Widget with simple keys</title><link href="https://fonts.googleapis.com/css2?family=Inter:wght@400..700&display=swap" rel="stylesheet">
<style>body{{margin:0;padding:32px 40px;background:#CBC5BE;color:#292524;font:15px/1.5 Inter,sans-serif}}h2{{font-size:19px;font-weight:600;margin:0}}p{{margin:0 0 14px}}section{{margin-bottom:30px}}div{{display:flex;flex-wrap:wrap;gap:26px}}figure{{margin:0}}svg{{display:block;filter:drop-shadow(0 6px 14px #3a332c2b)}}figcaption{{margin-top:8px;font-size:13px}}</style>{body}</html>''')
