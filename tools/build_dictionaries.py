#!/usr/bin/env python3
"""Builds the downloadable StarDict packages of Bayan from openly licensed / public-domain sources.

usage: build_dictionaries.py SRC OUT
SRC must hold: muj/mujamalat.db (wizsk/mujamalat), mujamalat/ (repo), arramooz/ (repo),
wk/ (extracted Vuizur/Wiktionary-Dictionaries StarDict files), fd-dictionaries/ (repo),
wn30/wordnet (NLTK's WordNet 3.0), arb_main_wns_arb_wn-data-arb.tab (omwn/omw-data).
"""
import sys, os, re, struct, zlib, zipfile, json, hashlib, sqlite3, gzip, glob, html, unicodedata, time
from collections import defaultdict, OrderedDict

SRC, OUT = sys.argv[1], sys.argv[2]
only = set(sys.argv[3:])
esc = lambda s: html.escape(s, quote=False)

# ---------- normalisation (same rules as the app's Normalizer) ----------
AR_MAP = str.maketrans({'أ':'ا','إ':'ا','آ':'ا','ٱ':'ا','ى':'ي','ة':'ه','ؤ':'و','ئ':'ي','ـ':None})
def norm(s):
    s = unicodedata.normalize('NFKC', s).translate(AR_MAP)
    s = ''.join(c for c in unicodedata.normalize('NFD', s) if not unicodedata.combining(c))
    s = re.sub(r"[^\w\s]", ' ', s.lower()).replace('_', ' ')
    return ' '.join(s.split())
def is_ar(s): return any('\u0621' <= c <= '\u064a' for c in s)

# ---------- StarDict writer ----------
def dictzip(data):
    CH = 58315
    chunks = []; c = zlib.compressobj(9, zlib.DEFLATED, -15); out = []
    for i in range(0, len(data), CH):
        b = c.compress(data[i:i+CH]) + c.flush(zlib.Z_FULL_FLUSH); chunks.append(len(b)); out.append(b)
    out.append(c.flush(zlib.Z_FINISH))
    ra = struct.pack('<HHH', 1, CH, len(chunks)) + b''.join(struct.pack('<H', x) for x in chunks)
    extra = b'RA' + struct.pack('<H', len(ra)) + ra
    return (b'\x1f\x8b\x08\x04' + struct.pack('<I', 0) + b'\x02\x03' + struct.pack('<H', len(extra)) + extra
            + b''.join(out) + struct.pack('<II', zlib.crc32(data), len(data) & 0xffffffff))

def sd_key(b):  # StarDict order: ASCII-case-insensitive, then bytewise
    return (bytes(x + 32 if 65 <= x <= 90 else x for x in b), b)

CATALOG = []
def package(did, direction, names, desc, lic, source, color, entries, syns=()):
    """entries: iterable of (headword, html); syns: iterable of (synonym, headword)"""
    ent = [(w.strip().replace('\0', ''), h) for w, h in entries]
    ent = [(w, h) for w, h in ent if w and h and len(w.encode()) < 250]
    ent.sort(key=lambda e: sd_key(e[0].encode()))
    blob = bytearray(); idx = bytearray(); pos = defaultdict(list); seen = {}
    for i, (w, h) in enumerate(ent):
        b = h.encode()
        if b not in seen: seen[b] = len(blob); blob += b
        idx += w.encode() + b'\0' + struct.pack('>II', seen[b], len(b)); pos[w].append(i)
    heads = {(norm(w), i) for w, l in pos.items() for i in l}
    s2 = {}
    for s, w in syns:
        s = s.strip(); n = norm(s)
        if not n or len(s.encode()) >= 250: continue
        for i in pos.get(w, ()):
            if (n, i) not in heads: s2.setdefault((n, i), s)
    sl = sorted(((s.encode(), i) for (n, i), s in s2.items()), key=lambda x: (sd_key(x[0]), x[1]))
    syn = b''.join(s + b'\0' + struct.pack('>I', i) for s, i in sl)
    ifo = ["StarDict's dict ifo file", 'version=3.0.0', 'bookname=' + names[0], f'wordcount={len(ent)}']
    if sl: ifo.append(f'synwordcount={len(sl)}')
    ifo += [f'idxfilesize={len(idx)}', 'sametypesequence=h', f'description={desc[1]} License: {lic}. Source: {source}', '']
    path = f'{OUT}/{did}.zip'
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        def add(n, d, t=zipfile.ZIP_DEFLATED):
            zi = zipfile.ZipInfo(f'{did}/{did}{n}', (2026, 1, 1, 0, 0, 0)); zi.compress_type = t; z.writestr(zi, d)
        add('.ifo', '\n'.join(ifo).encode()); add('.idx', bytes(idx)); add('.dict.dz', dictzip(bytes(blob)), zipfile.ZIP_STORED)
        if sl: add('.syn', syn)
    data = open(path, 'rb').read()
    CATALOG.append(OrderedDict(id=did, direction=direction, nameAr=names[0], nameEn=names[1], descAr=desc[0], descEn=desc[1],
        license=lic, source=source, color=color, entries=len(ent), size=len(data), sha256=hashlib.sha256(data).hexdigest(), file=f'{did}.zip'))
    print(f'{did:22} entries={len(ent):7} syn={len(sl):7} raw={len(blob)/1e6:6.1f}MB zip={len(data)/1e6:5.1f}MB', flush=True)

