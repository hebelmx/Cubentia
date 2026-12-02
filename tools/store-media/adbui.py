import subprocess,re,sys,time
ADB=[__import__("os").path.expanduser("~/Android/Sdk/platform-tools/adb")]
class Dev:
    def __init__(s,serial): s.s=serial
    def sh(s,*a,check=False): return subprocess.run(ADB+["-s",s.s,"shell",*a],capture_output=True,text=True).stdout
    def dump(s):
        s.sh("uiautomator","dump","/sdcard/u.xml")
        x=subprocess.run(ADB+["-s",s.s,"exec-out","cat","/sdcard/u.xml"],capture_output=True,text=True).stdout
        out=[]
        for m in re.finditer(r'<node ([^>]*?)/?>',x):
            a=dict(re.findall(r'([\w-]+)="([^"]*)"',m.group(1)))
            b=re.findall(r"\d+",a.get("bounds",""))
            if len(b)==4: a["b"]=tuple(map(int,b)); out.append(a)
        return out
    def find(s,nodes,text=None,rid=None,desc=None):
        for n in nodes:
            if text is not None and n.get("text","").strip().lower()==text.lower(): return n
            if rid is not None and n.get("resource-id","").endswith(rid): return n
            if desc is not None and desc.lower() in n.get("content-desc","").lower(): return n
    def tap(s,n):
        x0,y0,x1,y1=n["b"]; s.sh("input","tap",str((x0+x1)//2),str((y0+y1)//2))
    def tap_text(s,text,wait=1.5,**k):
        n=s.find(s.dump(),text=text,**k)
        if not n: return False
        s.tap(n); time.sleep(wait); return True
    def shot(s,path):
        d=subprocess.run(ADB+["-s",s.s,"exec-out","screencap","-p"],capture_output=True).stdout
        open(path,"wb").write(d)
    def texts(s,nodes=None):
        return [(n.get("text") or n.get("content-desc")) for n in (nodes or s.dump()) if (n.get("text") or n.get("content-desc"))]
