import { build } from 'esbuild'
import { writeFileSync, mkdirSync, rmSync } from 'fs'
const out = '../app/src/main/assets/fx'
rmSync(out, { recursive: true, force: true }); mkdirSync(out, { recursive: true })
await build({ entryPoints: ['src/main.jsx'], bundle: true, splitting: true, format: 'esm', minify: !process.env.DEV, outdir: out, jsx: 'automatic', target: ['chrome90'], define: { 'process.env.NODE_ENV': '"production"' }, legalComments: 'none', chunkNames: 'c-[hash]' })
writeFileSync(out + '/index.html', '<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><style>html,body,#root{margin:0;width:100%;height:100%;background:transparent;overflow:hidden;-webkit-tap-highlight-color:transparent}#root{position:relative}</style></head><body><div id="root"></div><script type="module" src="main.js"><\/script></body></html>')
console.log('fx built')
