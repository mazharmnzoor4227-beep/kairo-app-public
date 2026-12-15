import re
s=open('/workspace/lumi/app/src/main/assets/bg/intro/frost-background.html').read()
for pat in ['import(','importScripts','fetch(','new Worker','getContext','webgl2','WebGL2','Blob(','createObjectURL','customElements','requestAnimationFrame','prefers-reduced','visibilitychange','OffscreenCanvas','createImageBitmap','import.meta','localStorage','ResizeObserver','IntersectionObserver','structuredClone','replaceAll','.at(','.at(-','Object.hasOwn','WEBGL_','EXT_','OES_','KHR_','static ','??','?.','.flat(','.flatMap(','.matchAll(','Promise.allSettled','BigInt','globalThis','catch{','catch {','attachShadow','adoptedStyleSheets',':has(',':is(','dvh','backdrop-filter','color-mix','oklch','clamp(','Float16','Float32Array','DataView','atob(','TextDecoder']:
    print(repr(pat), s.count(pat))
for pat in ['.at(','.flat(','.flatMap(','replaceAll','Object.hasOwn','structuredClone','static ','??','?.','catch{','catch {']:
    for m in list(re.finditer(re.escape(pat),s))[:4]:
        print(repr(pat), m.start(), repr(s[m.start()-60:m.start()+40]))