def read_stardict(d):
    ifo = glob.glob(d + '/**/*.ifo', recursive=True)[0]; b = ifo[:-4]
    idx = open(b + '.idx', 'rb').read(); dt = gzip.open(b + '.dict.dz').read()
    ws, i = [], 0
    while i < len(idx):
        j = idx.index(b'\0', i); o, s = struct.unpack('>II', idx[j+1:j+9]); ws.append((idx[i:j].decode(), dt[o:o+s].decode('utf8', 'replace'))); i = j + 9
    sy, i = [], 0
    if os.path.exists(b + '.syn'):
        sd = open(b + '.syn', 'rb').read()
        while i < len(sd):
            j = sd.index(b'\0', i); sy.append((sd[i:j].decode(), struct.unpack('>I', sd[j+1:j+5])[0])); i = j + 5
    return ws, sy

# ---------- Buckwalter lexicon (GPL-2): lemmas, glosses and roots ----------
BW = dict(zip("'|>&<}AbptvjHxd*rzs$SDTZEg_fqklmnhwYyFNKauio~`{", 'ءآأؤإئابةتثجحخدذرزسشصضطظعغـفقكلمنهوىيًٌٍَُِّْٰٱ'))
# order above: a u i o ~ map to fatha, damma, kasra, sukun, shadda
BW.update({'F':'ً','N':'ٌ','K':'ٍ','a':'َ','u':'ُ','i':'ِ','o':'ْ','~':'ّ','`':'ٰ','{':'ٱ'})
def bw(s): return ''.join(BW.get(c, c) for c in s).replace('ٱ', 'ا')
def load_buckwalter():
    root = None; lem = None; out = OrderedDict(); w2r = []
    for line in open(f'{SRC}/mujamalat/db/ar_en_data/dictstems', encoding='utf8', errors='replace'):
        line = re.sub(r'^\d+[:-]', '', line.rstrip('\n'))
        if line.startswith(';--- '):
            t = line[5:].split(); root = bw(re.sub(r'[^\x21-\x7e]', '', t[0])) if t else None; continue
        if line.startswith(';; '): lem = re.sub(r'_\d+$', '', line[3:].strip()); lem = (lem, root); continue
        p = line.split('\t')
        if line.startswith(';') or len(p) < 4 or lem is None: continue
        un, voc, cat, gl = p[0], p[1], p[2], p[3]
        # These stems exist only with the feminine ending, which the file leaves to its suffix table.
        if cat.startswith('Nap'): un += 'p'; voc += 'ap'
        mpos = re.search(r'<pos>(.*?)</pos>', gl); g = re.sub(r'<pos>.*?</pos>', '', gl).strip()
        if cat == 'Nprop' or '_PROP' in (mpos.group(1) if mpos else ''): pos = 'proper noun'
        elif cat[:2] in ('PV', 'IV', 'CV'): pos = 'verb'
        elif cat.startswith('N'): pos = 'adjective' if mpos and '/ADJ' in mpos.group(1) else 'noun'
        else: pos = 'particle'
        e = out.setdefault(lem, dict(pos=pos, forms=[], gl=[], voc=None))
        if e['voc'] is None: e['voc'] = bw(voc)
        f = bw(un)
        if f not in e['forms']: e['forms'].append(f)
        if '_Pass' not in cat and 'Pass' not in cat:
            for x in g.split(';'):
                x = x.strip()
                one = {re.sub(a, b, x) for a, b in ((r's(?=$| \()', ''), (r'ies(?=$| \()', 'y'), (r'es(?=$| \()', ''), (r'men(?=$| \()', 'man'), (r's\)$', ')'))} | {re.sub(r's\)$', ')', x)}
                if x and x not in e['gl'] and not (pos != 'verb' and one & set(e['gl'])): e['gl'].append(x)
        pl = bw(voc)
        if pos == 'noun' and pl != e['voc'] and cat in ('Ndip', 'N', 'Nap') : e.setdefault('pl', []).append(pl)
        if root: w2r.append((f, root))
    return out, w2r

