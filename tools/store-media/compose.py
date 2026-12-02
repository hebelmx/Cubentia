import subprocess,sys,os,json
V=os.path.expanduser(sys.argv[1]); OUT=os.path.join(V,"promo"); os.makedirs(OUT,exist_ok=True)
FB="/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"; FM="/usr/share/fonts/truetype/noto/NotoSans-Medium.ttf"
BG="0x14151a"
def esc(t): return t.replace("\\","\\\\").replace(":","\\:").replace("'","\u2019").replace("%","\\%")
def scene(name,src,ss,dur,caption,sub=None):
    out=f"{OUT}/{name}.mp4"
    cap=esc(caption)
    # wrap caption manually at ~24 chars per line for the left column
    import textwrap
    lines=textwrap.wrap(caption,26)
    dt=[]
    y=380-34*len(lines)
    for i,l in enumerate(lines):
        dt.append(f"drawtext=fontfile={FB}:text='{esc(l)}':fontcolor=white:fontsize=64:x=130:y={y+i*84}")
    if sub:
        dt.append(f"drawtext=fontfile={FM}:text='{esc(sub)}':fontcolor=0xb9b5ff:fontsize=34:x=130:y={y+len(lines)*84+30}")
    dt.append(f"drawtext=fontfile={FB}:text='Cubentia':fontcolor=0xa48cff:fontsize=44:x=130:y=70")
    vf=(f"[0:v]fps=30,trim=start={ss}:duration={dur},setpts=PTS-STARTPTS,crop=1080:2140:0:110,scale=-2:980[ph];"
        f"color=c={BG}:s=1920x1080:r=30[bg];[bg][ph]overlay=W-w-150:(H-h)/2:shortest=1:eof_action=repeat,"+",".join(dt)+
        f",fade=t=in:st=0:d=0.3,fade=t=out:st={dur-0.3}:d=0.3,format=yuv420p[v]")
    subprocess.run(["ffmpeg","-y","-v","error","-i",src,"-filter_complex",vf,"-map","[v]","-t",str(dur),"-an","-c:v","libx264","-crf","20","-preset","medium",out],check=True)
    print("scene",name,out,flush=True)
def endcard(name,lines,dur=6):
    out=f"{OUT}/{name}.mp4"
    dt=[f"drawtext=fontfile={FB}:text='Cubentia':fontcolor=0xa48cff:fontsize=64:x=(w-text_w)/2:y=250"]
    y=400
    for l,size,col in lines:
        dt.append(f"drawtext=fontfile={FB}:text='{esc(l)}':fontcolor={col}:fontsize={size}:x=(w-text_w)/2:y={y}"); y+=size+34
    vf=f"color=c={BG}:s=1920x1080:r=30:d={dur},"+",".join(dt)+f",fade=t=in:st=0:d=0.3,fade=t=out:st={dur-0.3}:d=0.3,format=yuv420p"
    subprocess.run(["ffmpeg","-y","-v","error","-f","lavfi","-i",vf.split(",")[0],"-vf",",".join(vf.split(",")[1:]),"-t",str(dur),"-an","-c:v","libx264","-crf","20",out],check=True)
    print("endcard",name,flush=True)
if __name__=="__main__":
    spec=json.load(open(sys.argv[2]))
    for s in spec["scenes"]: scene(**s)
    if "endcard" in spec: endcard(**spec["endcard"])
    names=[s["name"] for s in spec["scenes"]]+([spec["endcard"]["name"]] if "endcard" in spec else [])
    open(f"{OUT}/list.txt","w").write("".join(f"file '{OUT}/{n}.mp4'\n" for n in names))
    subprocess.run(["ffmpeg","-y","-v","error","-f","concat","-safe","0","-i",f"{OUT}/list.txt","-c","copy",f"{OUT}/promo-1920x1080.mp4"],check=True)
    print("final",f"{OUT}/promo-1920x1080.mp4")
