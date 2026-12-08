import { useState } from 'react'

export interface Slice { label: string; value: number }

/** Categorical slots in fixed order (validated palette); a slice keeps its slot by position in the data, not by rank. */
const SERIES = 6
const color = (i: number) => `var(--series-${(i % SERIES) + 1})`

function Tooltip({ text, x, y }: { text: string; x: number | string; y: number | string }) {
  return <div className="chart-tooltip" role="status" style={{ left: x, top: y }}>{text}</div>
}

/** Pie with a 2px surface gap between slices, a legend with values (colour is never the only cue) and hover details. */
export function PieChart({ title, slices }: { title: string; slices: Slice[] }) {
  const [hover, setHover] = useState<{ i: number; x: number; y: number }>()
  const total = slices.reduce((s, x) => s + x.value, 0)
  const r = 70
  let angle = -Math.PI / 2
  const arcs = slices.map((s, i) => {
    const sweep = total ? (2 * Math.PI * s.value) / total : 0
    const start = angle
    angle += sweep
    const [x1, y1, x2, y2] = [Math.cos(start) * r, Math.sin(start) * r, Math.cos(angle) * r, Math.sin(angle) * r]
    const d = sweep >= 2 * Math.PI - 1e-6
      ? `M ${-r} 0 A ${r} ${r} 0 1 1 ${r} 0 A ${r} ${r} 0 1 1 ${-r} 0 Z`
      : `M 0 0 L ${x1} ${y1} A ${r} ${r} 0 ${sweep > Math.PI ? 1 : 0} 1 ${x2} ${y2} Z`
    return { d, i, s }
  })
  const pct = (v: number) => (total ? Math.round((100 * v) / total) : 0)
  return (
    <figure className="chart">
      <figcaption>{title}</figcaption>
      <div className="chart-body pie">
        <svg viewBox="-75 -75 150 150" width="150" height="150" role="img" aria-label={`${title}: ${slices.map((s) => `${s.label} ${s.value}`).join(', ')}`}
          onMouseLeave={() => setHover(undefined)}>
          {arcs.map(({ d, i, s }) => (
            <path key={s.label} d={d} fill={color(i)} stroke="var(--surface)" strokeWidth={2}
              opacity={hover && hover.i !== i ? 0.55 : 1}
              onMouseMove={(e) => setHover({ i, x: e.nativeEvent.offsetX + 12, y: e.nativeEvent.offsetY + 12 })} />
          ))}
        </svg>
        <ul className="legend">
          {slices.map((s, i) => (
            <li key={s.label}><span className="swatch" style={{ background: color(i) }} />{s.label}: <strong>{s.value}</strong> ({pct(s.value)} %)</li>
          ))}
        </ul>
        {hover && <Tooltip text={`${slices[hover.i].label}: ${slices[hover.i].value} (${pct(slices[hover.i].value)} %)`} x={hover.x} y={hover.y} />}
      </div>
    </figure>
  )
}

/** One series of bars on a zero baseline, rounded tops, 2px gaps, sparse axis labels and a hover tooltip per bar. */
export function BarChart({ title, slices }: { title: string; slices: Slice[] }) {
  const [hover, setHover] = useState<number>()
  const max = Math.max(1, ...slices.map((s) => s.value))
  const w = 520, h = 160, top = 14, bottom = 20
  const slot = w / Math.max(1, slices.length)
  const barW = Math.max(2, slot - 2)
  const every = Math.max(1, Math.ceil(slices.length / 10))
  const y = (v: number) => top + (h - top - bottom) * (1 - v / max)
  return (
    <figure className="chart">
      <figcaption>{title}</figcaption>
      <div className="chart-body">
        <svg viewBox={`0 0 ${w} ${h}`} width="100%" role="img" aria-label={`${title}: ${slices.map((s) => `${s.label} ${s.value}`).join(', ')}`}
          onMouseLeave={() => setHover(undefined)} preserveAspectRatio="none" style={{ maxHeight: h }}>
          <line x1={0} x2={w} y1={y(0)} y2={y(0)} stroke="var(--border)" strokeWidth={1} />
          <line x1={0} x2={w} y1={y(max)} y2={y(max)} stroke="var(--border)" strokeWidth={0.5} strokeDasharray="3 3" />
          <text x={2} y={y(max) - 3} className="axis">{max}</text>
          {slices.map((s, i) => {
            const x = i * slot + 1
            const bh = y(0) - y(s.value)
            return (
              <g key={s.label + i} onMouseMove={() => setHover(i)}>
                {/* hit target taller than the bar */}
                <rect x={i * slot} y={top} width={slot} height={h - top - bottom} fill="transparent" />
                {s.value > 0 && <path d={`M ${x} ${y(0)} V ${y(s.value) + Math.min(4, bh)} Q ${x} ${y(s.value)} ${x + Math.min(4, barW / 2)} ${y(s.value)} H ${x + barW - Math.min(4, barW / 2)} Q ${x + barW} ${y(s.value)} ${x + barW} ${y(s.value) + Math.min(4, bh)} V ${y(0)} Z`}
                  fill={color(0)} opacity={hover !== undefined && hover !== i ? 0.55 : 1} />}
                {i % every === 0 && <text x={x + barW / 2} y={h - 6} textAnchor="middle" className="axis">{s.label}</text>}
              </g>
            )
          })}
        </svg>
        {hover !== undefined && <Tooltip text={`${slices[hover].label}: ${slices[hover].value}`} x={`${Math.min(hover * (100 / slices.length), 80)}%`} y={0} />}
      </div>
    </figure>
  )
}