def load_word_roots(w2r):
    m = defaultdict(set)
    for w, r in w2r: m[norm(w)].add(norm(r))
    d = sqlite3.connect(f'{SRC}/arramooz/data/arabicdictionary.sqlite')
    for t in ('nouns', 'verbs'):
        for w, r in d.execute(f"select unvocalized, root from {t} where root<>''"):
            m[norm(w)].add(norm(r.replace('ء', 'ا')))
    for w, r, _ in awn_forms(): m[norm(w)].add(norm(r))
    for l in list(m): m[l].discard('')
    return m

def root_variants(r):
    v = {r}
    if len(r) >= 2 and r[-1] in 'ويا': v |= {r[:-1] + c for c in 'ويا'}
    if len(r) == 3 and r[1] in 'ويا': v |= {r[0] + c + r[2] for c in 'ويا'}
    if len(r) == 3 and r[1] == r[2]: v.add(r[:2])
    if len(r) == 2: v.add(r + r[1])
    if 'ء' in r: v |= {r.replace('ء', 'ا'), r.replace('ء', '')}
    return v

# ---------- classical Arabic dictionaries ----------
TASH = '\u064b-\u0652\u0670'
STOP = {norm(x) for x in 'قال وقال فقال يقال ويقال تقول وتقول قوله وقوله كقوله فقوله لقوله نحو أي وأنشد أنشد قالت وقالت قالوا يقول فيقول تعالى وجل الآخر الثاني والثاني الأول فالأول والآخر أحدهما والحديث الحديث حديث وحديث ومنه منه وفيه مثل ومثله كقولك وقولهم قولهم وقول قول وقيل قيل فقولهم الشاعر الراجز شعر غيره وغيره عنه عنها وسلم الله وقولك قولك زيد عمرو فقلت قلت وقلت ثعلب والمعنى معناه ومعناه الأعشى وكذلك ذلك رجل أصلان أصول الباب ويقولون يقولون قالا والثالث الثالث فيقال فقالوا فقالت لبيد وعز عنهما'.split()}
def ar_article(text, root):
    text = re.sub(r'\[\[.*?\]\]', '', text, flags=re.S).replace('[[', '').replace(']]', '')
    text = re.sub(r'\s*\(\*\)\s*', ' ', text).replace('\r', '').replace('\u200f', '')
    out = []
    r = norm(root); strong = [c for i, c in enumerate(r) if c not in 'اويء' and not (i and r[i-1] == c)]
    for line in text.split('|'):
        line = ' '.join(line.split())
        if not line: continue
        if ' ... ' in line and len(line) < 230 or line.endswith('...') and len(line) < 100:
            a = [x.strip() for x in line.split('...') if x.strip()]
            out.append('<p class="x-poem">' + ' <b>۞</b> '.join(f'<span>{esc(x)}</span>' for x in a) + '</p>'); continue
        s = esc(line)
        s = re.sub(r'(\{[^{}]{2,600}\}|﴿[^﴾]{2,900}﴾)', r'<span class="x-quran">\1</span>', s)
        s = re.sub(r'(\[[^\[\]]{2,40}?\s?:\s?[\d ،,\-–]+\])', r'<span class="x-src">\1</span>', s)
        def hw(m):
            w = m.group(2)
            it = iter(norm(w))
            if not all(c in it for c in strong): return m.group(0)
            return m.group(0) if norm(w) in STOP or len(norm(w)) < 3 or not re.search(f'[{TASH}]', w) else f'{m.group(1)}<b class="x-hw">{w}</b>:'
        s = re.sub(rf'(^|[\s.،؛])\(?([\u0621-\u064a{TASH}]{{3,24}})\)?\s?:(?=\s)', hw, s)
        out.append(f'<p>{s}</p>')
    return '<div dir="rtl" class="x-ar">' + ''.join(out) + '</div>' if out else None

