package com.bayan.dictionary.core

class Card(val id: String, val name: String, val color: String, val rtl: Boolean, val entries: List<Entry>)
class Entry(val word: String, val via: String?, val html: String)

class PageStyle(val dark: Boolean, val fontPercent: Int, val classicFont: Boolean, val rtlUi: Boolean, val tapWords: Boolean, val accent: String, val compact: Boolean = false)
class PageLabels(val lookup: String, val listen: String, val root: String, val copied: String)

/** The result page: one coloured card per dictionary. */
object Page {
    fun build(cards: List<Card>, s: PageStyle, l: PageLabels, notice: String = ""): String {
        val nonce = java.math.BigInteger(130, java.security.SecureRandom()).toString(32)
        val b = StringBuilder(8192)
        b.append("<!DOCTYPE html><html dir=\"${if (s.rtlUi) "rtl" else "ltr"}\" class=\"${if (s.dark) "dark" else "light"}\"><head><meta charset=\"utf-8\">")
        b.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        // Only the app's own script may run, and nothing is fetched from the network.
        b.append("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src https://${Renderer.HOST} data:; media-src https://${Renderer.HOST}; font-src https://${Renderer.HOST}; style-src 'unsafe-inline'; script-src 'nonce-$nonce'\">")
        b.append("<style>").append(CSS)
        b.append(":root{--acc:${s.accent};font-size:${16 * s.fontPercent / 100.0}px}")
        if (s.classicFont) b.append("[dir=rtl],.x-ar,.x-tr[dir=rtl]{font-family:Amiri,serif;font-size:1.13em;line-height:1.95}[dir=rtl] [dir=rtl]{font-size:1em}")
        if (s.compact) b.append("body{padding:6px 6px 60px}.card{margin-bottom:8px;border-radius:14px}")
        b.append("</style></head><body>").append(notice)
        for (c in cards) {
            b.append("<section class=\"card\" id=\"d-${c.id}\" style=\"--c:${c.color}\"><header><span class=\"dot\"></span><h2>${Renderer.esc(c.name)}</h2><span class=\"arrow\"></span></header><div class=\"art\">")
            c.entries.forEachIndexed { i, e ->
                if (i > 0) b.append("<hr>")
                val rtl = Text.hasArabic(e.word)
                b.append("<div class=\"head\"${if (rtl) " dir=\"rtl\"" else " dir=\"ltr\""}><b>${Renderer.esc(e.word)}</b>")
                if (e.via != null) b.append("<small>${Renderer.esc(e.via)}</small>")
                b.append("</div><div class=\"body\" dir=\"${if (c.rtl) "rtl" else "ltr"}\">${e.html}</div>")
            }
            b.append("</div></section>")
        }
        b.append("<div id=\"bar\"><b></b><button id=\"go\">${l.lookup}</button><button id=\"say\">${l.listen}</button></div>")
        b.append("<script nonce=\"$nonce\">var TAP=${s.tapWords},DARK=${s.dark};").append(JS).append("</script></body></html>")
        return b.toString()
    }

