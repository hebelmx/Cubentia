import sys,os,time,re
sys.path.insert(0,os.path.dirname(__file__))
from adbui import *
serial,out=sys.argv[1:3]; os.makedirs(out,exist_ok=True)
d=Dev(serial)
def S(name,wait=1.0): time.sleep(wait); d.shot(f"{out}/{name}.png"); print("shot",name,flush=True)
def back(): d.sh("input","keyevent","KEYCODE_BACK"); time.sleep(1.2)
def tapdesc(sub,wait=1.2):
    n=d.find(d.dump(),desc=sub)
    if n: d.tap(n); time.sleep(wait); return True
    return False
d.sh("pm","clear","com.exxerpro.cubentia"); d.sh("am","start","-n","com.exxerpro.cubentia/dev.cubentia.app.MainActivity"); time.sleep(5)
S("01-welcome")
d.tap_text("I'm new",wait=3); S("02-learn")
if d.tap_text("Tell centers, edges and corners apart, then turn the top face.",wait=3): S("03-lesson",2); back()
d.tap_text("Library",wait=3); S("06-library",1.5)
d.tap_text("You",wait=2); S("07-you")
d.tap_text("Solve",wait=2)
for dsc in ("R: right","U: up face clockwise","F: front","R prime"):
    tapdesc(dsc,1.0)
S("04-solve",1.5)
d.tap_text("Enter colors",wait=2); S("05a-editor-empty")
FACES=[("Up","White"),("Right","Red"),("Front","Green"),("Down","Yellow"),("Left","Orange"),("Back","Blue")]
FLIP={("Up",8):"Green",("Up",2):"Blue",("Front",2):"White",("Back",2):"White"}
t0=time.time()
for face,col in FACES:
    tapdesc(f"{face} face",0.8)
    for pos in range(1,10):
        if pos==5: continue
        nodes=d.dump(); tgt=None
        for n in nodes:
            c=n.get("content-desc","")
            if re.search(rf"sticker, {face.lower()} face, position {pos}$",c): tgt=n;break
        if not tgt: print("no sticker",face,pos); continue
        d.tap(tgt); time.sleep(0.5)
        want=FLIP.get((face,pos),col)
        nodes=d.dump(); sw=None
        for n in nodes:
            if n.get("content-desc","")==want and n["b"][1]>0: sw=n;break
        if sw: d.tap(sw); time.sleep(0.4)
        else: print("no swatch",want)
    print("painted",face,"%.0fs"%(time.time()-t0),flush=True)
    if face=="Up": S("05b-editor-up",0.5)
S("05c-editor-back",1)
nodes=d.dump(); acc=[n for n in nodes if n.get("text","")=="Accept"]
if acc: d.tap(acc[0]); time.sleep(6); S("08-playback",2)
n=d.find(d.dump(),desc="Play")
if n: d.tap(n); time.sleep(6); S("09-playback-running",0.5)
print("done")
