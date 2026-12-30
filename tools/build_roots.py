#!/usr/bin/env python3
"""Builds app/src/main/assets/roots.txt, the data behind "الكشف في المعاجم" (word -> root).

usage: build_roots.py SRC DICTIONARIES OUT      (SRC as for build_dictionaries.py)

The affix, stem and compatibility tables are the AraMorph 1.0 lexicon ((c) 2002 QAMUS LLC, (c) 2002 Trustees of
the University of Pennsylvania, GPL-2.0). Its root headings are checked letter by letter against each word; where
they cannot be right the root comes from Arramooz (GPL) or from a regular pattern of a root that the classical
dictionaries list. Sizes of the classical articles tell common roots from rare ones.
"""
import sys, re, collections, unicodedata, sqlite3, zipfile, struct
from collections import defaultdict
from functools import lru_cache
SRC, DICTS, OUT = sys.argv[1:4]

AR_MAP = str.maketrans({'أ':'ا','إ':'ا','آ':'ا','ٱ':'ا','ى':'ي','ة':'ه','ؤ':'و','ئ':'ي','ـ':None})
def norm(s):
    s = unicodedata.normalize('NFKC', s).translate(AR_MAP)
    s = ''.join(c for c in unicodedata.normalize('NFD', s) if not unicodedata.combining(c))
    s = re.sub(r"[^\w\s]", ' ', s.lower()).replace('_', ' ')
    return ' '.join(s.split())
BW = dict(zip("'|>&<}AbptvjHxd*rzs$SDTZEg_fqklmnhwYyFNKauio~`{", 'ءآأؤإئابةتثجحخدذرزسشصضطظعغـفقكلمنهوىيًٌٍَُِّْٰٱ'))
# order above: a u i o ~ map to fatha, damma, kasra, sukun, shadda
BW.update({'F':'ً','N':'ٌ','K':'ٍ','a':'َ','u':'ُ','i':'ِ','o':'ْ','~':'ّ','`':'ٰ','{':'ٱ'})
def bw(s): return ''.join(BW.get(c, c) for c in s).replace('ٱ', 'ا')
D=SRC+'/mujamalat/db/ar_en_data/'
rows=lambda f:[l.rstrip('\n').split('\t') for l in open(D+f,encoding='utf8',errors='replace') if not l.startswith(';') and l.strip('\n')]
PRE=defaultdict(list);SUF=defaultdict(list)
for r in rows('dictprefixes'): PRE[norm(bw(r[0])) if r[0] else ''].append((bw(r[0]),bw(r[1]),r[2],r[3]))
for r in rows('dictsuffixes'): SUF[norm(bw(r[0])) if r[0] else ''].append((bw(r[0]),bw(r[1]),r[2],r[3]))
AB={tuple(l.split()) for l in open(D+'tableab') if l[0]!=';' and l.strip()}
AC={tuple(l.split()) for l in open(D+'tableac') if l[0]!=';' and l.strip()}
BC={tuple(l.split()) for l in open(D+'tablebc') if l[0]!=';' and l.strip()}
ST=defaultdict(list); root=lem=None
for l in open(D+'dictstems',encoding='utf8',errors='replace'):
    l=l.rstrip('\n')
    if l.startswith(';--- '): t=l[5:].split(); root=bw(re.sub(r'[^\x21-\x7e]','',t[0])) if t else None; lem=None; continue
    if l.startswith(';; '): lem=re.sub(r'(?:-[aiuo]+)?_\d+$','',l[3:].strip()); continue
    if l.startswith(';'): continue
    p=l.split('\t')
    if len(p)>=4: ST[norm(bw(p[0]))].append((bw(p[0]),bw(p[1]),p[2],root,bw(lem or ''),p[3]))
marks=re.compile('[\u064b-\u0652\u0670\u0640]')
HZ=str.maketrans({c:'ء' for c in 'أإؤئآ'}); WEAK='اوي'
def flat(v):  # letters of a vocalised word, shadda doubled, hamza unified
    o=[]
    for c in unicodedata.normalize('NFC',v).replace('\u0670',''):
        if c=='ّ' :
            if o:o.append(o[-1])
        elif '\u064b'<=c<='\u0652' or c=='ـ': pass
        elif c=='آ': o+=['ء','ا']
        else: o.append({'أ':'ء','إ':'ء','ؤ':'ء','ئ':'ء','ى':'ا','ة':'ه','ٱ':'ا'}.get(c,c))
    return ''.join(o)