    fun plain(html: String) = Renderer.unescape(html.replace(Regex("<style.*?</style>", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("<li[^>]*>"), "\n• ").replace(Regex("<(br|/p|/div|/ol|/ul|q|p|div)\\b[^>]*>"), "\n").replace(Regex("<[^>]*>"), " "))
        .replace(Regex("[ \\t]+"), " ").replace(Regex(" ?\n[ \n]*"), "\n").trim()

    private val CSS = """
@font-face{font-family:Amiri;src:url(https://bayan.local/fonts/Amiri-Regular.ttf)}
@font-face{font-family:Amiri;font-weight:bold;src:url(https://bayan.local/fonts/Amiri-Bold.ttf)}
.light{--bg:#F5F3FB;--card:#fff;--ink:#1F1B2E;--mut:#6B6680;--line:#E9E5F5;--pos:#7C3AED;--posb:#F1EAFE;--def:#1E3A8A;--ex:#0F766E;--exb:#EFFAF7;--syn:#047857;--ant:#B91C1C;--phon:#B45309;--lab:#9D174D;--tr:#9A3412;--quran:#15803D;--link:#1D4ED8}
.dark{--bg:#12101C;--card:#1C1929;--ink:#ECE9F7;--mut:#A7A1BF;--line:#2E2942;--pos:#C4B5FD;--posb:#33285A;--def:#A5C8FF;--ex:#7FE3CF;--exb:#17302E;--syn:#6EE7B7;--ant:#FCA5A5;--phon:#FCD34D;--lab:#F9A8D4;--tr:#FDBA74;--quran:#86EFAC;--link:#93C5FD}
*{box-sizing:border-box}
html{background:var(--bg);color:var(--ink);-webkit-text-size-adjust:none}
body{margin:0;padding:10px 12px 90px;font-family:sans-serif;line-height:1.65;overflow-wrap:anywhere}
.card{background:var(--card);border-radius:20px;margin:0 0 14px;overflow:hidden;border:1px solid var(--line)}
.card>header{display:flex;align-items:center;padding:10px 14px;color:#fff;background:linear-gradient(100deg,var(--c),color-mix(in srgb,var(--c) 62%,#7C3AED));background-color:var(--c)}
.card h2{font-size:.95rem;margin:0;flex:1;font-weight:700}
.dot{margin-inline-end:10px;width:9px;height:9px;border-radius:9px;background:#ffffffcc}
.arrow{width:9px;height:9px;border:solid #fff;border-width:0 2px 2px 0;transform:rotate(45deg) translate(-2px,-2px);transition:transform .15s}
.shut .arrow{transform:rotate(-45deg)}.shut .art{display:none}
.art{padding:10px 16px 14px}.body{overflow-x:auto}
.head{margin:2px 0 4px}.head b{font-size:1.45rem;color:var(--c)}.dark .head b{color:color-mix(in srgb,var(--c) 45%,#fff)}
.head small{color:var(--mut);margin-inline-start:10px}
hr{border:0;border-top:1px dashed var(--line);margin:14px 0}
p{margin:.35em 0}ol,ul{margin:.3em 0;padding-inline-start:1.7em}li{margin:.35em 0}li::marker{color:var(--pos);font-weight:700}
a{color:var(--link);text-decoration:none}img{max-width:100%}table{max-width:100%}
.x-pos{display:inline-block;font-style:normal;font-size:.78em;font-weight:700;color:var(--pos);background:var(--posb);padding:.1em .7em;border-radius:99px;margin:.35em 0 .1em}
.x-def,.x-html .def{color:var(--def)}
.x-ex{display:block;color:var(--ex);background:var(--exb);border-inline-start:3px solid var(--ex);border-radius:6px;padding:.25em .7em;margin:.35em 0;quotes:none;font-size:.95em}
.x-ex::before,.x-ex::after{content:none}
.x-syn,.x-ant{margin:.25em 0;font-size:.93em}.x-syn,.x-syn a{color:var(--syn)}.x-ant,.x-ant a{color:var(--ant)}
.x-syn::before{content:"≈ ";font-weight:700}.x-ant::before{content:"≠ ";font-weight:700}
.x-phon{color:var(--phon)}.x-lab{color:var(--lab);font-size:.88em}.x-gl{color:var(--mut)}
.x-tr,.x-tr a{color:var(--tr)}.x-tr{font-size:1.06em}.x-tr li{font-weight:500}
.x-meta{display:inline-block;color:var(--mut);font-size:.85em;margin-inline-end:12px;margin-inline-start:6px}.x-meta b{color:var(--phon)}
.x-e{padding:.2em 0}.x-e+.x-e{border-top:1px dashed var(--line);margin-top:.5em;padding-top:.5em}
.x-e>.x-hw{font-size:1.2em}.x-hw{color:var(--ant)}
.x-root{display:inline-block;margin:0 0 .3em;font-weight:700;color:var(--phon);border:1px solid var(--phon);border-radius:10px;padding:0 .8em;letter-spacing:0}
.x-poem{text-align:center;color:var(--ex);background:var(--exb);border-radius:10px;padding:.35em .5em}.x-poem b{color:var(--phon);font-weight:400;padding:0 .4em}.x-poem span{display:inline-block}
.x-quran{color:var(--quran);font-weight:600}.x-src{color:var(--mut);font-size:.85em}
.x-l{list-style:none;padding:0}.x-l li{border-bottom:1px solid var(--line);padding:.35em 0}.x-l li:last-child{border:0}
.x-num>b{color:var(--pos)}.x-num2{margin:.3em 0;padding-inline-start:.8em}
.x-auto b,.x-auto strong{color:var(--ant)}.x-auto i:not([class]),.x-auto em{color:var(--ex)}.x-auto small{color:var(--mut)}.x-auto li{color:var(--def)}
.rt{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:14px 16px;margin-bottom:14px}.rt h1{margin:.1em 0;text-align:center;font-size:2.6rem;color:var(--acc);letter-spacing:0;word-spacing:.25em;line-height:1.5}.dark .rt h1{color:color-mix(in srgb,var(--acc) 45%,#fff)}
.rt .meta{text-align:center;color:var(--mut)}.rt .meta b{color:var(--ink)}.rt .chips{margin:0 0 6px}.rt .chips a.on{background:var(--acc);color:#fff;border-color:var(--acc)}.rt ol{border-top:1px dashed var(--line);margin-top:.7em;padding-top:.6em}.rt .note{color:var(--phon);text-align:center;font-size:.92em}
.rl{display:block;background:var(--card);border:1px solid var(--line);border-radius:16px;padding:8px 16px;margin-bottom:12px;color:var(--ink)}.rl b{color:var(--phon);font-size:1.15em;margin-inline-start:6px}.rl span{float:inline-end;float:left;color:var(--link)}
.none{text-align:center;padding:26px 10px;color:var(--mut)}.none b{display:block;font-size:1.3rem;color:var(--ink);margin-bottom:6px}
.chips{display:flex;flex-wrap:wrap;justify-content:center;margin-top:14px}.chips a{margin:4px;background:var(--card);border:1px solid var(--line);padding:6px 16px;border-radius:99px}
.pick{background:color-mix(in srgb,var(--acc) 35%,transparent);border-radius:4px}
#bar{position:fixed;inset-inline:12px;bottom:14px;display:none;align-items:center;background:var(--ink);color:var(--bg);border-radius:18px;padding:8px 10px 8px 16px;box-shadow:0 6px 24px #0006}
#bar b{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:1.1rem}
#bar button{margin-inline-start:8px;border:0;border-radius:12px;padding:8px 14px;font:inherit;font-weight:700;background:var(--acc);color:#fff}#bar #say{background:transparent;color:inherit}
"""

    // Single tap on a word selects it; the bar then offers to look it up or to pronounce it.
    private const val JS = """
(function(){
var bar=document.getElementById('bar'),word='';
function hide(){bar.style.display='none';var p=document.querySelector('.pick');if(p){var t=p.parentNode;t.replaceChild(document.createTextNode(p.textContent),p);t.normalize()}}
document.querySelectorAll('.card>header').forEach(function(h){h.onclick=function(){h.parentNode.classList.toggle('shut')}});
document.getElementById('go').onclick=function(){var w=word;hide();Bayan.word(w)};
document.getElementById('say').onclick=function(){Bayan.speak(word)};
document.addEventListener('click',function(e){
 if(e.target.closest('#bar,a,header'))return;hide();
 if(!TAP||String(getSelection()))return;
 var r=document.caretRangeFromPoint(e.clientX,e.clientY);if(!r||r.startContainer.nodeType!=3||!e.target.closest('.art'))return;
 var n=r.startContainer,t=n.data,i=r.startOffset,re=/[\p{L}\p{M}'’\-]/u,a=i,b=i;
 while(a>0&&re.test(t[a-1]))a--;while(b<t.length&&re.test(t[b]))b++;
 var w=t.slice(a,b).replace(/^[-'’]+|[-'’]+$/g,'');if(!w)return;
 var q=document.createRange();q.setStart(n,a);q.setEnd(n,b);var bx=q.getBoundingClientRect();
 if(e.clientX<bx.left-12||e.clientX>bx.right+12||e.clientY<bx.top-8||e.clientY>bx.bottom+8)return;
 var m=document.createElement('span');m.className='pick';q.surroundContents(m);
 word=w;bar.firstChild.textContent=w;bar.style.display='flex';
});
/* Colours chosen by a dictionary for the other background are shifted until they can be read. */
function lum(c){c=c.map(function(v){v/=255;return v<=.03928?v/12.92:Math.pow((v+.055)/1.055,2.4)});return .2126*c[0]+.7152*c[1]+.0722*c[2]}
var bg=DARK?[28,25,41]:[255,255,255],lb=lum(bg);
document.querySelectorAll('.x-html *,.x-xdxf *').forEach(function(el){
 if(/^x-/.test(el.className))return;var cs=getComputedStyle(el);
 if(DARK&&cs.backgroundColor!='rgba(0, 0, 0, 0)'&&cs.backgroundColor!='transparent')el.style.backgroundColor='transparent';
 var c=(cs.color.match(/[\d.]+/g)||[]).slice(0,3).map(Number);if(c.length<3)return;
 for(var k=0;k<12;k++){var l=lum(c),r=(Math.max(l,lb)+.05)/(Math.min(l,lb)+.05);if(r>=4.2)break;c=c.map(function(v){return DARK?v+(255-v)*.18:v*.82})}
 if(k)el.style.color='rgb('+c.map(Math.round).join(',')+')';
});
})();
"""
}
