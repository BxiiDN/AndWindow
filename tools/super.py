# Copy the system partition out of an emulator system.img (GPT > super > system).
import struct,sys
src,out=sys.argv[1:]
f=open(src,'rb')
f.seek(512*2); e=f.read(128*16)
for i in range(16):
    x=e[i*128:i*128+128]; first,last=struct.unpack('<QQ',x[32:48]); name=x[56:].decode('utf-16le').rstrip('\0')
    if name=='super': base=first*512
f.seek(base+4096); assert struct.unpack('<I',f.read(4))[0]==0x616c4467
f.seek(base+4096+4096*2); h=f.read(65536)
hs=struct.unpack('<I',h[8:12])[0]
po,pn,ps,eo,en,es=struct.unpack('<6I',h[80:104]); T=h[hs:]
for i in range(pn):
    p=T[po+i*ps:]; name=p[:36].rstrip(b'\0').decode(); fe,ne=struct.unpack('<II',p[40:48]); print(name,ne)
    if name.startswith('system') and not name.startswith('system_'):
        with open(out,'wb') as o:
            for k in range(fe,fe+ne):
                n,t,d=struct.unpack('<QIQ',T[eo+k*es:eo+k*es+20]); f.seek(base+d*512); left=n*512
                while left: b=f.read(min(left,1<<24)); o.write(b); left-=len(b)
