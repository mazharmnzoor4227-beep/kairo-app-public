import { createRoot } from 'react-dom/client'
import { useEffect, useState } from 'react'
import { VoiceRing } from 'voice-ring'

// Kairo call centrepiece: voice-ring 0.2.0 (MIT, Jakub Antalik), the 2D-canvas "ring" aura.
// Native code drives it: KairoCall.level() is read every frame (0..1), window.kairoState(s) sets the state.
const N = window.KairoCall
let lvl = 0
function level() { try { if (N && N.level) lvl = Number(N.level()) || 0 } catch (e) {} return lvl }
function emit(t, d) { try { N && N.event(t, String(d == null ? '' : d)) } catch (e) {} }
window.onerror = function (m) { emit('error', m) }

function App() {
  const [state, setState] = useState('listening')
  const [size, setSize] = useState(Math.min(window.innerWidth, window.innerHeight))
  useEffect(() => {
    window.kairoState = (s) => setState(s)
    const r = () => setSize(Math.min(window.innerWidth, window.innerHeight))
    window.addEventListener('resize', r)
    return () => window.removeEventListener('resize', r)
  }, [])
  return <div style={{ width: '100%', height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
    <VoiceRing size={Math.max(120, Math.round(size * 0.92))} state={state} level={level} theme="dark" sensitivity={0.9} />
  </div>
}
createRoot(document.getElementById('root')).render(<App />)

// Prove pixels are drawn (the call screen switches to the native ring if not).
let checks = 0
function check() {
  checks++
  const c = document.querySelector('canvas')
  let n = -1
  try {
    if (c && c.width > 1) {
      const t = document.createElement('canvas'); t.width = 48; t.height = 48
      const x = t.getContext('2d'); x.drawImage(c, 0, 0, 48, 48)
      const d = x.getImageData(0, 0, 48, 48).data; n = 0
      for (let i = 3; i < d.length; i += 4) if (d[i] > 10) n++
    }
  } catch (e) { n = -2 }
  if (n > 20) emit('drawn', n)
  else if (checks < 8) setTimeout(check, 400)
  else emit('blank', n)
}
setTimeout(check, 600)
