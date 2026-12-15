"""Generate original demo tracks and sleeves. Does not download or embed third-party media."""
from pathlib import Path
import json, math, random, tempfile, subprocess, wave
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter
from array import array

ROOT=Path(__file__).resolve().parents[1]/"Spotless.Windows"/"Assets"
ROOT.mkdir(exist_ok=True)
demo=ROOT/"Demo";demo.mkdir(exist_ok=True)
artfont="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
arr=[
("First Light","Glass Tapes","First Light","warm",24,58, "#322023", "#e89548", ["The light comes in slowly", "Nothing moves but the sky", "Let the room breathe"]),
("Blue Hour","Paper Signal","Blue Hour","ocean",26,54,"#0d2037","#70b9d7",["The water folds into blue", "The window holds the last light", "Stay here a little longer"]),
("Soft Focus","Kite & Thread","Soft Focus","prism",22,63,"#382734","#efa0c0",["Passing shapes and softer edges", "We remember what we keep", "Let the silence settle"]),
("Night Lines","Nocturne Study","Night Lines","noir",25,52,"#20203b","#8d83dc",["There is room between the lights", "A road without a turning", "We draw a line across the dark"]),
("Open Window","Paper Signal","Open Window","mint",23,61,"#142a23","#b9d7a2",["Green shadows by the wall", "I can hear the evening", "Leave the window open"])]
def hexrgb(c): return [int(c[i:i+2],16) for i in (1,3,5)]
def sleeve(folder,i,alb,c1,c2):
 rng=np.random.default_rng(110+i);n=640;x,y=np.meshgrid(np.linspace(0,1,n),np.linspace(0,1,n))
 base=np.array(hexrgb(c1));light=np.array(hexrgb(c2));t=np.clip(.8*np.exp(-((x-.72+i*.06)**2+(y-.33)**2)*7)+.18*np.sin(x*2+y*3+i),0,1)
 grain=rng.normal(0,1.6,(n,n))
 a=np.uint8(np.clip(base+t[:,:,None]*(light-base)+grain[:,:,None],0,255))
 im=Image.fromarray(a).convert('RGBA');layer=Image.new('RGBA',im.size);d=ImageDraw.Draw(layer)
 if i%2==0:
  for r in range(8,240,11):
   cx=329+int(r*.19);cy=300+int(r*.035);d.arc((cx-r,cy-r,cx+r,cy+r),40+i*17,330-i*8,fill=(235,237,223,96-int(r*.23)),width=2)
 else:
  for p in range(12,325,9):
   pts=[(int(k),int(258+ p*.62+19*math.sin(k/67+p/65)+11*math.sin(k/28-p*0.025))) for k in range(18,625,4)]
   d.line(pts,fill=(208,244,247,72-max(0,int(p*.11))),width=2)
 im=Image.alpha_composite(im,layer)
 d=ImageDraw.Draw(im);font=ImageFont.truetype(artfont,43);small=ImageFont.truetype(artfont,15)
 d.text((42,502),alb,fill='#f7f4e9',font=font);d.text((43,575),'S P O T L E S S     /     S T U D I O   %02d'%(i+1),fill='#f7eee2',font=small)
 im.convert('RGB').save(folder/"cover.jpg",quality=92)
def audio(folder,i,title,artist,album,seconds,key,lines):
    sr=44100 if i%2==0 else 48000
    t=np.arange(int(sr*seconds),dtype=np.float64)/sr
    v=np.zeros(t.shape)
    for j, semi in enumerate((0,3 if i%2 else 4,7,12)):
        phase=2*math.pi * (440*2**((key+semi-69)/12))*t
        v+=(.11/(1+.41*j))*(.59+.41*np.sin(t*(.96+j*.15)+j))*np.sin(phase+.16*np.sin(t*1.3+j))
    for beat in np.arange(.3,seconds-1,.56+i*.04):
        q=t-beat; m=(q>=0)&(q<.45); z=q[m];v[m]+=.07*np.sin(2*math.pi*(54*z-15*z*z))*np.exp(-z*12)*(1-np.exp(-z*140))
    env=np.minimum(1,np.minimum(t/.31,(seconds-t)/.6))
    norm=v*env
    inter=np.column_stack((norm,norm*.94+.028*np.sin(2*math.pi*220*t)*env))
    pcm=np.int16(np.clip(inter,-1,1)*32766)
    name=title+".flac"
    with tempfile.TemporaryDirectory() as tmp:
        p=Path(tmp)/"audio.wav"
        with wave.open(str(p),"wb") as f: f.setnchannels(2);f.setsampwidth(2);f.setframerate(sr);f.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg","-v","error","-y","-i",str(p),"-c:a","flac","-compression_level","7",
          "-metadata",f"title={title}","-metadata",f"artist={artist}","-metadata",f"album={album}","-metadata",f"album_artist={artist}",
          "-metadata","date=2026","-metadata","track=1","-metadata","comment=Original synthetic Spotless preview audio",str(folder/name)],check=True)
    (folder/(title+".lrc")).write_text(f"[ti:{title}]\n[ar:{artist}]\n[00:00.00]Instrumental demo · illustrative cues\n"+"\n".join(f"[00:{4+6*j:02d}.00]{l}" for j,l in enumerate(lines))+"\n",encoding="utf-8")
    return name
metadata=[]
for i,(title,artist,album,slug,seconds,key,c1,c2,lines) in enumerate(arr):
 folder=demo/slug;folder.mkdir(exist_ok=True);sleeve(folder,i,album,c1,c2)
 name=audio(folder,i,title,artist,album,seconds,key,lines)
 metadata.append(dict(path=f"{slug}/{name}",art=f"{slug}/cover.jpg",lyrics=f"{slug}/{title}.lrc",title=title,artist=artist,album=album,seconds=seconds))
(demo/"demo.json").write_text(json.dumps(metadata,indent=2)+"\n")
ico=Image.new("RGBA",(512,512));d=ImageDraw.Draw(ico)
d.rounded_rectangle((30,30,482,482),radius=116,fill="#101714")
pts=[(123,292),(144,292),(151,218),(165,201),(179,215),(180,287),(187,307),(203,311),(214,286),(217,172),(227,145),(243,145),(253,164),(255,300),(266,324),(283,318),(294,291),(298,213),(309,196),(324,196),(335,218),(338,282),(352,300),(387,300)]
d.line(pts,fill="#3de77c",width=22,joint="curve")
for x,y in [pts[0],pts[-1]]:d.ellipse((x-11,y-11,x+11,y+11),fill="#3de77c")
ico.save(ROOT/"Spotless.ico",sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
ico.save(ROOT/"Spotless.png")
