import numpy as np,json,wave,sys
S=sys.argv[1];R=44100;info=json.load(open(S+'/info.json'));film=json.load(open(S+'/film/film.json'));L=int(info['total']/30*R);mix=np.zeros(L+R*3)
def put(a,t,g):
    i=int(t*R);a=a[:max(0,len(mix)-i)];mix[i:i+len(a)]+=a*g
def tone(f,d,duty=.5,dec=6):
    t=np.arange(int(d*R))/R;return np.where((t*f)%1<duty,1.,-1.)*np.exp(-t*dec)*np.minimum(1,t*400)
def tri(f,d):
    t=np.arange(int(d*R))/R;return (2*np.abs(2*((t*f)%1)-1)-1)*np.exp(-t*3)
rng=np.random.default_rng(1)
def kick():
    t=np.arange(int(.22*R))/R;return np.sin(2*np.pi*(45*t+110*(1-np.exp(-t*28))/28))*np.exp(-t*14)
def hat(d=.05,k=70): t=np.arange(int(d*R))/R;return np.diff(rng.uniform(-1,1,len(t)+1))*np.exp(-t*k)
def snare(): t=np.arange(int(.18*R))/R;return (rng.uniform(-1,1,len(t))*.7+np.sin(2*np.pi*190*t)*.5)*np.exp(-t*22)
n=lambda m:440*2**((m-69)/12)
b=60/140;drop=8.6;end=info['end'];T=info['total']/30
chords=[(45,[57,60,64]),(41,[53,57,60]),(48,[55,60,64]),(43,[55,59,62])]
mel=[76,0,76,79,0,76,74,72, 72,0,72,76,0,74,72,69, 67,0,72,76,0,79,76,72, 74,0,74,79,0,78,74,71]
t=0;i=0
while t<T-.8:
    e=t;bar=int((e-0)//(4*b))%4;root,ch=chords[bar];q=i%8;full=e>=drop-.05
    if e<end+3.6:
        put(tone(n(ch[i%3]+12),.12,.25,16),e,.05 if not full else .045)
        if full or e>2.6: put(tri(n(root-(0 if q%4 else 12)+0),.2),e,.16)
        if full:
            if q%2==0: put(kick(),e,.5)
            if q in(2,6): put(snare(),e,.2)
            put(hat(),e,.06)
            m=mel[i%32]
            if m: put(tone(n(m),.2,.5,7),e,.06)
        elif e>4.4 and q%4==0: put(kick(),e,.4)
    t+=b/2;i+=1
for c in(57,64,69,76): put(tone(n(c),1.6,.5,2.2),end+3.7,.06)
def snd(s):
    a=np.frombuffer(open(f'{S}/film/{s}.raw','rb').read(),'<i2')/32768.;return np.interp(np.arange(0,len(a),22050/R),np.arange(len(a)),a)
for k,at in enumerate(info['at']):
    for tt,s in film['clips'][info['ord'][k]]['sounds']: put(snd(s),at+tt,.75 if s=='BOOM' else .9)
put(snd('ZAP'),2.6,.6);put(snd('ZAP'),4.4,.5);put(snd('BOOM'),7.15,.7);put(snd('BOOM'),end+.2,.6)
mix=mix[:L];mix=np.tanh(mix*1.25)*.85;mix[-int(.4*R):]*=np.linspace(1,0,int(.4*R))
w=wave.open(S+'/a.wav','wb');w.setnchannels(1);w.setsampwidth(2);w.setframerate(R);w.writeframes((mix*32767).astype('<i2').tobytes())