def classical():
    d = sqlite3.connect(f'{SRC}/muj/mujamalat.db')
    _, w2r = load_buckwalter(); roots = load_word_roots(w2r)
    books = [
     ('lisan-al-arab','lisanularab',('لسان العرب','Lisan al-Arab'),('لابن منظور (ت 711هـ): أشهر المعاجم الموسوعية وأوسعها، مرتب على الجذور.','Ibn Manzur (d. 1311). The most famous comprehensive Arabic lexicon, arranged by root.'),'#C2410C'),
     ('sihah','mujamul_shihah',('الصحاح للجوهري','Al-Sihah'),('للجوهري (ت 393هـ): تاج اللغة وصحاح العربية، تعريفات مركزة.','Al-Jawhari (d. 1003). Concise definitions of attested classical usage.'),'#0F766E'),
     ('maqayis','maqayeesul_luga',('مقاييس اللغة','Maqayis al-Lugha'),('لابن فارس (ت 395هـ): يشرح المعنى الأصلي الذي يجمع كلمات كل جذر.','Ibn Faris (d. 1004). Explains the core meaning behind each root.'),'#7C3AED'),
     ('mufradat','mufradat_alfajul_quran',('مفردات ألفاظ القرآن','Mufradat Alfaz al-Quran'),('للراغب الأصفهاني (ت 502هـ): معاني كلمات القرآن الكريم.','Al-Raghib al-Isfahani (d. 1108). Vocabulary of the Quran.'),'#15803D')]
    for did, t, names, desc, col in books:
        ent = []; byroot = defaultdict(set)
        for w, m in d.execute(f'select word, meanings from {t}'):
            w = (w or '').strip()
            if not m or not is_ar(w): continue
            h = ar_article(m, w)
            if h: ent.append((w, h)); byroot[norm(w)].add(w)
        syn = []
        for w, rs in roots.items():
            for r in rs:
                hit = byroot.get(r) or next((byroot[v] for v in root_variants(r) if v in byroot), None)
                if hit: syn += [(w, x) for x in hit]
        package(did, 'ar-ar', names, desc, 'Public domain (classical text)', 'https://github.com/wizsk/mujamalat', col, ent, syn)

def lane():
    d = sqlite3.connect(f'{SRC}/muj/mujamalat.db')
    ent = []; syn = []; roots = {}
    for i, isr, pid, w, m in d.execute('select id,is_root,parent_id,word,meanings from lanelexcon order by id'):
        if isr: roots[i] = w; continue
        w = (w or '').replace('_', ' ').strip()
        if not w or not m: continue
        m = m.replace('&darr;', '↓').replace('&c.', 'etc.')
        parts = [x.strip() for x in re.split(r'\s*(?:_{3,}|={3,})\s*', m) if x.strip(' .')]
        out = []
        for k, x in enumerate(parts):
            if k == 0:
                x = re.sub(rf'^([\u0621-\u064a{TASH}\s]+?)(?=\s*(?:\d|&|<|\[|\(|[a-z]|:|,|‡|†))', lambda q: f'<b class="x-hw" dir="rtl">{q.group(1).strip()}</b> ', x, count=1)
            x = re.sub(r'<(?!/?(?:i|b)\b)[^>]*>', '', x) if 'x-hw' not in x else x
            x = re.sub(r'\(((?:[A-Z][A-Za-z\-áíúéḥ]{0,9}\.?|\*|,|\s|&|etc\.)+)\)', r'<span class="x-src">(\1)</span>', x)
            x = x.replace('<i>', '<i class="x-def">')
            out.append(f'<li>{x}</li>')
        rt = roots.get(pid, '')
        ent.append((w, (f'<p class="x-root" dir="rtl">{esc(rt)}</p>' if rt else '') + ('<ul class="x-l">' + ''.join(out) + '</ul>')))
    package('lane-lexicon', 'ar-en', ("معجم لين (عربي - إنجليزي)", "Lane's Lexicon"), ('إدوارد لين (1863): أكبر معجم عربي إنجليزي كلاسيكي، بشرح مفصل ومصادر.','Edward William Lane (1863). The great classical Arabic-English lexicon.'),
        'Public domain', 'https://github.com/wizsk/mujamalat', '#9F1239', ent, syn)

