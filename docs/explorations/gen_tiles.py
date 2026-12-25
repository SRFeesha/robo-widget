# Everything is a big key: controls with icons, routines with emoji. Chosen by Ben on 2026-12-24: controls on top with the logo first, routines below.
from gen_buttons import L, D, P, key, fig
P["toggle"] = '<path d="M2.6 6.5c0-1.5 1.6-2.4 2.9-1.6l5 3.3c1.2.8 1.2 2.7 0 3.5l-5 3.3c-1.3.8-2.9-.1-2.9-1.6z"/><path d="M14.4 5v10M18.2 5v10" stroke-width="2.5"/>'
from gen_keypad import card
E = {"Corridor": "🚪", "Upstairs": "⬆️", "Bathroom": "🚽", "Kitchen": "🧑🏻‍🍳"}
T = {"toggle": "Play / Pause", "dock": "Dock"}
def tile(c, x, y, w, h, q, state=None, text=None, label=False, big=26, fs=10, r=14):
    """text: what just happened (one or two lines), replaces the label."""
    words = text.split("|") if text else [q if q in E else T.get(q)] if label and q != "logo" else []
    ink = "#FAF9F7" if state == "bad" else "#9A3A0C" if state == "lit" else "#292524"; k = q if q not in E else "pause"
    lift = (8 if len(words) == 1 else 13) * (fs/10) if words else 0
    if q in E:
        o = key(c, x, y, w, h, "none", None, state, r=r, size=big)
        o += f'<text x="{x+w/2}" y="{y+h/2-lift+big*.36+(1.5 if state=="down" else 0)}" text-anchor="middle" font-size="{big}">{E[q]}</text>'
    else: o = key(c, x, y, w, h, q, " " if words else None, state, r=r, size=big if q != "logo" else big*1.05, dy=(-lift, 0))
    for i, t in enumerate(words): o += f'<text x="{x+w/2}" y="{y+h/2-lift+big*.5+fs*1.25+i*fs*1.15}" text-anchor="middle" font-size="{fs}" font-weight="500" fill="{ink}">{t}</text>'
    return o
CONTROLS = ["logo", "toggle", "dock"]  # toggle is two columns wide
def grid(c, w=226, h=176, m=11, g=5, split=9, st={}, names=list(E), **kw):
    th = (h-2*m-split)/2; o = ""; col = (w-2*m-3*g)/4
    for q, i, n in (("logo", 0, 1), ("toggle", 1, 2), ("dock", 3, 1)): o += tile(c, m+i*(col+g), m, col*n+g*(n-1), th, q, *st.get(q, ()), **kw)
    row = names[:4]; tw = (w-2*m-(len(row)-1)*g)/len(row)
    for i, q in enumerate(row): o += tile(c, m+i*(tw+g), m+th+split, tw, th, q, *st.get(q, ()), **kw)
    return card(c, w, h, o)
def narrow(c, st={}):
    w, h, m, g = 146, 176, 11, 6; tw, th = (w-2*m-g)/2, (h-2*m-g)/2
    return card(c, w, h, "".join(tile(c, x, y, z, th, q, *st.get(q, ())) for q, x, y, z in (("toggle", m, m, w-2*m), ("logo", m, m+th+g, tw), ("dock", m+tw+g, m+th+g, tw))))
WIDE = dict(w=356, h=222, m=14, g=8, split=13, label=True, big=34, fs=12.5, r=18)
A = [("Resting", grid(L)), ("Dark", grid(D)), ("Corridor sent", grid(L, st={"Corridor": ("lit", "Sent")})), ("Pausing", grid(D, st={"toggle": ("down", "Pausing")})),
     ("Paused", grid(D, st={"toggle": ("lit", "Paused")})), ("Resumed", grid(L, st={"toggle": ("lit", "Resumed")})), ("Nothing to pause", grid(L, st={"toggle": ("bad", "Nothing running")})), ("No clear answer", grid(D, st={"Bathroom": ("bad", "Check|vacuum")})), ("Three routines", grid(L, names=["Corridor", "Bathroom", "Kitchen"]))]
B = [("Two cells wide: controls only", narrow(L)), ("Paused", narrow(D, st={"toggle": ("lit", "Paused")}))]
C = [("Resting", grid(L, **WIDE)), ("Dark, Kitchen sent", grid(D, st={"Kitchen": ("lit", "Sent")}, **WIDE))]
if __name__ == "__main__":
    sec = lambda t, F: f'<section><h2>{t}</h2><div>{"".join(fig(a, b) for a, b in F)}</div></section>'
    open("widget-tiles.html", "w").write(f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Widget, all keys</title><link href="https://fonts.googleapis.com/css2?family=Inter:wght@400..700&display=swap" rel="stylesheet">
<style>body{{margin:0;padding:32px 40px;background:#CBC5BE;color:#292524;font:15px/1.5 Inter,sans-serif}}h2{{font-size:19px;font-weight:600;margin:0 0 14px}}section{{margin-bottom:30px}}div{{display:flex;flex-wrap:wrap;gap:26px;align-items:flex-start}}figure{{margin:0}}svg{{display:block;filter:drop-shadow(0 6px 14px #3a332c2b)}}figcaption{{margin-top:8px;font-size:13px}}</style>{sec("Default: three cells wide, two tall", A)}{sec("Two cells wide", B)}{sec("Four or five cells wide, with names", C)}</html>''')
