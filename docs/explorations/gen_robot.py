# Robot direction, round 2: names left, one round control built like the portfolio's .btn-primary.
import math,textwrap
L=dict(bg="#E9E7E4",ink="#292524",mut="#6B6560",line="#DDD8D2",well="#E7E3DE",ring="#BCBAB5",sh=.34,dot="#D3CDC6",sent="#9A3A0C",fail="#292524",onfail="#FAF9F7")
D=dict(bg="#1C1917",ink="#F5F3F0",mut="#A8A29E",line="#37322E",well="#141210",ring="#0F0D0C",sh=.7,dot="#3E3833",sent="#FDA574",fail="#F5F3F0",onfail="#1C1917")
P={"pause":'<path d="M7 5v10M13 5v10" stroke-width="2.9"/>',
"resume":'<path d="M6 6.6c0-1.9 2-3 3.6-2.1l5.7 3.4c1.6.9 1.6 3.3 0 4.2l-5.7 3.4c-1.6.9-3.6-.2-3.6-2.1z"/>',
"dock":'<path d="M3.6 9.7c0-.9.4-1.7 1.1-2.2l3.6-2.8c1-.8 2.4-.8 3.4 0l3.6 2.8c.7.5 1.1 1.3 1.1 2.2v3.7c0 1.6-1.2 2.8-2.8 2.8H6.4c-1.6 0-2.8-1.2-2.8-2.8z"/>'}
n=0
def seg(k,cx,cy,R,yo,inset=5):
    # three keys inside radius R, corners rounded by a joined stroke
    q=R-inset
    y=cy+yo
    if k=="pause":
        a=y-inset; dx=math.sqrt(q*q-(a-cy)**2); return f"M{cx-dx} {a}A{q} {q} 0 0 1 {cx+dx} {a}Z",cx,(cy-R+y)/2+3
    b=y+inset; s=-1 if k=="resume" else 1; x0=cx+s*inset; dx=math.sqrt(q*q-(b-cy)**2); by=cy+math.sqrt(q*q-inset*inset)
    return f"M{x0} {b}H{cx+s*dx}A{q} {q} 0 0 {1 if s>0 else 0} {x0} {by}Z",cx+s*R*.42,cy+yo+(R-yo)*.43
FAIL={"resume":["Nothing","paused"],"pause":["Check","vacuum"],"dock":["No","internet"]}
def disc(c,cx,cy,R,down=None,lit=None,bad=None,fs=1,icons=False):
    labels=True; z=R/97; t=min(fs,1.15) if R>60 else 1; f=.88 if R>60 else .8
    global n; n+=1; u=f"d{n}"; yo=-R*.12; o=f'''<defs>
<linearGradient id="{u}h" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#867C67" stop-opacity=".75"/><stop offset=".3" stop-color="#867C67" stop-opacity=".45"/><stop offset="1" stop-color="#fff"/></linearGradient>
<linearGradient id="{u}r"><stop offset="0" stop-color="#B6B4AF"/><stop offset=".12" stop-color="#CCCAC5"/><stop offset=".88" stop-color="#CCCAC5"/><stop offset="1" stop-color="#B6B4AF"/></linearGradient>
<linearGradient id="{u}s" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#000" stop-opacity=".75"/><stop offset=".4" stop-color="#000" stop-opacity=".25"/></linearGradient>
<filter id="{u}b" x="-20%" y="-20%" width="140%" height="150%"><feGaussianBlur stdDeviation="4"/></filter></defs>
<circle cx="{cx}" cy="{cy+4}" r="{R-1}" fill="#191612" opacity="{c['sh']}" filter="url(#{u}b)"/><circle cx="{cx}" cy="{cy}" r="{R+1}" fill="{c['ring']}"/><circle cx="{cx}" cy="{cy}" r="{R}" fill="url(#{u}r)"/>'''
    for k in P:
        d,ix,iy=seg(k,cx,cy,R,yo,7 if labels else 5.5); dn=k==down; ty=2 if dn else 0; w=6 if labels else 4
        top=cy-R if k=="pause" else cy+yo; bot=cy+yo if k=="pause" else cy+R; H=bot-top; hw=R if k=="pause" else R*.62
        g=f'<g transform="translate(0 {ty})"><radialGradient id="{u}{k}" gradientUnits="userSpaceOnUse" cx="0" cy="0" r="1" gradientTransform="translate({ix} {top+H*.12}) scale({hw*1.15} {H*.92})"><stop offset="0" stop-color="#EFEEEC"/><stop offset=".6" stop-color="#F7F6F5"/><stop offset="1" stop-color="#FFFFFF"/></radialGradient>'
        g+=f'<path d="{d}" fill="none" stroke="url(#{u}h)" stroke-width="{w+1.6}" stroke-linejoin="round"/><path d="{d}" fill="url(#{u}{k})" stroke="url(#{u}{k})" stroke-width="{w}" stroke-linejoin="round"/>'
        if dn: g+=f'<path d="{d}" fill="#DAD8D3" stroke="#DAD8D3" stroke-width="{w}" stroke-linejoin="round"/>'
        col="#292524"; s=26 if icons else 24*max(z,.85)
        if k==bad:
            col="#FAF9F7"; g+=f'<path d="{d}" fill="#292524" stroke="#292524" stroke-width="{w}" stroke-linejoin="round"/>'
        if k==bad and not icons: iy-=5
        g+=f'<g transform="translate({ix-s/2} {iy-(s/2+(0 if k=='pause' else 3) if icons else s)}) scale({s/20})" fill="none" stroke="{col}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">{P[k]}</g>'
        if k==lit and not icons: g+=f'<circle cx="{ix+(-1 if k=="resume" else 1)*(38*z if k=="pause" else 24*max(z,.75))}" cy="{iy-12}" r="4.5" fill="#F26A2A" stroke="#C94F16" stroke-width=".8"/>'
        lab=FAIL[k] if k==bad else [{"pause":"Paused" if k==lit else "Pausing" if k==down else "Pause","resume":"Resume","dock":"Dock"}[k]]
        size=(12.5 if k==bad else 14)*max(z,f)*t
        for j,l in enumerate([] if icons else lab): g+=f'<text x="{ix}" y="{iy+18*max(z,.85 if R>60 else .75)+j*size*1.15}" text-anchor="middle" font-size="{size:.1f}" font-weight="500" fill="{col}">{l}</text>'
        o+=g+"</g>"
    return o