# ---------- Wiktionary ----------
WPOS = {'adj':'adjective','adv':'adverb','name':'proper noun','intj':'interjection','prep':'preposition','conj':'conjunction','pron':'pronoun','num':'number','det':'determiner','abbrev':'abbreviation','prep_phrase':'phrase','punct':'punctuation'}
LAB = re.compile(r'^\(([^()]{2,90})\)\s*')
def wik_html(h):
    h = re.sub(r'<i>([^<]{1,25})</i><br>', lambda m: f'<i class="x-pos">{WPOS.get(m.group(1), m.group(1))}</i>', h).replace('</ol><br>', '</ol>')
    def li(m):
        t = m.group(1); q = LAB.match(t)
        return '<li>' + (f'<i class="x-lab">{q.group(1)}</i> {t[q.end():]}' if q else t) + '</li>'
    return re.sub(r'<li>(.*?)</li>', li, h, flags=re.S).strip()
def wik(folder, did, direction, names, desc, col):
    ws, sy = read_stardict(f'{SRC}/wk/{folder}')
    ar = direction.startswith('ar')
    def keep(s): return is_ar(s) if ar else True
    package(did, direction, names, desc, 'CC BY-SA 3.0 / GFDL', 'https://github.com/Vuizur/Wiktionary-Dictionaries', col,
        [(w, wik_html(h)) for w, h in ws if keep(w)], ((s, ws[i][0]) for s, i in sy if keep(s) and len(s) < 60))

# ---------- FreeDict ----------
def freedict(code, did, direction, names, desc, col):
    t = open(f'{SRC}/fd-dictionaries/{code}/{code}.tei', encoding='utf8').read()
    e = OrderedDict()
    for b in re.findall(r'<entry.*?</entry>', t, re.S):
        w = html.unescape(re.search(r'<orth>(.*?)</orth>', b, re.S).group(1)).strip()
        l = e.setdefault(w, [])
        for q in re.findall(r'<quote>(.*?)</quote>', b, re.S):
            q = ' '.join(html.unescape(q).split())
            if q and q not in l: l.append(q)
    rtl = direction.endswith('ar')
    f = lambda l: f'<ol class="x-tr"{" dir=rtl" if rtl else ""}>' + ''.join(f'<li>{esc(x)}</li>' for x in l) + '</ol>'
    package(did, direction, names, desc, 'GPL-2.0-or-later', 'https://github.com/freedict/fd-dictionaries', col, [(w, f(l)) for w, l in e.items() if l])

# ---------- WordNet ----------
POS = {'n':'noun','v':'verb','a':'adjective','s':'adjective','r':'adverb'}
POSF = {'noun':'n','verb':'v','adj':'a','adv':'r'}
_wn = None
def wordnet():
    global _wn
    if _wn: return _wn
    S = {}; W = f'{SRC}/wn30/wordnet'
    for f, p in POSF.items():
        for line in open(f'{W}/data.{f}', encoding='latin-1'):
            if line.startswith('  '): continue
            head, _, gloss = line.partition(' | '); a = head.split(); n = int(a[3], 16)
            words = [re.sub(r'\((?:a|p|ip)\)$', '', a[4+2*i]).replace('_', ' ') for i in range(n)]
            k = 4 + 2*n; cnt = int(a[k]); ptr = [a[k+1+4*i:k+5+4*i] for i in range(cnt)]
            ex = re.findall(r'"([^"]+)"', gloss); d = re.sub(r';?\s*"[^"]*"[^;]*', '', gloss).strip(' ;\n')
            S[(int(a[0]), p)] = (words, d, ex, ptr)
    order = {}
    for f, p in POSF.items():
        for line in open(f'{W}/index.{f}', encoding='latin-1'):
            if line.startswith('  '): continue
            a = line.split(); n = int(a[2]); order[(a[0].replace('_', ' '), p)] = [int(x) for x in a[-n:]]
    exc = []
    for f in POSF:
        for line in open(f'{W}/{f}.exc'):
            a = line.replace('_', ' ').split() if ' ' in line else []
            for b in a[1:]: exc.append((a[0], b))
    _wn = S, order, exc; return _wn
def link(w): return f'<a href="bword://{html.escape(w, quote=True)}">{esc(w)}</a>'
def wn_disp(S, order):
    disp = {}
    for (lw, p), offs in order.items():
        for o in offs:
            for w in S[(o, p)][0]:
                if w.lower() == lw: disp.setdefault(lw, w)
    return disp
