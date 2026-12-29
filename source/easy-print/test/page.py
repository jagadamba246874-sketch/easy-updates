from reportlab.pdfgen import canvas
from reportlab.lib.colors import Color, white, black
import sys
W,H=595,842; c=canvas.Canvas(sys.argv[1],pagesize=(W,H)); c.setTitle('1200 dpi test')
B,R='Helvetica-Bold','Helvetica'
def t(x,y,s,z=10,f=R,a='l',col=black):
    c.setFillColor(col); c.setFont(f,z); {'l':c.drawString,'c':c.drawCentredString,'r':c.drawRightString}[a](x,H-y,s)
def edges(col=black,bg=None):
    for x,y,r,s in ((W/2,34,0,'TOP'),(W/2,H-28,0,'BOTTOM'),(34,H/2,90,'LEFT'),(W-34,H/2,-90,'RIGHT')):
        c.saveState(); c.translate(x,H-y); c.rotate(r)
        if bg: c.setFillColor(bg); c.rect(-28,-5,56,15,fill=1,stroke=0)
        c.setFillColor(col); c.setFont(B,9); c.drawCentredString(0,-1 if bg else 0,s); c.restoreState()
def num(x,y,n):
    c.setFillColor(black); c.circle(x,H-y,10,fill=1,stroke=0); t(x,y+4,str(n),11,B,'c',white)
def head(y,n,title,look):
    num(66,y,n); t(84,y+1,title,12,B); t(84,y+14,look,9.5)
c.setLineWidth(.8); c.rect(22,22,W-44,H-44); edges()
t(56,76,'1200 dpi test',24,B); t(539,76,'Page 1 of 2',13,B,'r'); t(539,94,'Test 2',10.5,R,'r'); t(56,94,'Prints first. Light page: text and lines.',10.5)
head(124,1,'Small text','Find the smallest line you can read easily. Good: 4 pt is readable.')
y=146
for s in (3,4,5,6,8,10,12):
    y+=s+7; t(84,y,f'{s} pt',7); t(116,y,'Quotation 1042   CPVC pipe 1 in   Qty 12   Rate 485.00   Total 5,820.00',s)
y0=y+30
head(y0,2,'Thin lines','Good: every line is unbroken, even the thinnest (left).')
c.setStrokeColor(black)
for i,w in enumerate((.06,.12,.18,.24,.36,.5,.75,1)):
    x=84+i*57
    for k in range(4): c.setLineWidth(w); c.line(x+k*8,H-(y0+66),x+k*8+18,H-(y0+26))
    t(x+20,y0+77,f'{w*25.4/72:.2f} mm',7,R,'c')
y1=y0+102
head(y1,3,'Lines close together','Good: D to H are separate lines. A to C are very fine and may join.')
for i,p in enumerate((.36,.48,.6,.72,.96,1.2,1.6,2.2)):
    x=84+i*57; c.setLineWidth(p/2); k=0
    c.setFillColor(black)
    while k*p<40: c.rect(x+k*p,H-(y1+56),p/2,30,fill=1,stroke=0); k+=1
    t(x+20,y1+67,'ABCDEFGH'[i],8,B,'c')
y2=y1+92
head(y2,4,'Shades of grey','Good: 12 different shades, with even dots and no wavy lines.')
for i in range(12):
    g=1-(i+1)*.077; x=84+i*37.5; c.setFillColor(Color(g,g,g)); c.rect(x,H-(y2+60),37.5,34,fill=1,stroke=0); t(x+18.7,y2+71,str(i+1),8,B,'c')
y3=y2+96
head(y3,5,'Frame and edges','Good: the outer frame shows on all four sides, and TOP is where you expect it.')
c.setLineWidth(1); c.roundRect(56,H-(y3+84),483,56,8)
t(70,y3+47,'What this page tells you',11,B); t(70,y3+63,'If page 1 came out complete: 1200 dpi works for text, bills and price lists.',10); t(70,y3+76,'Compare the 12 shades with the last test: they should now be lighter and all different.',10)
c.showPage()
c.linearGradient(0,H,W,0,(Color(.12,.12,.12),Color(.92,.92,.92),Color(.3,.3,.3)))
def box(x,y,w,h): c.setFillColor(white); c.roundRect(x,H-y-h,w,h,8,fill=1,stroke=0)
edges(black,white)
box(56,56,483,48); t(70,78,'1200 dpi test',16,B); t(525,78,'Page 2 of 2',13,B,'r'); t(70,95,"Prints second. Photo page: printed with 600 dpi dots so it fits the memory.",10)
def lab(x,y,n,a,b,w=226): box(x,y,w,34); num(x+18,y+17,n); t(x+36,y+15,a,10.5,B); t(x+36,y+27,b,8.5)
for i in range(6):
    x=132+i%3*165; y=210+i//3*170
    c.saveState(); p=c.beginPath(); p.circle(x,H-y,70); c.clipPath(p,stroke=0,fill=0); c.radialGradient(x-22,H-y+24,105,(Color(1,1,1),Color(.1,.1,.1))); c.restoreState()
    box(x-11,y-9,22,18); t(x,y+4.5,'ABCDEF'[i],12,B,'c')
lab(56,466,6,'Balls A to F','Good: smooth, round, no wavy lines.'); lab(313,466,7,'Background','Good: changes slowly, no stripes.')
for i in range(20): g=i/19; c.setFillColor(Color(g,g,g)); c.rect(56+i*24.15,H-568,24.3,44,fill=1,stroke=0)
c.setStrokeColor(white); c.setLineWidth(1); c.rect(56,H-568,483,44)
lab(56,578,8,'Black to white','Good: most of the 20 steps look different.'); lab(313,578,9,'Bottom of the page','Good: BOTTOM is printed below.')
box(56,640,483,104); t(70,662,'What this page tells you',11,B)
for i,s in enumerate(('Complete to the bottom: text at 1200 and photos at 600 work together. Keep it.','Cut off part way, or never came: mixed pages are still too big. Tell Claude.','Balls too dark or too light: send a photo of this page.','Error light blinking: press Go once on the printer to clear it.')): t(70,681+i*16,s,10)
c.save()