R4=["Corridor","Upstairs","Bathroom","Kitchen"]
# Roborock's mark, traced from the official app icon (512 unit box, y up, 1/10 units)
LOGO="M1485 3839 c-91 -89 -165 -165 -165 -170 0 -5 414 -9 943 -9 l942 -1 -171 -167 c-166 -163 -679 -662 -959 -932 -183 -177 -388 -376 -979 -951 -93 -90 -181 -175 -194 -189 -89 -91 -58 -235 61 -285 56 -23 3138 -23 3194 0 119 50 150 194 61 285 -13 14 -266 264 -563 555 -296 292 -550 542 -563 558 -36 38 -34 39 -170 -96 l-123 -122 153 -150 c84 -82 275 -270 424 -417 l272 -268 -1087 0 -1086 0 145 142 c136 134 241 236 620 603 85 83 236 229 335 325 99 96 313 303 475 460 162 157 365 353 450 436 85 83 181 175 214 205 115 107 130 217 39 300 -54 50 -33 49 -1099 49 l-1004 0 -165 -161z"
def opener(c,w):
    # small round key in the free corner: opens the Roborock app. 48dp tap zone, 28dp key.
    global n; n+=1; x,y=w-26,26
    return f'''<defs><linearGradient id="o{n}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#E90027"/><stop offset="1" stop-color="#C90022"/></linearGradient></defs><g role="img" aria-label="Open the Roborock app"><circle cx="{x}" cy="{y+1.5}" r="14.5" fill="#191612" opacity="{c["sh"]*.6}"/><circle cx="{x}" cy="{y}" r="15" fill="{c["ring"]}"/><circle cx="{x}" cy="{y}" r="14" fill="#CCCAC5"/><circle cx="{x}" cy="{y}" r="12" fill="url(#o{n})"/><g transform="translate({x} {y}) scale(.042) translate(-256.5 -256) translate(0 512) scale(.1 -.1)"><path d="{LOGO}" fill="#fff"/></g></g>'''
COL=115
def compact(c,st={},names=R4,say=None,**kw):
    # default size, three cells wide and two tall: a 226x176 card centred in the cells, transparent around it.
    # Icon-only keys; what just happened to Pause/Resume/Dock is one line under the disc.
    w,h=226,176; o=f'<rect width="{w}" height="{h}" rx="28" fill="{c["bg"]}"/>'+disc(c,160,93,56,icons=True,**kw)+opener(c,w)
    for i,r in enumerate(names):
        m=22+i*44; s=st.get(r); bad=s=="Check vacuum"; fg=c["onfail"] if bad else c["ink"]
        if bad: o+=f'<rect x="7" y="{m-20}" width="92" height="40" rx="12" fill="{c["fail"]}"/>'
        o+=f'<text x="16" y="{m-1 if s else m+5}" font-size="14.5" font-weight="500" letter-spacing="-.2" fill="{fg}">{r}</text>'
        if s:
            if not bad: o+=f'<circle cx="19" cy="{m+10}" r="3" fill="#F26A2A"/>'
            o+=f'<text x="{16 if bad else 27}" y="{m+14}" font-size="11" font-weight="500" fill="{fg if bad else c["sent"]}">{s}</text>'
    if say:
        ok=kw.get("ok",False); good=not kw.get("bad") and not kw.get("down")
        o+=f'<text x="{165 if good else 160}" y="167" text-anchor="middle" font-size="11.5" font-weight="500" fill="{c["sent"] if good else c["ink"]}">{say}</text>'
        if good: o+=f'<circle cx="{160-len(say)*3.1-3}" cy="163" r="3" fill="#F26A2A"/>'
    return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}">{o}</svg>'