def wn_en():
    S, order, exc = wordnet(); disp = wn_disp(S, order); E = defaultdict(list)
    for (lw, p) in order: E[lw].append(p)
    ent = []
    for lw, ps in E.items():
        h = []
        for p in ps:
            h.append(f'<i class="x-pos">{POS[p]}</i><ol>')
            for o in order[(lw, p)]:
                words, d, ex, ptr = S[(o, p)]
                sy = [w for w in words if w.lower() != lw]; an = []
                me = [i for i, w in enumerate(words) if w.lower() == lw]
                for sym, off, pp, st in ptr:
                    if sym == '!' and me and int(st[:2], 16) == me[0] + 1:
                        t = S.get((int(off), 'a' if pp == 's' else pp))
                        if t: an.append(t[0][int(st[2:], 16) - 1])
                h.append(f'<li><span class="x-def">{esc(d)}</span>' + ''.join(f'<q class="x-ex">{esc(x)}</q>' for x in ex)
                    + (f'<div class="x-syn">{", ".join(map(link, sy))}</div>' if sy else '') + (f'<div class="x-ant">{", ".join(map(link, an))}</div>' if an else '') + '</li>')
            h.append('</ol>')
        ent.append((disp.get(lw, lw), ''.join(h)))
    package('wordnet', 'en-en', ('وورد نت (إنجليزي - إنجليزي)', 'WordNet 3.0'), ('جامعة برينستون: تعريفات واضحة مع أمثلة ومرادفات وأضداد.','Princeton University. Clear definitions with examples, synonyms and antonyms.'),
        'WordNet License', 'https://wordnet.princeton.edu', '#1D4ED8', ent, [(a, disp.get(b, b)) for a, b in exc])

_awn = None
def awn():
    global _awn
    if _awn: return _awn
    syn = OrderedDict(); forms = []; cur = None
    for line in open(f'{SRC}/arb_main_wns_arb_wn-data-arb.tab', encoding='utf8'):
        p = line.rstrip('\n').split('\t')
        if line.startswith('#') or len(p) < 3: continue
        off, pos = p[0].split('-'); key = (int(off), 'a' if pos == 's' else pos); w = p[2].replace('_', ' ').strip()
        if p[1] == 'arb:lemma':
            if not is_ar(w): cur = None; continue
            cur = dict(w=w, root='', pl=''); syn.setdefault(key, []).append(cur)
        elif cur and p[1].endswith(':root'): cur['root'] = w; forms.append((cur['w'], w, ''))
        elif cur and p[1].endswith(':brokenplural'): cur['pl'] = w; forms.append((w, cur['root'], cur['w']))
    _awn = syn, [f for f in forms if f[1]]; return _awn
def awn_forms(): return awn()[1]
def wn_ar():
    S, order, _ = wordnet(); A, forms = awn(); disp = wn_disp(S, order)
    # English -> Arabic with definitions
    ent = []; E = defaultdict(list)
    for (lw, p) in order: E[lw].append(p)
    for lw, ps in E.items():
        h = []
        for p in ps:
            li = []
            for o in order[(lw, p)]:
                if (o, p) in A:
                    ws = list(OrderedDict.fromkeys(x['w'] for x in A[(o, p)])); d, ex = S[(o, p)][1:3]
                    li.append(f'<li><div class="x-tr" dir="rtl">{"، ".join(map(link, ws))}</div><span class="x-gl">{esc(d)}</span>' + ''.join(f'<q class="x-ex">{esc(x)}</q>' for x in ex[:2]) + '</li>')
            if li: h.append(f'<i class="x-pos">{POS[p]}</i><ol>' + ''.join(li) + '</ol>')
        if h: ent.append((disp.get(lw, lw), ''.join(h)))
    L = ('CC BY-SA 3.0', 'https://github.com/omwn/omw-data')
    package('arabic-wordnet-en-ar', 'en-ar', ('وورد نت العربي (إنجليزي - عربي)', 'Arabic WordNet (English-Arabic)'), ('ترجمة كل معنى على حدة، مع شرح المعنى بالإنجليزية ومثال.','Translates each sense separately, with its English definition and examples.'), *L, '#0369A1', ent)
    B = OrderedDict()
    for k, l in A.items():
        for x in l:
            b = B.setdefault(x['w'], dict(root='', pl='', s=[]))
            b['root'] = b['root'] or x['root']; b['pl'] = b['pl'] or x['pl']
            if k not in b['s']: b['s'].append(k)
    P = {'n':'اسم','v':'فعل','a':'صفة','s':'صفة','r':'ظرف'}
    ae = []; aa = []
    for w, b in B.items():
        meta = ''.join(f'<span class="x-meta">{t}: <b>{esc(b[k])}</b></span>' for k, t in (('root','الجذر'),('pl','الجمع')) if b[k])
        meta = f'<div dir="rtl">{meta}</div>' if meta else ''
        li = []; la = []
        for k in b['s']:
            if k in S: li.append(f'<li><i class="x-pos">{POS[k[1]]}</i> <span class="x-tr">{", ".join(map(link, S[k][0]))}</span><div class="x-gl">{esc(S[k][1])}</div></li>')
            o = [x for x in OrderedDict.fromkeys(y['w'] for y in A[k]) if norm(x) != norm(w)]
            if o: la.append(f'<li><i class="x-pos">{P[k[1]]}</i> <span class="x-tr">{"، ".join(map(link, o))}</span></li>')
        if li: ae.append((w, meta + '<ol>' + ''.join(li) + '</ol>'))
        if la: aa.append((w, meta + '<ol dir="rtl">' + ''.join(OrderedDict.fromkeys(la)) + '</ol>'))
    sy = [(p, w) for p, r, w in forms if w]
    package('arabic-wordnet-ar-en', 'ar-en', ('وورد نت العربي (عربي - إنجليزي)', 'Arabic WordNet (Arabic-English)'), ('المقابل الإنجليزي لكل معنى مع تعريفه والجذر والجمع.','English equivalents for each sense, with definition, root and plural.'), *L, '#4338CA', ae, sy)
    package('arabic-synonyms', 'ar-ar', ('المرادفات العربية', 'Arabic Synonyms'), ('مرادفات الكلمات في العربية المعاصرة، مع الجذر والجمع.','Modern Arabic synonyms, with root and plural.'), *L, '#BE185D', aa, sy)

