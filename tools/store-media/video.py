import sys,os,time,re,subprocess
sys.path.insert(0,os.path.dirname(__file__))
from adbui import *
serial,out=sys.argv[1:3]; os.makedirs(out,exist_ok=True)
d=Dev(serial)
ADB=os.path.expanduser("~/Android/Sdk/platform-tools/adb")
def center(n): x0,y0,x1,y1=n["b"]; return ((x0+x1)//2,(y0+y1)//2)
def find_text(t): return d.find(d.dump(),text=t)
def find_desc(t): return d.find(d.dump(),desc=t)
def tap(pt): d.sh("input","tap",str(pt[0]),str(pt[1]))
def start_rec(name):
    d.sh("rm","-f",f"/sdcard/{name}.mp4")
    p=subprocess.Popen([ADB,"-s",serial,"shell","screenrecord","--bit-rate","12000000","--time-limit","90",f"/sdcard/{name}.mp4"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    time.sleep(1.2); return p
def stop_rec(p,name):
    time.sleep(0.8); d.sh("pkill","-2","screenrecord"); time.sleep(2.0)
    try: p.wait(timeout=10)
    except Exception: p.kill()
    subprocess.run([ADB,"-s",serial,"pull",f"/sdcard/{name}.mp4",f"{out}/{name}.mp4"],capture_output=True); print("recorded",name,flush=True)
def launch(clear=False):
    if clear: d.sh("pm","clear","com.exxerpro.cubentia")
    d.sh("am","force-stop","com.exxerpro.cubentia"); time.sleep(0.5)
    d.sh("am","start","-n","com.exxerpro.cubentia/dev.cubentia.app.MainActivity"); time.sleep(4.5)
mode=sys.argv[3]
if mode=="prep":
    # paint a cube off camera and accept, leaving Solution Playback ready
    launch(True); d.tap_text("I'm new",wait=3); d.tap_text("Solve",wait=2); d.tap_text("Enter colors",wait=2)
    FACES=[("Up","White"),("Right","Red"),("Front","Green"),("Down","Yellow"),("Left","Orange"),("Back","Blue")]
    FLIP={("Up",8):"Green",("Up",2):"Blue",("Front",2):"White",("Back",2):"White"}
    for face,col in FACES:
        n=d.find(d.dump(),desc=f"{face} face")
        if n: d.tap(n); time.sleep(0.8)
        for pos in range(1,10):
            if pos==5: continue
            tgt=None
            for n in d.dump():
                if re.search(rf"sticker, {face.lower()} face, position {pos}$",n.get("content-desc","")): tgt=n;break
            if not tgt: continue
            d.tap(tgt); time.sleep(0.5)
            want=FLIP.get((face,pos),col); sw=None
            for n in d.dump():
                if n.get("content-desc","")==want and n["b"][1]>0: sw=n;break
            if sw: d.tap(sw); time.sleep(0.4)
        print("painted",face,flush=True)
    acc=[n for n in d.dump() if n.get("text","")=="Accept"]
    if acc: d.tap(acc[0]); time.sleep(6)
    print("prep done; playback ready:", bool(d.find(d.dump(),desc="Play")),flush=True)
    if len(sys.argv)>4 and sys.argv[4]=="record":
        nodes=d.dump(); play=d.find(nodes,desc="Play")
        pp=center(play); sp2=d.find(nodes,text="2×")
        p=start_rec("D-playback"); time.sleep(2.5); tap(pp); time.sleep(9)
        if sp2: tap(center(sp2)); time.sleep(5)
        stop_rec(p,"D-playback")
        # back to start: pause and restart so the physical-mode scene starts clean
        nodes=d.dump(); pause=d.find(nodes,desc="Pause")
        if pause: tap(center(pause)); time.sleep(1)
        p=start_rec("E-physical"); time.sleep(1.5)
        sw=d.find(d.dump(),text="Physical mode")
        if sw: tap((sw["b"][2]+150,(sw["b"][1]+sw["b"][3])//2))
        time.sleep(5); stop_rec(p,"E-physical")
elif mode=="scenes":
    # A: welcome -> learn
    launch(True)
    nodes=d.dump(); im=d.find(nodes,text="I'm new"); p_im=center(im)
    p=start_rec("A-welcome-learn"); time.sleep(2.5); tap(p_im); time.sleep(4.5); stop_rec(p,"A-welcome-learn")
    # B: lesson with cube turns
    nodes=d.dump(); step=d.find(nodes,text="Tell centers, edges and corners apart, then turn the top face."); p_step=center(step)
    tap(p_step); time.sleep(3); nodes=d.dump()
    pts=[center(d.find(nodes,desc=x)) for x in ("R: right face clockwise","U: up face clockwise","R prime: right face counter-clockwise","U prime: up face counter-clockwise") if d.find(nodes,desc=x)]
    p=start_rec("B-lesson"); time.sleep(2)
    for pt in pts*2: tap(pt); time.sleep(1.3)
    time.sleep(1.5); stop_rec(p,"B-lesson")
    d.sh("input","keyevent","KEYCODE_BACK"); time.sleep(1.5)
    # C: Solve tab and Enter colors editor
    d.tap_text("Solve",wait=2); nodes=d.dump(); ec=center(d.find(nodes,text="Enter colors"))
    p=start_rec("C-solve-editor"); time.sleep(2.5); tap(ec); time.sleep(2.5)
    for pos in (1,2,3):
        for n in d.dump():
            pass
        break
    time.sleep(2.5); stop_rec(p,"C-solve-editor")
    print("scenes A-C done")
elif mode=="playback":
    launch(False)
    nodes=d.dump(); play=d.find(nodes,desc="Play")
    if not play: print("no Play control; playback not restored"); sys.exit(1)
    pp=center(play); sp2=d.find(nodes,text="2×"); phys=d.find(nodes,text="Physical mode")
    p=start_rec("D-playback"); time.sleep(2.5); tap(pp); time.sleep(9)
    if sp2: tap(center(sp2)); time.sleep(5)
    stop_rec(p,"D-playback")
    # E: physical mode
    p=start_rec("E-physical"); time.sleep(1.5)
    sw=d.find(d.dump(),text="Physical mode")
    if sw: tap((sw["b"][2]+150, (sw["b"][1]+sw["b"][3])//2))
    time.sleep(5); stop_rec(p,"E-physical")
elif mode=="physical":
    launch(False)
    d.tap_text("Tell centers, edges and corners apart, then turn the top face.",wait=3)
    sw=d.find(d.dump(),desc="Physical mode"); pt=center(sw)
    p=start_rec("G-physical"); time.sleep(2.0); tap(pt); time.sleep(6.5); stop_rec(p,"G-physical")
elif mode=="library":
    launch(False); d.tap_text("Library",wait=3)
    nodes=d.dump(); oll=center(d.find(nodes,text="OLL 1"))
    p=start_rec("F-library"); time.sleep(2.5)
    d.sh("input","swipe","540","1700","540","900","600"); time.sleep(2)
    d.sh("input","swipe","540","900","540","1700","600"); time.sleep(1.5)
    tap(oll); time.sleep(3)
    play=d.find(d.dump(),desc="Play")
    if play: tap(center(play)); time.sleep(8)
    stop_rec(p,"F-library")
print("done")