def widget(c,w=356,h=222,st={},names=R4,fs=1,**kw):
    small=w<250; o=f'<rect width="{w}" height="{h}" rx="28" fill="{c["bg"]}"/>'
    o+=(disc(c,w/2,h-14-76,76,fs=fs,**kw) if small else disc(c,w-111,111,97,fs=fs,**kw))+opener(c,w)
    if small: return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}">{o}</svg>'
    more=len(names)>4; ch=49 if more else (h-24)/4
    if more: o=f'<clipPath id="k{n}"><rect width="{w}" height="{h}" rx="28"/></clipPath><g clip-path="url(#k{n})">'+o
    for i,r in enumerate(names):
        y=(2 if more else 12)+i*ch; m=y+ch/2; s=st.get(r); fg=c["ink"]; bad=s=="Check vacuum"
        fits=lambda z:int(COL/(z*fs*.55))
        size=18 if len(r)<=fits(18) else 15; lines=[r]
        if len(r)>fits(size):
            k=fits(size); lines=textwrap.wrap(r,k)
            if s or len(lines)>2: lines=[(lines[0] if s else lines[1])[:k-1].rstrip()+"…"] if s else [lines[0],lines[1][:k-1]+"…"]
        size*=fs; ss=12.5*min(fs,1.15)
        if bad: o+=f'<rect x="10" y="{y+1}" width="{max(112,ss*.56*12+20):.0f}" height="{ch-2}" rx="12" fill="{c["fail"]}"/>'; fg=c["onfail"]
        ys=[m-1] if s else [m+size*.36] if len(lines)==1 else [m-size*.24,m+size*.92]
        for l,yy in zip(lines,ys): o+=f'<text x="20" y="{yy:.1f}" font-size="{size:.1f}" font-weight="500" letter-spacing="-.2" fill="{fg}">{l.replace("&","&amp;")}</text>'
        if s:
            if not bad: o+=f'<circle cx="24" cy="{m+11.5}" r="3.5" fill="#F26A2A"/>'
            o+=f'<text x="{20 if bad else 33}" y="{m+16}" font-size="{ss:.1f}" font-weight="500" fill="{fg if bad else c["sent"]}">{s}</text>'
    return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}">{o}{"</g>" if more else ""}</svg>'
LONG=["Living room & hall","Upstairs","Kitchen after dinner","Bathroom"]
C=[("Default size, 3 by 2 cells",compact(L)),("Dark",compact(D)),("Sent",compact(L,st={"Corridor":"Sent"})),("Pausing",compact(D,down="pause",say="Pausing")),("Paused",compact(D,say="Paused")),("Resume refused",compact(L,bad="resume",say="Nothing paused")),("No clear answer",compact(D,st={"Bathroom":"Check vacuum"}))]
F=[("Resting",widget(L)),("Kitchen sent",widget(L,st={"Kitchen":"Sent"})),("Pause sending: the key stays pressed",widget(L,down="pause")),("Paused, for a few seconds",widget(L,lit="pause")),("Resume refused",widget(L,bad="resume")),("Dock failed, dark",widget(D,bad="dock")),("Dark, no clear answer",widget(D,st={"Bathroom":"Check vacuum"})),("Long names",widget(L,names=LONG,st={"Bathroom":"Sent"})),("Long names, text at 1.3x",widget(L,names=LONG,fs=1.3)),("More than four routines: the next one peeks in",widget(L,names=R4+["Bedroom"])),("Small: control only",widget(L,w=172)),("Small, dark, failed",widget(D,w=172,bad="pause"))]
fig=lambda t,s,z="":f'<figure class="{z}">{s}<figcaption>{t}</figcaption></figure>'
open("widget-robot.html","w").write(f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Robot widget, round 4</title><link href="https://fonts.googleapis.com/css2?family=Inter:wght@400..700&display=swap" rel="stylesheet">
<style>body{{margin:0;padding:40px;background:#CBC5BE;color:#292524;font:16px/1.5 Inter,sans-serif}}h1{{font-size:24px;font-weight:600;margin:0 0 24px}}div{{display:flex;flex-wrap:wrap;gap:28px;align-items:flex-start}}figure{{margin:0}}svg{{display:block;filter:drop-shadow(0 6px 14px #3a332c2b)}}figcaption{{margin-top:8px;font-size:14px}}.big{{margin-bottom:28px}}.big svg{{width:712px;height:444px}}</style>
<h1>The robot in off-white</h1><div style="margin-bottom:28px">{"".join(fig(*f) for f in C)}</div><h1>Larger: 5 by 2 cells</h1>{fig("Resting, enlarged",widget(L),"big")}<div>{"".join(fig(*f) for f in F[1:])}</div></html>''')
