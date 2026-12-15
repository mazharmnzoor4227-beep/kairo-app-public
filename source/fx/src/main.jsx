// Kairo 2.7 effects host. Each small transparent WebView loads index.html?e=<effect>&t=<theme>#<json params>
// and renders ONE libraries.dev component with its own code. Android drives it through window.FX.
import React, { Component, Suspense, lazy, useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { ThinkingOrb } from 'thinking-orbs'
import { BorderBeam } from 'border-beam'
import { BotAvatar } from 'bot-avatars'
import { Liquid } from 'liquid-gooey'
import { VoiceBeam } from 'voice-glow'
import { VoiceRing } from 'voice-ring'
import { DistortionWave } from 'distortion-waves'
const Metal = lazy(() => import('./metal.jsx'))
const Img = lazy(() => import('./img.jsx'))

const q = new URLSearchParams(location.search)
const EFFECT = q.get('e') || 'gallery'
const THEME = q.get('t') === 'light' ? 'light' : 'dark'
// 2.7: black and white only. Accent = white on dark, black on light.
export const INDIGO = THEME === 'dark' ? '#FFFFFF' : '#000000'
const GREYS = THEME === 'dark' ? ['#8A8A8A', '#BDBDBD', '#E6E6E6', '#FFFFFF'] : ['#6B6B6B', '#3D3D3D', '#1A1A1A', '#000000']
let init = {}; try { init = JSON.parse(decodeURIComponent(location.hash.slice(1) || '{}')) } catch (e) {}

function emit(type, data) { try { window.KairoFx && window.KairoFx.event(JSON.stringify({ type, data: data == null ? null : data })) } catch (e) {} }
export const level = { v: 0, s: 0 }
const lv = () => { level.s += (level.v - level.s) * 0.35; return level.s }
export function webglOk() { try { const c = document.createElement('canvas'); return !!(c.getContext('webgl2') || c.getContext('webgl')) } catch (e) { return false } }
window.addEventListener('error', e => { emit('error', String(e.message || e)); console.log('STACK', e.error && e.error.stack) })

class Guard extends Component {
  constructor(p) { super(p); this.state = { bad: false } }
  static getDerivedStateFromError() { return { bad: true } }
  componentDidCatch(e) { emit('fallback', String(e && e.message || e)) }
  render() { return this.state.bad ? this.props.fallback : this.props.children }
}

const box = { width: '100%', height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center' }
const ringFallback = (r) => <div style={{ ...box }}><div style={{ width: r, height: r, borderRadius: '50%', border: '2px solid ' + INDIGO, opacity: .7, animation: 'kfx 2.4s ease-in-out infinite' }} /></div>

const orbSize = (s) => { s = s || 20; return s >= 48 ? 64 : s >= 26 ? 32 : 20 }
function Effect(props) { return <Guard fallback={ringFallback(24)}><EffectInner {...props} /></Guard> }
function EffectInner({ e, p }) {
  const theme = THEME
  switch (e) {
    case 'orb': return <div style={box}><ThinkingOrb state={p.state || 'working'} size={orbSize(p.size)} color={INDIGO} theme={theme} paused={!!p.paused} /></div>
    case 'beam': return <div style={{ position: 'absolute', inset: (p.m ?? 10) + 'px' }}>
      <BorderBeam size={p.size || 'md'} colorVariant="mono" theme={theme} active={p.active !== false} borderRadius={p.r ?? 22} duration={p.duration || 2.8} style={{ width: '100%', height: '100%' }}>
        <div style={{ width: '100%', height: '100%', borderRadius: (p.r ?? 22) + 'px' }} /></BorderBeam></div>
    case 'glow': return <div style={{ position: 'absolute', inset: 0 }}>
      <VoiceBeam type={p.type || 'pill'} level={lv} colors={GREYS} theme={theme} style={{ width: '100%', height: '100%' }}>
        <div style={{ width: '100%', height: '100%', borderRadius: (p.r ?? 24) + 'px' }} /></VoiceBeam></div>
    case 'ring': return <div style={box}><VoiceRing size={p.size || 260} state={p.state || 'listening'} level={lv} color={INDIGO} theme={theme} /></div>
    case 'bot': return <div style={box}><BotAvatar type={p.type || 'hexagon'} state={p.state || 'default'} size={p.size || 44} color={p.color || INDIGO} theme={theme} paused={!!p.paused} /></div>
    case 'liquid': return <LiquidTabs p={p} />
    case 'wave': return <Wave p={p} />
    case 'metal': return <Guard fallback={ringFallback(p.size || 40)}><Suspense fallback={null}>{webglOk() ? <Metal p={p} theme={theme} /> : (emit('fallback', 'no webgl'), ringFallback(p.size || 40))}</Suspense></Guard>
    case 'img': return <Guard fallback={<ImgFallback p={p} />}><Suspense fallback={<ImgFallback p={p} />}>{webglOk() ? <Img p={p} theme={theme} emit={emit} /> : (emit('fallback', 'no webgl'), <ImgFallback p={p} />)}</Suspense></Guard>
    default: return <Gallery />
  }
}

function ImgFallback({ p }) {
  return <div style={{ position: 'absolute', inset: 0, borderRadius: (p.r ?? 18) + 'px', overflow: 'hidden', background: THEME === 'dark' ? '#111111' : '#EEEEEE' }}>
    {p.src ? <img src={p.src} style={{ width: '100%', height: '100%', objectFit: 'cover' }} /> : <div style={{ position: 'absolute', inset: 0, background: 'linear-gradient(110deg,transparent 30%,rgba(128,128,128,.35) 50%,transparent 70%)', backgroundSize: '200% 100%', animation: 'kfxs 1.6s linear infinite' }} />}</div>
}

function LiquidTabs({ p }) {
  const n = p.n || 3, i = p.i || 0
  const [w, setW] = useState(window.innerWidth); useEffect(() => { const f = () => setW(window.innerWidth); addEventListener('resize', f); return () => removeEventListener('resize', f) }, [])
  const tw = w / n
  return <Liquid blur={6} contrast={18} fill={THEME === 'dark' ? 'rgba(255,255,255,0.16)' : 'rgba(0,0,0,0.10)'} style={{ position: 'absolute', inset: 0 }}>
    <Liquid.Item effect="move" move={{ springiness: 0.5, trail: 0.575 }}>
      <div style={{ position: 'relative', marginTop: 2, width: tw - 4, height: 'calc(100vh - 4px)', borderRadius: 999, background: THEME === 'dark' ? '#fff' : '#000', transform: 'translateX(' + (i * tw + 2) + 'px)', transition: 'transform .45s cubic-bezier(.3,1.4,.5,1)' }} />
    </Liquid.Item></Liquid>
}

function Wave({ p }) {
  const [rev, setRev] = useState(false)
  useEffect(() => { const t = setTimeout(() => setRev(true), 60); return () => clearTimeout(t) }, [])
  return <DistortionWave revealed={rev} type={p.type || 'vertical'} palette={p.palette || 'mono'} onFinish={(r) => emit('done', r)}
    style={{ position: 'absolute', inset: 0 }} revealedContent={<div style={{ position: 'absolute', inset: 0, background: p.to || '#000000' }} />}>
    <div style={{ position: 'absolute', inset: 0, background: p.from || (THEME === 'dark' ? '#000000' : '#FFFFFF') }} /></DistortionWave>
}

function Gallery() {
  const cell = (label, el, h = 120) => <div style={{ position: 'relative', height: h, border: '1px solid #2a2a30', borderRadius: 12, margin: 8, overflow: 'hidden' }}><div style={{ position: 'absolute', left: 8, top: 6, fontSize: 11, color: '#888', zIndex: 5 }}>{label}</div>{el}</div>
  useEffect(() => { const id = setInterval(() => { level.v = 0.25 + 0.6 * Math.abs(Math.sin(performance.now() / 380)) }, 50); return () => clearInterval(id) }, [])
  return <div style={{ color: '#ddd', fontFamily: 'sans-serif' }}>
    {cell('thinking-orbs', <Effect e="orb" p={{ size: 48 }} />)}
    {cell('border-beam', <Effect e="beam" p={{ m: 18, r: 22 }} />)}
    {cell('voice-glow', <Effect e="glow" p={{}} />)}
    {cell('voice-ring', <Effect e="ring" p={{ size: 180 }} />, 200)}
    {cell('bot-avatars', <div style={{ ...box, gap: 12 }}>{['hexagon', 'clover', 'droid', 'cat'].map(t => <BotAvatar key={t} type={t} size={52} color={INDIGO} theme={THEME} />)}</div>)}
    {cell('liquid-gooey', <Effect e="liquid" p={{ n: 3, i: 1 }} />, 50)}
    {cell('metal-fx', <Effect e="metal" p={{ size: 44 }} />)}
    {cell('img-fx', <div style={{ position: 'absolute', inset: 20 }}><Effect e="img" p={{}} /></div>, 180)}
    {cell('distortion-waves', <Effect e="wave" p={{}} />, 160)}
  </div>
}

function App() {
  const [p, setP] = useState(init)
  const [paused, setPaused] = useState(false)
  useEffect(() => {
    window.FX = { set: (o) => setP(x => ({ ...x, ...o })), level: (v) => { level.v = +v || 0 }, pause: (b) => setPaused(!!b) }
    emit('ready', { webgl: webglOk() })
  }, [])
  if (paused) return null
  return <Effect e={EFFECT} p={p} />
}
const st = document.createElement('style'); st.textContent = '@keyframes kfx{0%,100%{transform:scale(.94);opacity:.5}50%{transform:scale(1.04);opacity:.9}}@keyframes kfxs{0%{background-position:200% 0}100%{background-position:-200% 0}}'
document.head.appendChild(st)
createRoot(document.getElementById('root')).render(<App />)
