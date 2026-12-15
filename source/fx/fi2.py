import re
s=open('/workspace/lumi/app/src/main/assets/bg/intro/frost-background.html').read()
for pat in ['fetch(','Blob(','createObjectURL','getContext','OffscreenCanvas','createImageBitmap','prefers-reduced','visibilitychange','connectedCallback','REVISION','webglcontextlost','IntersectionObserver','Float16']:
    for m in list(re.finditer(re.escape(pat),s))[:6]:
        print(repr(pat), m.start(), repr(s[max(0,m.start()-160):m.start()+200])); print()