# ---------- Buckwalter ----------
def buckwalter():
    B, w2r = load_buckwalter(); ent = []; syn = []; P = {'verb':0,'noun':1,'adjective':2,'proper noun':3,'particle':4}; G = OrderedDict()
    for (lem, root), e in B.items():
        gl = [g for g in e['gl'] if not re.fullmatch(r'[\W_]*', g)]
        if not gl: continue
        hw = min(e['forms'][:3], key=lambda f: 0 if norm(f) == norm(e['voc']) else 1)
        G.setdefault(hw, []).append((e, gl, root)); syn += [(f, hw) for f in e['forms'] if f != hw]
    inv = defaultdict(dict)
    for hw, l in G.items():
        h = []
        for e, gl, root in l:
            pl = [p for p in OrderedDict.fromkeys(e.get('pl', [])) if norm(p) != norm(hw)][:3]
            h.append(f'<div class="x-e"><b class="x-hw" dir="rtl">{esc(e["voc"])}</b> <i class="x-pos">{e["pos"]}</i>'
              + (f'<span class="x-meta" dir="rtl">الجذر: <b>{esc(root)}</b></span>' if root else '') + (f'<span class="x-meta" dir="rtl">الجمع: <b>{esc("، ".join(pl))}</b></span>' if pl else '')
              + '<ol class="x-tr">' + ''.join(f'<li>{esc(g)}</li>' for g in gl) + '</ol></div>')
            if e['pos'] != 'proper noun':
                for i, g in enumerate(gl): invert(inv, g, e['voc'], e['pos'], i)
        ent.append((hw, ''.join(h)))
    package('buckwalter-ar-en', 'ar-en', ('المعجم العربي الحديث (عربي - إنجليزي)', 'Buckwalter Arabic-English'), ('معجم بكوالتر: مفردات العربية المعاصرة بالتشكيل والجذر والجمع.','Tim Buckwalter. Modern Arabic vocabulary, vocalised, with root and plural.'),
        'GPL-2.0', 'https://github.com/wizsk/mujamalat (AraMorph data)', '#B45309', ent, syn)
    ws, _ = read_stardict(f'{SRC}/wk/Arabic-English_Wiktionary_dictionary_stardict')
    for w, h in ws:
        if not is_ar(w): continue
        for pos, ol in re.findall(r'<i>([^<]+)</i><br><ol>(.*?)</ol>', h, re.S):
            if pos not in ('noun', 'verb', 'adj', 'adv', 'prep', 'conj', 'num', 'pron', 'intj'): continue
            pos = {'adj':'adjective','adv':'adverb','prep':'particle','conj':'particle','num':'noun','pron':'particle','intj':'particle'}.get(pos, pos)
            for i, g in enumerate(re.findall(r'<li>(.*?)</li>', ol, re.S)):
                for j, x in enumerate(re.split(r'[,;]', re.sub(r'\([^()]*\)', '', html.unescape(g)))[:5]): invert(inv, x, w, pos, i + j + .5)
    ent = []
    for en, t in inv.items():
        by = defaultdict(OrderedDict)
        for (n, pos), (w, sc) in sorted(t.items(), key=lambda kv: kv[1][1]): by[pos].setdefault(n, w)
        order = sorted(by, key=lambda p: min(sc for (n, q), (w, sc) in t.items() if q == p))
        h = ''.join(f'<i class="x-pos">{p}</i><div class="x-tr" dir="rtl">{"، ".join(link(w) for w in list(by[p].values())[:14])}</div>' for p in order)
        ent.append((en, h))
    package('modern-en-ar', 'en-ar', ('المعجم الحديث (إنجليزي - عربي)', 'Modern English-Arabic'), ('مفردات معاصرة بالتشكيل، مقلوبة من معجم بكوالتر وويكاموس.','Vocalised modern vocabulary, inverted from Buckwalter and Wiktionary.'),
        'GPL-2.0 (Buckwalter) / CC BY-SA 3.0 (Wiktionary)', 'https://github.com/wizsk/mujamalat, https://github.com/Vuizur/Wiktionary-Dictionaries', '#047857', ent)
