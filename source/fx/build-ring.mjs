import { build } from 'esbuild'
import { writeFileSync, mkdirSync, rmSync, readFileSync } from 'fs'
const out = '../app/src/main/assets/ring'
rmSync(out, { recursive: true, force: true }); mkdirSync(out, { recursive: true })
const r = await build({ entryPoints: ['src/ring.jsx'], bundle: true, format: 'iife', minify: true, write: false, jsx: 'automatic', target: ['chrome80'], define: { 'process.env.NODE_ENV': '"production"' }, legalComments: 'none' })
const js = r.outputFiles[0].text
writeFileSync(out + '/index.html', '<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><style>html,body,#root{margin:0;width:100%;height:100%;background:transparent;overflow:hidden}</style></head><body><div id="root"></div><script>' + js.replace(/<\/script/g, '<\\/script') + '<\/script></body></html>')
writeFileSync(out + '/LICENSE-voice-ring.txt', readFileSync('node_modules/voice-ring/LICENSE'))
console.log('ring built', js.length)
