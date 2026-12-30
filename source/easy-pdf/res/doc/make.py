"""Draws the three PDF document icons, each at large and small sizes."""
import base64, io, subprocess, sys
from PIL import Image
R = '/home/claude/easypdf/app/res/'
ic = Image.open(R + 'icon.png').convert('RGBA').crop((92, 92, 932, 932)); b = io.BytesIO(); ic.resize((420, 420), 1).save(b, 'PNG'); APP = 'data:image/png;base64,' + base64.b64encode(b.getvalue()).decode()
F = "font-family='Liberation Sans' font-weight='700'"
def mark(x, y, s): return f"<image href='{APP}' x='{x}' y='{y}' width='{s}' height='{s}'/>"
def page(extra, small=False, fold=210):
    x0, x1, y0, y1, r = 172, 852, 52, 972, 56
    if small: x0, x1, y0, y1, r, fold = 128, 896, 32, 992, 64, 256
    d = f'M{x0+r} {y0}H{x1-fold}L{x1} {y0+fold}V{y1-r}Q{x1} {y1} {x1-r} {y1}H{x0+r}Q{x0} {y1} {x0} {y1-r}V{y0+r}Q{x0} {y0} {x0+r} {y0}Z'; w = 40 if small else 10
    return f"""<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' viewBox='0 0 1024 1024'><defs><linearGradient id='p' x2='0' y2='1'><stop stop-color='#fff'/><stop offset='1' stop-color='#f3f5f9'/></linearGradient><linearGradient id='r' x2='0' y2='1'><stop stop-color='#f0483e'/><stop offset='1' stop-color='#d92b22'/></linearGradient><linearGradient id='f' x2='1' y2='-1'><stop stop-color='#fff'/><stop offset='1' stop-color='#cfd5e0'/></linearGradient><clipPath id='c'><path d='{d}'/></clipPath></defs>
<path d='{d}' fill='#1a2238' opacity='.10' transform='translate(0 12)'/><path d='{d}' fill='url(#p)' stroke='#b9c0cd' stroke-width='{w}'/>{extra}<path d='M{x1-fold} {y0}V{y0+fold-48}Q{x1-fold} {y0+fold} {x1-fold+48} {y0+fold}H{x1}Z' fill='url(#f)' stroke='#b9c0cd' stroke-width='{w}' stroke-linejoin='round'/></svg>"""
def pdf(x, y, s, sp=0, fill='#fff'): return f"<text x='{x}' y='{y}' {F} font-size='{s}' text-anchor='middle' letter-spacing='{sp}' fill='{fill}'>PDF</text>"
big = {
 'A': page(f"<g clip-path='url(#c)'><rect x='160' y='662' width='704' height='330' fill='url(#r)'/></g>" + pdf(512, 884, 212, 6) + mark(396, 330, 232)),
 'B': page("<rect x='252' y='352' width='520' height='248' rx='56' fill='url(#r)'/>" + pdf(512, 540, 186, 6) + mark(612, 724, 176)),
 'C': page("".join(f"<rect x='262' y='{y}' width='{w}' height='34' rx='17' fill='#dde2ea'/>" for y, w in ((238, 280), (318, 500), (398, 500), (478, 380))) + "<rect x='92' y='612' width='560' height='232' rx='48' fill='url(#r)'/>" + pdf(372, 790, 178, 6) + mark(690, 760, 128))}
small = {
 'A': page("<g clip-path='url(#c)'><rect x='110' y='576' width='804' height='430' fill='url(#r)'/></g>" + pdf(512, 902, 356), True),
 'B': page("<rect x='176' y='420' width='672' height='392' rx='72' fill='url(#r)'/>" + pdf(512, 728, 312), True),
 'C': page("<rect x='24' y='520' width='780' height='368' rx='64' fill='url(#r)'/>" + pdf(414, 812, 320), True)}
# minimal set: the letters and one touch of the app's blue
def clean(kind, small=False):
    x0, x1, y0, y1, r, f, w = (128, 896, 32, 992, 72, 250, 44) if small else (176, 848, 60, 964, 72, 214, 10)
    d = f'M{x0+r} {y0}H{x1-f}L{x1} {y0+f}V{y1-r}Q{x1} {y1} {x1-r} {y1}H{x0+r}Q{x0} {y1} {x0} {y1-r}V{y0+r}Q{x0} {y0} {x0+r} {y0}Z'; q = 60
    red, blue = '#e5382e', '#0a6cff'; fold = {'D': 'url(#b)', 'E': 'url(#b)', 'F': '#e3e8f1'}[kind]; ink = {'D': red, 'E': blue, 'F': red}[kind]
    z, y = (356, 760) if small else (270, 700)
    bar = '' if kind != 'F' else (f"<rect x='232' y='838' width='560' height='60' rx='30' fill='{blue}'/>" if small else f"<rect x='336' y='776' width='352' height='28' rx='14' fill='{blue}'/>")
    return f"""<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 1024 1024'><defs><linearGradient id='p' x2='0' y2='1'><stop stop-color='#fff'/><stop offset='1' stop-color='#f6f8fb'/></linearGradient><linearGradient id='b' x2='1' y2='1'><stop stop-color='#5aa2ff'/><stop offset='1' stop-color='#0a6cff'/></linearGradient></defs>
<path d='{d}' fill='#1a2238' opacity='.09' transform='translate(0 12)'/><path d='{d}' fill='url(#p)' stroke='#c3c9d5' stroke-width='{w}'/><text x='512' y='{y}' font-family='Inter' font-weight='800' font-size='{z}' letter-spacing='-6' text-anchor='middle' fill='{ink}'>PDF</text>{bar}
<path d='M{x1-f} {y0}V{y0+f-q}Q{x1-f} {y0+f} {x1-f+q} {y0+f}H{x1}Z' fill='{fold}'/></svg>"""
for k in 'DEF': big[k] = clean(k); small[k] = clean(k, True)
def png(svg, s): return Image.open(io.BytesIO(subprocess.run(['rsvg-convert', '-w', str(s), '-h', str(s)], input=svg.encode(), capture_output=True, check=True).stdout)).convert('RGBA')
def at(k, s): return png(small[k] if s <= 40 else big[k], s)
if __name__ == '__main__': 
    for k in 'ABC': at(k, 1024).save(R + f'doc/{k}.png')
