# Draws docs/explorations/widget-directions.html: three widget directions at true dp size.
L=dict(bg="#F4F0EA",panel="#FFFDFA",line="#D9D1C6",ink="#2B2622",mut="#6B6259",acc="#F26A2A",onacc="#2A1508",err="#2B2622",onerr="#FFFDFA",ctl="#E8E1D7")
D=dict(bg="#1F1B18",panel="#2B2622",line="#4A423B",ink="#F4EEE6",mut="#B3A89C",acc="#F26A2A",onacc="#2A1508",err="#F4EEE6",onerr="#1F1B18",ctl="#38312B")
def ic(n,x,y,c,s=20):
    p={"pause":'<path d="M7 4v12M13 4v12"/>',"resume":'<path d="M6 4l10 6-10 6z"/>',"dock":'<path d="M3 10l7-6 7 6M5 9v7h10V9"/>',"alert":'<path d="M10 4v7M10 15v.5"/>',"check":'<path d="M4 10.5l4 4 8-9"/>'}[n]
    return f'<g transform="translate({x-s/2} {y-s/2}) scale({s/20})" fill="none" stroke="{c}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">{p}</g>'
def t(x,y,s,size,c,w=500,a="start",f="A",o=""):
    return f'<text x="{x}" y="{y}" font-size="{size}" fill="{c}" font-weight="{w}" text-anchor="{a}" class="{f}" {o}>{s}</text>'
def svg(w,h,b,alt): return f'<svg width="{w}" height="{h}" viewBox="0 0 {w} {h}" role="img" aria-label="{alt}">{b}</svg>'
def rect(x,y,w,h,r,f,s="none"): return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{f}" stroke="{s}"/>'
def controls(c,w,y,names,f,m=12,act=None):
    g=8; cw=(w-2*m-2*g)/3; o=""
    for i,(k,n) in enumerate(zip(("pause","resume","dock"),names)):
        x=m+i*(cw+g); on=act==k; o+=rect(x,y,cw,48,14,c["acc"] if on else c["ctl"]); col=c["onacc"] if on else c["ink"]
        if n and cw>80:
            tw=len(n)*7.2; o+=ic(k,x+cw/2-tw/2-5,y+24,col,18)+t(x+cw/2-tw/2+9,y+29,n,14.5,col,600,f=f)
        else: o+=ic(k,x+cw/2,y+24,col,22)
    return o
