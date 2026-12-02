"""Builds the voiced promo: python3 compose_voiced.py <clips-dir> <out-dir> <voice.wav>

<clips-dir> holds the scene recordings made by video.py (B-lesson.mp4, D-playback.mp4, F-library.mp4). The scene
boundaries and caption times below were measured on the tightened voice-over of 2026-12-02; change them for a new
recording (transcribe it with word timestamps to find the sentence times). Captions are the narrator's exact words."""
import subprocess,os,textwrap,sys
V=sys.argv[1]; ROOT=sys.argv[2]; AUDIO=sys.argv[3]; OUT=os.path.join(ROOT,"parts"); os.makedirs(OUT,exist_ok=True)
FB="/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"; FM="/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf"; BG="0x14151a"
def esc(t): return t.replace("\\","\\\\").replace(":","\\:").replace("'","\u2019").replace("%","\\%")
def caps(items,x,ybase,size,wrap,color="white",font=FB,center=False):
    out=[]
    for text,a,b in items:
        lines=text.split('|') if '|' in text else textwrap.wrap(text,wrap); y0=ybase-int(len(lines)*size*1.3/2)
        for i,l in enumerate(lines):
            xs="(w-text_w)/2" if center else str(x)
            out.append(f"drawtext=fontfile={font}:text='{esc(l)}':fontcolor={color}:fontsize={size}:x={xs}:y={y0+int(i*size*1.3)}:enable='between(t,{a},{b})'")
    return out
def scene(name,src,ss,dur,items):
    dt=caps(items,130,420,54,30)+[f"drawtext=fontfile={FB}:text='Cubentia':fontcolor=0xa48cff:fontsize=44:x=130:y=70"]
    vf=(f"[0:v]fps=30,trim=start={ss}:duration={dur},setpts=PTS-STARTPTS,crop=1080:2140:0:110,scale=-2:980[ph];"
        f"color=c={BG}:s=1920x1080:r=30[bg];[bg][ph]overlay=W-w-150:(H-h)/2:shortest=1:eof_action=repeat,"+",".join(dt)+
        f",fade=t=in:st=0:d=0.3,fade=t=out:st={round(dur-0.3,2)}:d=0.3,format=yuv420p[v]")
    subprocess.run(["ffmpeg","-y","-v","error","-i",f"{V}/{src}","-filter_complex",vf,"-map","[v]","-t",str(dur),"-an","-c:v","libx264","-crf","20","-preset","medium",f"{OUT}/{name}.mp4"],check=True); print("scene",name,flush=True)
def endcard(name,dur,lines,final,note):
    dt=caps(lines,0,430,64,34,center=True)+caps(final,0,560,96,20,color="0xa48cff",center=True)+caps(note,0,990,34,70,color="0xb9b5ff",font=FM,center=True)
    vf=f"color=c={BG}:s=1920x1080:r=30:d={dur},"+",".join(dt)+f",fade=t=in:st=0:d=0.3,fade=t=out:st={round(dur-0.4,2)}:d=0.4,format=yuv420p"
    parts=vf.split(",",1)
    subprocess.run(["ffmpeg","-y","-v","error","-f","lavfi","-i",parts[0],"-vf",parts[1],"-t",str(dur),"-an","-c:v","libx264","-crf","20",f"{OUT}/{name}.mp4"],check=True); print("endcard",name,flush=True)
# timeline (seconds) from the tightened audio; scene boundaries sit in the pauses
scene("v1","B-lesson.mp4",0.6,10.95,[("I love cubes, even though I'm not that fast.",0.0,4.9),("I built Cubentia to take you from a scrambled cube to your first solve.",5.45,10.55)])
scene("v2","D-playback.mp4",2.0,11.84,[("You can enter your cube colors, or just take a few pictures, and watch the solution play back,",0.55,7.15),("move by move, at your speed, with visual guides.",7.5,11.4)])
scene("v3","F-library.mp4",2.0,11.38,[("Have you stopped practicing for a few years and forgot some moves?",0.5,4.7),("Don't worry. Browse all last-layer algorithms with 3D demonstrations.",5.4,10.9)])
endcard("v4",10.31,[("Open source.|No ads. No tracking. No subscriptions.",0.55,4.6),("And the camera never saves a picture.",5.3,8.1)],[("Cubentia",8.6,10.31)],[("Quick Scan and Placement are in beta.",0.4,10.31)])
names=["v1","v2","v3","v4"]
open(f"{OUT}/list.txt","w").write("".join(f"file '{OUT}/{n}.mp4'\n" for n in names))
subprocess.run(["ffmpeg","-y","-v","error","-f","concat","-safe","0","-i",f"{OUT}/list.txt","-c","copy",f"{OUT}/silent.mp4"],check=True)
subprocess.run(["ffmpeg","-y","-v","error","-i",f"{OUT}/silent.mp4","-i",AUDIO,"-map","0:v","-map","1:a","-c:v","copy","-c:a","aac","-b:a","160k","-shortest",os.path.join(ROOT,"cubentia-promo-voiced.mp4")],check=True)
print("final")
