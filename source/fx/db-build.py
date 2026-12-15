# Builds assets/db/<slug>.html from DesignBookmark Motion single-file components (free tier, downloaded to
# /workspace/designbookmark/single). Their code is kept; small text patches turn off the demo autoplay, set labels from the
# URL hash, and report taps to Android (KairoFx bridge). Black and white: grayscale filter, light theme via data-theme.
import re, os
SRC='/workspace/designbookmark/single/'; OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../app/src/main/assets/db/')
os.makedirs(OUT, exist_ok=True)
PRE = r"""<script>(function(){var q=new URLSearchParams(location.search);window.__dark=q.get('t')!=='light';try{window.__P=JSON.parse(decodeURIComponent(location.hash.slice(1)||'{}'))}catch(e){window.__P={}}
var th=function(){document.documentElement.setAttribute('data-theme',window.__dark?'dark':'light')};th();document.addEventListener('DOMContentLoaded',th);addEventListener('load',function(){th();setTimeout(th,300)});
window.__emit=function(t,d){try{KairoFx.event(JSON.stringify({type:t,data:d==null?null:String(d)}))}catch(e){}};
var st=document.createElement('style');st.textContent='html,body{background:transparent!important}:root{--stage:transparent!important;--card:transparent!important;color-scheme:normal!important}body{filter:grayscale(1)}';document.head.appendChild(st);
window.FX={set:function(o){for(var k in o)__P[k]=o[k];window.__kfxSet&&__kfxSet(__P)},level:function(){},pause:function(){}};})();</script>"""
POST = "<script>setTimeout(function(){__emit('ready')},50)</script>"
ADAPT = {
 'step-progress': ("""<script>window.__go&&0</script>""", [
    ("const NAMES = ['Cart', 'Address', 'Payment', 'Done'];", "const NAMES = (__P.names || ['Welcome', 'Provider', 'Permissions', 'Ready']); window.__go = function (i) { go(i) }; window.__kfxSet = function (p) { if (p.i != null) go(p.i) };"),
    ("cur = i;", "cur = i; __emit('step', i);"),
    ("next.textContent = i === N - 1 ? 'Start over' : 'Next';", "next.textContent = i === N - 1 ? 'Finish' : 'Next';"),
    ("go(cur === N - 1 ? 0 : cur + 1); });", "if (cur === N - 1) { __emit('finish'); return; } go(cur + 1); });"),
 ]),
 'word-roll': ("", [("const WORDS = ['designers', 'founders', 'makers', 'teams'];", "const WORDS = (__P.words || ['coding', 'agents', 'voice', 'projects']);")]),
 'springy-input': ("", [("const ok = /^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$/.test(v);", "const ok = v.length >= 8; if (ok) __emit('submit', v);")]),
 'toggle-switch': ("", [("flip(sws[0]); sws[0].p.x = 1; sws[0].w.v = 0;", "window.__sws = sws; window.__flip = flip; (__P.on || []).forEach(function (v, i) { if (v && sws[i]) { flip(sws[i]); sws[i].p.x = 1; sws[i].w.v = 0 } }); sws.forEach(function (s, i) { s.el.addEventListener('click', function () { __emit('toggle', i + ':' + s.on) }) }); window.__kfxSet = function (p) { (p.on || []).forEach(function (v, i) { if (sws[i] && sws[i].on !== !!v) flip(sws[i]) }) };")]),
 'loading-success': ("", [("sub.addEventListener('click', () => {", "sub.addEventListener('click', () => { __emit('click');")]),
 'magnetic-button': ("", []),
 'like-burst': ("", [("like.addEventListener('click', () => { userUntil = clock + 6; toggle(); });", "like.addEventListener('click', () => { userUntil = clock + 6; toggle(); __emit('like', on); }); if (__P.on) toggle(); window.__kfxSet = function (p) { if (!!p.on !== on) toggle() };")]),
}
DOM = {  # applied after the component markup, before its script
 'toggle-switch': "var rows=__P.rows||[['Microphone','For voice input and calls'],['Notifications','When a long task finishes']];var set=document.getElementById('set');set.innerHTML=rows.map(function(r){return '<div class=\"row\"><div><b>'+r[0]+'</b><span>'+r[1]+'</span></div><button class=\"sw\" role=\"switch\" aria-checked=\"false\" aria-label=\"'+r[0]+'\"><i></i></button></div>'}).join('');",
 'springy-input': "var l=document.getElementById('flabel');if(l)l.textContent=__P.label||'API key';var e=document.getElementById('email');if(e){e.type='text';e.setAttribute('inputmode','text');e.setAttribute('autocapitalize','off')}",
 'loading-success': "var t=document.getElementById('txt');if(t)t.textContent=__P.label||'Start';var d=document.querySelector('#done b');if(d)d.textContent=__P.done||'Ready';",
 'magnetic-button': "var b=document.getElementById('lbl');if(b)b.firstChild.textContent=(__P.label||'Get started')+' ';document.getElementById('mag').addEventListener('click',function(){__emit('click')});",
 'like-burst': "var n=document.getElementById('num');if(n)n.style.display='none';",
}
for slug,(extra,pats) in ADAPT.items():
    s=open(SRC+slug+'.html').read()
    s=re.sub(r'<link[^>]*fonts\.(googleapis|gstatic)\.com[^>]*>','',s)
    s=s.replace('(function auto() {','(function auto() { if (!window.__kfxAuto) return;')
    for a,b in pats:
        assert a in s,(slug,a[:60]); s=s.replace(a,b,1)
    s=s.replace('<head>','<head>'+PRE,1)
    if slug in DOM:
        i=s.rfind('<script>'); s=s[:i]+'<script>'+DOM[slug]+'</script>'+s[i:]
    s=s.replace('</body>',POST+'</body>')
    open(OUT+slug+'.html','w').write(s)
print('db built', len(ADAPT))
