import React, { useEffect, useRef } from 'react'
import { ImageGeneration } from 'img-fx'
// img-fx (three.js / WebGL) generation loader; reveals the real generated image when Android sends it.
export default function Img({ p, theme, emit }) {
  const ref = useRef(null)
  useEffect(() => { if (p.src && ref.current) { ref.current.triggerReveal({ hold: 'manual' }); emit('revealed', null) } }, [p.src])
  return <div style={{ position: 'absolute', inset: 0 }}>
    <ImageGeneration ref={ref} preset="pixels-organic" theme={theme} images={p.src ? [p.src] : []} autoReveal={false} borderRadius={p.r ?? 18}
      colors={theme === 'dark' ? ['#111111', '#2A2A2A', '#444444', '#6E6E6E', '#999999', '#CCCCCC', '#FFFFFF'] : ['#FFFFFF', '#E0E0E0', '#BDBDBD', '#8C8C8C', '#5E5E5E', '#2E2E2E', '#000000']} cardBg={theme === 'dark' ? '#111111' : '#EEEEEE'}>
      <div style={{ width: '100%', height: '100%', borderRadius: (p.r ?? 18) + 'px' }} />
    </ImageGeneration></div>
}