AUG=set('سءلتمونيها')
def align(root,word):
    """cheapest way to find the root's letters in the word; None if impossible. returns cost,[index or None]"""
    R=root.translate(HZ);W=word;n,m=len(R),len(W);INF=99
    from functools import lru_cache
    def extra(j):
        c=W[j]
        if c in AUG: return .1
        if c=='ط' and j and W[j-1] in 'صضطظ': return .1
        if c=='د' and j and W[j-1] in 'زذد': return .1
        if j and W[j-1]==c: return .1
        if j+1<m and W[j+1]==c: return .1
        if j>1 and W[j-2]==c and W[j-1]=='ا': return .15
        return INF
    def sub(a,j):
        c=W[j]
        if a==c: return 0
        if a in WEAK and c in WEAK: return 1
        if a in 'وي' and c=='ء': return 1.2
        if a=='ء' and c in WEAK: return 1.1
        if a in 'وي' and c=='ت' and j<=2: return 1 if (j+1<m and W[j+1]=='ت') or (j and W[j-1]=='ت') else 1.6
        if a=='ء' and c=='ت' and j<=2 and j+1<m and W[j+1]=='ت': return 1.6
        if a in 'ذثظطدصضز' and c in 'دتطظ' and j<=2 and ((j+1<m and W[j+1]==c)): return 1.5
        return INF
    @lru_cache(None)
    def f(i,j):
        if i==n:
            t=0
            for k in range(j,m): t+=extra(k)
            return (t,()) if t<INF else (INF,())
        best=(INF,())
        if j<m:
            s=sub(R[i],j)
            if s<INF:
                t=f(i+1,j+1); best=min(best,(s+t[0],(j,)+t[1]),key=lambda x:x[0])
            e=extra(j)
            if e<INF:
                t=f(i,j+1); 
                if e+t[0]<best[0]: best=(e+t[0],t[1])
        if R[i] in 'ويء':
            t=f(i+1,j); c=2
            if c+t[0]<best[0]: best=(c+t[0],(None,)+t[1])
        return best
    r=f(0,0); return r if r[0]<20 else None
def canon(r):
    r=re.sub(r'\(.*?\)|[^\u0621-\u064a/]','',r or ''); out=[]
    b=r.split('/')
    for k,x in enumerate(b):
        if k and len(x)==1: x=b[0][:-1]+x
        x=x.translate(HZ).replace('ا','ء').replace('ى','ي').replace('آ','ء')
        if len(x)==2: out+=[x+x[1],x+'و',x+'ي','و'+x]
        elif len(x)==5 and x[3] in 'وي': out.append(x[:3]+x[4])
        elif 3<=len(x)<=5: out.append(x)
    return out
show=lambda r: r.replace('ء','أ')
# outside evidence: Arramooz, Arabic WordNet
AR=defaultdict(collections.Counter)
d=sqlite3.connect(SRC+'/arramooz/data/arabicdictionary.sqlite')
for t in('nouns','verbs'):
    for w,r in d.execute(f"select unvocalized,root from {t} where root<>''"):
        for x in canon(r): AR[norm(w)][x]+=1
# lexicon roots
LEX=set(); WT=collections.Counter()
for f in ['lisan-al-arab','sihah','maqayis','al-qamus-al-muhit','taj-al-arus','mukhtar-al-sihah']:
    z=zipfile.ZipFile(f'{DICTS}/{f}.zip'); idx=next(z.read(n) for n in z.namelist() if n.endswith('.idx')); i=0
    while i<len(idx):
        j=idx.index(b'\0',i); w=marks.sub('',idx[i:j].decode()); sz=struct.unpack('>I',idx[j+5:j+9])[0]; i=j+9
        if w.startswith('ال') and len(w)>4: continue
        w=w.translate(HZ).replace('آ','ء').replace('ى','ي')
        if len(w)==2:w+=w[1]
        if 3<=len(w)<=5 and re.fullmatch('[ء-ي]+',w):
            LEX.add(w)
            if f!='maqayis': WT[re.sub('[اوي]$','ي',w)]+=sz
LEXW=lambda r: r in LEX or (r[-1] in 'وي' and (r[:-1]+'ا' in LEX or r[:-1]+{'و':'ي','ي':'و'}[r[-1]] in LEX))
ROOTS={r for r in LEX if 'ا' not in r}|{r for v in ST.values() for s in v for r in canon(s[3]) if LEXW(r)}
LEM={}
TPL='فعل فاعل فعال فعول فعيل فعلل افعل تفعل تفاعل انفعل افتعل استفعل فوعل تفعيل افعال انفعال افتعال افعلال استفعال مفعول مفعل مفاعل مفاعيل منفعل مفتعل مستفعل متفعل متفاعل مفعال فعلان فعائل فواعل فعاليل افاعل افاعيل يفتعل يستفعل ينفعل يتفعل يتفاعل اتفعل نفتعل تفتعل تنفعل تستفعل نستفعل فاعول فعاله تفعله فعله تفعال'.split()
def shape(t,Q=False):
    o=[]
    for T in TPL:
        if len(T)!=len(t) or T in('فعل','فعلل') and not Q: continue
        r=''
        for a,b in zip(T,t):
            if a in 'فعل': r+=b
            elif a!=b: break
        else:
            r=r.replace('ا','ء')
            if len(r) in (3,4) and r in ROOTS: o.append(r)
    return o
