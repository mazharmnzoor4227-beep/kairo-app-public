import React from 'react'
import { MetalFx, MetalBadge } from 'metal-fx'
// metal-fx (WebGL; uses Paper Shaders liquidMetal, Apache-2.0). Silver metal on an indigo core: no rainbow.
export default function Metal({ p, theme }) {
  if (p.badge) return <div style={{ width: '100%', height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
    <MetalBadge theme={theme} textColor={theme === 'dark' ? '#fff' : '#000'} core={{ color: theme === 'dark' ? '#000000' : '#FFFFFF' }}>{p.badge}</MetalBadge></div>
  const s = p.size || 40
  return <div style={{ width: '100%', height: '100%', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
    <MetalFx variant="circle" preset="silver" theme={theme} paused={!!p.paused}>
      <div style={{ width: s, height: s, borderRadius: '50%', background: p.on === false ? (theme === 'dark' ? '#222222' : '#DDDDDD') : (theme === 'dark' ? '#FFFFFF' : '#000000') }} />
    </MetalFx></div>
}