def invert(inv, g, w, pos, rank):
    g = re.sub(r'\([^()]*\)', '', g).strip(' .!?"“”'); g = re.sub(r'^(?:to|a|an|the)\s+', '', g)
    g = re.sub(r'^(?:be|become)\s+(?=\w+$)', '', g) if pos == 'verb' and False else g
    if not g or is_ar(g) or len(g.split()) > 3 or not re.fullmatch(r"[A-Za-z][A-Za-z '\-]*", g): return
    n = (norm(w), pos); t = inv[g if g[0].isupper() and g[1:].islower() and g in ('I',) else g[0] + g[1:]]
    old = t.get(n)
    # vocalised spellings win, better rank wins, agreement between sources adds weight
    if old: w2 = w if len(w) > len(old[0]) else old[0]; t[n] = (w2, min(old[1], rank) - 1)
    else: t[n] = (w, rank)

jobs = OrderedDict([
 ('classical', classical), ('syn', wn_ar),
 ('wik-ar', lambda: wik('Arabic-English_Wiktionary_dictionary_stardict','wiktionary-ar-en','ar-en',('ويكاموس (عربي - إنجليزي)','Wiktionary Arabic-English'),('معانٍ مرتبة مع تصريفات الأفعال والأسماء في البحث.','Ordered senses; inflected forms are searchable.'),'#0E7490')),
 ('wik-arz', lambda: wik('Egyptian_Arabic-English_Wiktionary_dictionary_stardict','wiktionary-arz-en','ar-en',('ويكاموس المصري (عامية - إنجليزي)','Wiktionary Egyptian Arabic-English'),('كلمات من العامية المصرية ومعناها بالإنجليزية.','Egyptian Arabic words in English.'),'#A16207')),
 ('buckwalter', buckwalter), ('lane', lane),
 ('fd-ar', lambda: freedict('ara-eng','freedict-ar-en','ar-en',('فري ديكت (عربي - إنجليزي)','FreeDict Arabic-English'),('ترجمة مباشرة سريعة من مشروع Arabeyes.','Quick direct translations from Arabeyes.'),'#64748B')),
 ('fd-en', lambda: freedict('eng-ara','freedict-en-ar','en-ar',('فري ديكت (إنجليزي - عربي)','FreeDict English-Arabic'),('ترجمة مباشرة لأكثر من 87 ألف كلمة من مشروع Arabeyes.','Direct translations of 87,000 words from Arabeyes.'),'#7E22CE')),
 ('wordnet', wn_en),
 ('wik-en', lambda: wik('English-English_Wiktionary_dictionary_stardict','wiktionary-en','en-en',('ويكاموس (إنجليزي - إنجليزي)','Wiktionary English'),('أكبر قاموس إنجليزي حر: كلمات حديثة وعامية ومصطلحات.','The largest free English dictionary: modern, slang and technical words.'),'#BE123C')),
])
for k, f in jobs.items():
    if not only or k in only: f()
if not only:
    o = ['ar-ar', 'ar-en', 'en-en', 'en-ar']
    CATALOG.sort(key=lambda c: o.index(c['direction']))
    json.dump(dict(version=1, updated=time.strftime('%Y-%m-%d'), dictionaries=CATALOG), open(f'{OUT}/catalog.json', 'w', encoding='utf8'), ensure_ascii=False, indent=1)