IRR={}
for l in '''اسم سمو وسم|أحد أحد وحد|إحدى أحد وحد|نبي نبأ نبو|نبوة نبأ نبو|ملاك ملك لأك ألك|ملك ملك|مدينة مدن دين|ماء موه|شاة شوه|فم فوه|فو فوه|ابن بنو بني|ابنة بنو بني|بنت بنو بني|بنو بنو بني|أب أبو|أخ أخو|أخت أخو|حم حمو|يد يدي|دم دمو دمي|سنة سنو سنه|لغة لغو|شفة شفه|كرة كرو|أمة أمم أمو|امرؤ مرأ|امرأة مرأ|مرأة مرأ|مرء مرأ|الله أله|إله أله|إنسان أنس نسي|ناس أنس نوس|ذرية ذرر ذرأ|برية برأ|تقوى وقي|تقي وقي|تقاة وقي|تترى وتر|تراث ورث|تجاه وجه|تهمة وهم|تخمة وخم|تكلان وكل|تؤدة وأد|أرى رأي|رأى رأي|ارتأى رأي|مرآة رأي|مرئي رأي|ليس ليس|عفريت عفر|شاطئ شطأ|آل أول أهل|أول أول وأل|آن أون|الآن أون|ست سدس|سيد سود|ميت موت|هين هون|جيد جود|طاغوت طغي طغو|تابوت توب تبت|شيء شيأ|شاء شيأ|جاء جيأ|ساء سوأ|ناء نوأ|باء بوأ|ضوء ضوأ|سوء سوأ|ملأ ملأ|بيئة بوأ|كلتا كلو|كلا كلو|زال زول زيل|نساء نسو|نسوة نسو|أهوج هوج|مؤونة مون مأن|كينونة كون|استطاع طوع|اسطاع طوع|أمس أمس|أشياء شيأ|أبناء بنو بني|مئة مأي|مائة مأي|آتى أتي|ابنان بنو بني|ترجمة ترجم|ترجمان ترجم|مستشفى شفي|شفاء شفي|شفى شفي|استشفى شفي|ذو ذوو|ذات ذوو|سماء سمو|عدة وعد عدد|هاتف هتف'''.split('|'):
    a=l.split(); IRR[a[0]]=[x.translate(HZ) for x in a[1:]]
FOREIGN=set('تلفزيون تلفزيوني تلفاز تلفون تليفون شاشة برلمان كمبيوتر إنترنت'.split())
def decide(voc,head,cat):
    w=flat(voc)
    u=marks.sub('',voc)
    if u in FOREIGN: return [],'f'
    if u in IRR and not (u=='ملك'): return IRR[u],'h'
    c=[r for r in canon(head) if align(r,w)]
    swap=lambda r: r[:-1]+{'و':'ي','ي':'و'}[r[-1]] if r[-1] in 'وي' else r
    c=[r if r in LEX or swap(r) not in LEX else swap(r) for r in c]
    if len(w)==3 and not set(w)&set('اوي') and w in LEX and w not in c: return [w],'s'
    if len(c)>1:
        h=re.sub(r'\(.*?\)','',head or '')
        k=[r for r in c if r in AR.get(norm(voc),())] or [r for r in c if r in LEX]
        c=k or c[:1]
        if any(a==b for a,b in zip(w,w[1:])): c=[r for r in c if r[-1]==r[-2]] or c
        c=c[:2]
    how='h'
    if not c:
        c=[r for r in AR.get(norm(voc),()) if align(r,w)]; how='a'
    if not c and re.fullmatch('[ء-ي]{3}',w) and 'ا' not in w: c=[w] if LEXW(w) else []; how='s'
    if not c and len(marks.sub('',voc))==3 and w[1:2]=='ا': 
        c=[w[0]+x+w[2] for x in 'وي' if w[0]+x+w[2] in LEX][:1]; how='s'
    if not c:
        # last resort: the word must be a regular pattern of a root the old dictionaries list
        n=norm(voc); c=sorted({r for e in ('','ي','ه','يه') if n.endswith(e) and len(n)-len(e)>2 for r in shape(n[:len(n)-len(e)] if e else n) if align(r,w)},key=lambda r:-WT[re.sub('[اوي]$','ي',r)])[:1]; how='g'
    return c,how
