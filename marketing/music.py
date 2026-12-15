import numpy as np, wave
sr=44100; D=36; n=sr*D; t=np.arange(n)/sr; out=np.zeros((n,2))
rng=np.random.default_rng(7)
def add(sig,at,gain=1.0,pan=0.0):
    i=int(at*sr)
    if i>=n: return
    j=min(n,i+len(sig)); s=sig[:j-i]*gain
    out[i:j,0]+=s*(1-pan)/1; out[i:j,1]+=s*(1+pan)/1
def env(L,a=0.01,r=0.3):
    x=np.arange(int(L*sr))/sr; return np.minimum(1,x/a)*np.exp(-x/r)
f=lambda m:440*2**((m-69)/12)
bpm=110; beat=60/bpm
# chords Am F C G (midi)
ch=[[57,60,64],[53,57,60],[48,52,55],[55,59,62]]
bar=beat*4
k=0; tt=0.0
while tt<D:
    c=ch[k%4]; L=bar+0.5; x=np.arange(int(L*sr))/sr
    e=np.minimum(1,x/0.4)*np.minimum(1,np.maximum(0,(L-x)/0.5))
    pad=sum(np.sin(2*np.pi*f(m)*x)+0.4*np.sin(2*np.pi*f(m)*2.003*x)+0.3*np.sin(2*np.pi*f(m+12)*x*1.002) for m in c)*e
    add(pad,tt,0.035)
    bass=np.sin(2*np.pi*f(c[0]-12)*x)*e; add(bass,tt,0.09)
    # arp
    for s in range(8):
        m=c[s%3]+12+(12 if s in(3,7) else 0); L2=beat/2; x2=np.arange(int(L2*1.5*sr))/sr
        add(np.sin(2*np.pi*f(m)*x2)*np.exp(-x2/0.12)*(0.5+0.5*np.sin(2*np.pi*3*x2)),tt+s*beat/2,0.045,0.3*(-1)**s)
    tt+=bar; k+=1
intro=bar  # drums start after first bar
b=intro
while b<D-1.5:
    L=0.35; x=np.arange(int(L*sr))/sr
    kick=np.sin(2*np.pi*(45+90*np.exp(-x/0.04))*x)*np.exp(-x/0.12); add(kick,b,0.35)
    hat=rng.standard_normal(int(0.05*sr)); hat=np.diff(hat,prepend=0)*np.exp(-np.arange(len(hat))/sr/0.015); add(hat,b+beat/2,0.05)
    if round((b-intro)/beat)%2==1:
        sn=rng.standard_normal(int(0.2*sr))*np.exp(-np.arange(int(0.2*sr))/sr/0.06); add(sn,b,0.08)
    b+=beat
def whoosh(at,L=0.7,g=0.12):
    x=np.arange(int(L*sr))/sr; nz=rng.standard_normal(len(x))
    nz=np.convolve(nz,np.ones(30)/30,'same'); e=np.sin(np.pi*x/L)**2; add(nz*e,at-L*0.6,g)
for s in [4,8.5,12,17,22,26.5,30.5]: whoosh(s)
for s in [5.3,5.8,6.3,6.8]: whoosh(s+0.25,0.3,0.06)
def ding(at,m,g=0.18):
    x=np.arange(int(1.2*sr))/sr; add((np.sin(2*np.pi*f(m)*x)+0.5*np.sin(2*np.pi*f(m+7)*x)+0.3*np.sin(2*np.pi*f(m+12)*x))*np.exp(-x/0.35),at,g)
x=np.arange(int(0.05*sr))/sr; add(np.sin(2*np.pi*1800*x)*np.exp(-x/0.008),13.6,0.3)
ding(14.1,84); ding(14.25,88,0.12); ding(26.8+1.1,81); ding(8.7,76,0.16); ding(31.4,83,0.15)
# boom at logo
x=np.arange(int(1.5*sr))/sr; add(np.sin(2*np.pi*(40+60*np.exp(-x/0.1))*x)*np.exp(-x/0.5),8.6,0.4)
fade=np.minimum(1,np.minimum(t/0.3,(D-t)/2.0)); out*=fade[:,None]
out/=np.max(np.abs(out))*1.12
w=wave.open('music.wav','wb'); w.setnchannels(2); w.setsampwidth(2); w.setframerate(sr)
w.writeframes((out*32767).astype('<i2').tobytes()); w.close()