R=["Corridor","Upstairs","Bathroom","Kitchen"]
# A: words
def A(c,w=356,h=222,st={},act=None):
    o=rect(0,0,w,h,28,c["bg"]); small=w<250; m=12; top=12; H=h-48-12-8-top; cw=(w-2*m-4)/2; ch=(H-4)/2
    for i,r in enumerate(R):
        x=m+(i%2)*(cw+4); y=top+(i//2)*(ch+4); s=st.get(r)
        bg,fg=(c["acc"],c["onacc"]) if s in("Sent","Sending") else (c["err"],c["onerr"]) if s else (c["panel"],c["ink"])
        o+=rect(x,y,cw,ch,16,bg); fs=14 if small else 27
        if s and not small: o+=t(x+14,y+ch/2+1,r,fs,fg,560,o='letter-spacing="-.6"')+t(x+14.5,y+ch/2+19,s,13,fg,600)
        elif s: o+=t(x+10,y+ch/2-1,r,fs-2,fg,600)+t(x+10,y+ch/2+15,s,12,fg,600)
        else: o+=t(x+(7 if small else 14),y+ch/2+fs*.34,r,fs,fg,560,o='letter-spacing="-.6"' if not small else "")
    return svg(w,h,o+controls(c,w,h-60,("Pause","Resume","Dock"),"A",act=act),"Words direction")
# B: floor plan
def fixture(r,x,y,w,h,c):
    g=f'<g fill="none" stroke="{c}" stroke-width="1.3" stroke-linejoin="round" stroke-linecap="round">'
    if r=="Kitchen": g+=f'<path d="M{x+w-30} {y+1}v{h-44}h29"/>'+"".join(f'<circle cx="{x+w-15}" cy="{y+16+k*20}" r="{6.5 if k%2 else 5}"/>' for k in range(2))+f'<rect x="{x+w-23}" y="{y+h-72 if h>120 else y+h-66}" width="16" height="17" rx="4"/>'
    if r=="Bathroom": g+=f'<rect x="{x+w-32}" y="{y+1}" width="20" height="8" rx="2"/><path d="M{x+w-31} {y+10}h18c2 12-2 21-9 21s-11-9-9-21z"/>'
    if r=="Upstairs": g+="".join(f'<path d="M{x+w-14-k*9} {y+1}v26"/>' for k in range(6))+f'<path d="M{x+w-68} {y+27}h67M{x+w-60} {y+14}h44m-6-4l6 4-6 4"/>'
    if r=="Corridor": g+=f'<rect x="{x+w-76}" y="{y+h/2-9}" width="62" height="18" rx="1"/><path d="M{x+w-70} {y+h/2-9}v18M{x+w-20} {y+h/2-9}v18"/>'
    return g+"</g>"
def path(x,y,w,h,c):
    d=f"M{x+9} {y+h-9}"; X=x+9; up=True; n=max(3,int((w-18)//12)); step=(w-18)/n
    for k in range(n+1):
        d+=f"V{y+11 if up else y+h-11}"; 
        if k<n: X+=step; d+=f"q0 {-4 if up else 4} {step/2} {-4 if up else 4}t{step/2} {4 if up else -4}"
        up=not up
    return f'<path d="{d}" fill="none" stroke="{c}" stroke-width="1.6" stroke-linecap="round" opacity=".38"/>'
def B(c,w=356,h=222,st={},act=None):
    o=rect(0,0,w,h,28,c["bg"]); small=w<250; T=12; H=h-48-12-10-T; m=12; W=w-2*m
    if small: a=W*.48; b=H*.5; rooms={"Kitchen":(m,T,a,H*.6),"Corridor":(m,T+H*.6,a,H*.4),"Bathroom":(m+a,T,W-a,b),"Upstairs":(m+a,T+b,W-a,H-b)}
    else: rooms={"Kitchen":(m,T,138,H),"Corridor":(m+138,T,W-138,52),"Bathroom":(m+138,T+52,86,H-52),"Upstairs":(m+224,T+52,W-224,H-52)}
    o+=rect(m,T,W,H,10,c["panel"])
    o+=f'<clipPath id="k{id(st)}{w}"><rect x="{m}" y="{T}" width="{W}" height="{H}" rx="10"/></clipPath><g clip-path="url(#k{id(st)}{w})">'
    for r,(x,y,rw,rh) in rooms.items():
        s=st.get(r); fg=c["ink"]
        if s in("Sent","Sending"): o+=rect(x,y,rw,rh,0,c["acc"])+path(x,y,rw,rh-46 if rh>90 else rh,c["onacc"]); fg=c["onacc"]
        elif s: o+=rect(x,y,rw,rh,0,c["err"]); fg=c["onerr"]
        elif not small: o+=fixture(r,x,y,rw,rh,c["mut"])
        fs=(13.5 if small else 14.5) if small or rw<100 else 17
        by=y+rh-12 if (rh>60) else y+rh/2+5
        if s:
            lines=s.split() if rw<100 and len(s)>8 else [s]
            o+=t(x+10,by-16*len(lines),r,fs,fg,650,f="B")
            for k,l in enumerate(lines): o+=t(x+10,by-16*(len(lines)-1-k),l,13,fg,550,f="B")
        else: o+=t(x+10,by,r,fs,fg,620,f="B")
    o+="</g>"; ink=c["ink"]; W3=f'stroke="{ink}" stroke-width="3" fill="none" stroke-linecap="butt"'
    o+=f'<rect x="{m}" y="{T}" width="{W}" height="{H}" rx="10" {W3}/>'
    if small: o+=f'<path d="M{m+a} {T}v{b*.45}m0 22V{T+H}M{m} {T+H*.6}h{a*.3}m22 0H{m+a}M{m+a} {T+b}h{(W-a)*.3}m22 0H{m+W}" {W3}/>'
    else: o+=f'<path d="M{m+138} {T}v14m0 24V{T+H}M{m+138} {T+52}h28m24 0H{m+262}m24 0H{m+W}M{m+224} {T+52}V{T+H}" {W3}/>'
    return svg(w,h,o+controls(c,w,h-60,("Pause","Resume","Dock"),"B",act=act),"Floor plan direction")
# C: the robot as the control
def C(c,w=356,h=222,st={},act=None):
    o=rect(0,0,w,h,28,c["bg"]); small=w<250
    cx,cy,r=(w/2,h/2,0) if small else (h/2,h/2,h/2-14)
    if small: r=52; cx=w/2; cy=66
    o+=f'<ellipse cx="{cx}" cy="{cy+4}" rx="{r}" ry="{r}" fill="#000" opacity=".10"/><circle cx="{cx}" cy="{cy}" r="{r}" fill="{c["panel"]}" stroke="{c["line"]}"/>'
    if not small:
        o+=f'<path d="M{cx-r+10} {cy-22}h{2*r-20}" stroke="{c["line"]}"/><path d="M{cx} {cy-22}v{r+16}" stroke="{c["line"]}"/>'
        o+=ic("pause",cx,cy-56,c["ink"],28)+t(cx,cy-32,"Pause",14,c["ink"],600,"middle","C")
        o+=ic("resume",cx-39,cy+10,c["ink"],24)+t(cx-39,cy+40,"Resume",14,c["ink"],600,"middle","C")+ic("dock",cx+39,cy+10,c["ink"],24)+t(cx+39,cy+40,"Dock",14,c["ink"],600,"middle","C")
        x=h+4; W=w-x-14; ch=(h-28)/4
        for i,n in enumerate(R):
            y=14+i*ch; s=st.get(n); fg=c["ink"]
            if s: ok=s in("Sent","Sending"); o+=rect(x-6,y,W+10,ch-2,12,c["acc"] if ok else c["err"]); fg=c["onacc"] if ok else c["onerr"]; o+=t(x+4,y+21,n,17,fg,600,f="C")+t(x+4,y+37,s,12.5,fg,600,f="C")
            else:
                o+=t(x+4,y+ch/2+6,n,20,fg,560,f="C")
                if i<3 and not st.get(R[i+1]): o+=f'<path d="M{x+4} {y+ch-1}h{W-8}" stroke="{c["line"]}"/>'
    else:
        o+=ic("pause",cx,cy-24,c["ink"],22)+ic("resume",cx-22,cy+16,c["ink"],20)+ic("dock",cx+22,cy+16,c["ink"],20)
        for i,n in enumerate(R):
            x=10+(i%2)*(w/2-8); y=126+(i//2)*44; o+=t(x+4,y+26,n,14.5,c["ink"],600,f="C")
    return svg(w,h,o,"Robot direction")
def sec(title,body,fn,fail):
    s={"Kitchen":"Sent"}; e={fail:"Check vacuum"}
    return f'''<section><header><h2>{title}</h2><p>{body}</p></header><div class="row">
<figure>{fn(L)}<figcaption>Resting</figcaption></figure><figure>{fn(L,st=s)}<figcaption>Kitchen sent</figcaption></figure>
<figure>{fn(D,st=e)}<figcaption>Dark, no clear answer</figcaption></figure><figure>{fn(L,w=172)}<figcaption>Small</figcaption></figure></div></section>'''
html=f'''<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Widget directions</title>
<link href="https://fonts.googleapis.com/css2?family=Funnel+Display:wght@400..700&family=Hanken+Grotesk:wght@400..700&family=Familjen+Grotesk:wght@400..700&display=swap" rel="stylesheet">
<style>body{{margin:0;padding:48px;background:#CFC6BA;color:#2B2622;font:16px/1.5 "Hanken Grotesk",sans-serif}}h1{{font-size:28px;margin:0 0 4px;font-weight:600}}h2{{font-size:22px;margin:0;font-weight:600}}p{{margin:2px 0 0;max-width:none}}section{{margin-top:48px}}.row{{display:flex;flex-wrap:wrap;gap:24px;margin-top:16px}}figure{{margin:0}}svg{{display:block;filter:drop-shadow(0 6px 14px #4a3a2a2e)}}figcaption{{margin-top:8px;font-size:14px}}
.A{{font-family:"Funnel Display"}}.B{{font-family:"Hanken Grotesk"}}.C{{font-family:"Familjen Grotesk"}}</style>
<h1>Three directions for the Roborock widget</h1><p>Drawn at real widget size. Orange only ever means “this just happened”.</p>
{sec("A. Words","The room names are the design. No icons, so each button reads like a short instruction.",A,"Bathroom")}
{sec("B. Floor plan","Each routine is a room. Tap one and the vacuum’s path fills it.",B,"Bathroom")}
{sec("C. The robot","Pause, Resume and Dock sit on the vacuum itself, with the rooms listed beside it.",C,"Bathroom")}</html>'''
open("widget-directions.html","w").write(html)