BY=defaultdict(set)
for r in ROOTS: BY[tuple(sorted(set(r)-set('ويء')))].add(r)
def cand(w):
    import itertools
    L=sorted(set(w)-set('اويء')); o=set()
    for k in range(1,4):
        for q in itertools.combinations(L,k): o|=BY.get(q,set())
    return [r for r in o if align(r,w)]
stat=collections.Counter(); ex=defaultdict(list)
for v in ST.values():
    for s in v:
        k=(s[4] or s[1],s[3])
        if k in LEM: continue
        c,how=decide(k[0],s[3],s[2]); LEM[k]=c; stat[how if c else 'none']+=1; ex[how if c else 'none'].append((k,c))
@lru_cache(None)
def cut(voc,r):
    # endings and middles that only drop out in the jussive or before a suffix are the less likely reading
    x=align(r,flat(voc)); 
    if not x: return 0
    p=x[1]; t=0
    if p[-1] is None: t+=1.2
    if len(p)==3 and p[1] is None and r[1] in 'وي': t+=.6
    return t

TAG=[('CONJ','عطف'),('FUT','للمستقبل'),('DET','أداة التعريف'),('PREP','حرف جر'),('EMPHATIC','لام التوكيد'),('RESULT','لام'),('SUBJUNC','لام'),('JUS','لام الأمر'),('POSS_PRON','ضمير'),('_DO','ضمير'),('_SUBJ','ضمير الفاعل'),('MASC_PL','علامة الجمع'),('FEM_PL','علامة الجمع'),('MASC_DU','علامة المثنى'),('FEM_DU','علامة المثنى'),('FEM_SG','تاء التأنيث'),('PVSUFF','ضمير الفاعل'),('IVSUFF','علامة إعراب'),('NSUFF','لاحقة'),('IV','حرف المضارعة')]
def pieces(g):
    m=re.search('<pos>(.*?)</pos>',g); o=[]
    for x in (m.group(1) if m else '').split('+'):
        if '/' not in x: continue
        a,b=x.rsplit('/',1); a=bw(a)
        if not marks.sub('',a): continue
        o.append(marks.sub('',a)+'='+next((v for k,v in TAG if k in b),''))
    return '+'.join(o)
prior=lambda r: int(round((__import__('math').log10(300+WT[re.sub('[اوي]$','ي',r)])-2.5)*100))
cats={}
cid=lambda c: cats.setdefault(c,len(cats))
roots={}; rid=lambda r: roots.setdefault(r,len(roots))
lem={}; L=[]; T=[]
for r in sorted(ROOTS): rid(r)
for k in sorted(ST):
    for un,voc,cat,head,lm,g in ST[k]:
        key=(lm or voc,head)
        if key not in lem:
            v='1' if cat[:2] in ('PV','IV','CV') else '0'
            lem[key]=len(L); L.append(f"{unicodedata.normalize('NFC',key[0])}\t{','.join(str(rid(r)) for r in LEM[key])}\t{v}")
        cs=','.join(str(int(round(cut(voc,r)*10))) for r in LEM[key]) or '0'
        T.append((k.encode(),f'{un}\t{unicodedata.normalize("NFC",voc)}\t{cid(cat)}\t{lem[key]}\t{cs}'))
T.sort(key=lambda x:x[0]); T=list(dict.fromkeys(T))
with open(OUT,'w',encoding='utf8',newline='\n') as o:
    def sec(n,l): l=list(l); o.write(f'#{n} {len(l)}\n'); o.writelines(x+'\n' for x in l)
    aff=lambda D: [f'{k}\t{u}\t{cid(c)}\t{len(re.findall("/",(re.search("<pos>(.*?)</pos>",g) or [0,""])[1]))}\t{pieces(g)}' for k,l in D.items() for u,v,c,g in l]
    sec('PRE',aff(PRE)); sec('SUF',aff(SUF))
    for n,q in (('AB',AB),('AC',AC),('BC',BC)): sec(n,sorted(f'{cats[a]} {cats[b]}' for a,b in q if a in cats and b in cats))
    sec('TOOL',(str(i) for c,i in cats.items() if c.startswith('FW')))
    sec('ROOT',(f'{r}\t{prior(r)}\t{int(r in LEX)}' for r in roots)); sec('LEM',L); sec('STEM',(k.decode()+'\t'+v for k,v in T))
print(len(roots),'roots',len(L),'lemmas',len(T),'stems',len(cats),'categories')
