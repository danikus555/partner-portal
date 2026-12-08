import { afterEach, describe, expect, it } from 'vitest'
import et from '../../branding/i18n/et.json'
import { setTranslations, t } from './i18n'
import { parseServiceSystems } from './config'
import { accountExample, partnerSlug } from './pages/AgreementPage'

// every source file of the UI, to find the texts given to t()
const sources = import.meta.glob(['./**/*.ts', './**/*.tsx', '!./**/*.test.*', '!./**/*.d.ts'], { query: '?raw', import: 'default', eager: true }) as Record<string, string>

function keysInCode(): string[] {
  const keys = new Set<string>()
  for (const text of Object.values(sources)) {
    for (const m of text.matchAll(/\bt\(\s*(?:'((?:[^'\\]|\\.)*)'|"([^"]*)")/g)) keys.add((m[1] ?? m[2]).replaceAll("\\'", "'"))
  }
  return [...keys]
}

describe('translations', () => {
  afterEach(() => setTranslations({}))

  it('the Estonian file has every UI text', () => {
    const missing = keysInCode().filter((k) => !(k in et))
    expect(missing).toEqual([])
  })

  it('uses only placeholders that the English text has', () => {
    const names = (s: string) => new Set([...s.matchAll(/\{(\w+)\}/g)].map((m) => m[1]))
    const broken = Object.entries(et as Record<string, string>).filter(([en, tr]) => [...names(tr)].some((n) => !names(en).has(n)))
    expect(broken).toEqual([])
  })

  it('falls back to English and fills placeholders', () => {
    setTranslations({ 'Agreement {number}': 'Leping {number}' })
    expect(t('Agreement {number}', { number: 'L-1' })).toBe('Leping L-1')
    expect(t('Not translated {x}', { x: 1 })).toBe('Not translated 1')
  })
})

describe('service accounts', () => {
  it('reads the configured systems', () => {
    expect(parseServiceSystems('ois:ÕIS, moodle:Moodle,Bad Slug:x,virosoft')).toEqual([
      { value: 'ois', label: 'ÕIS' }, { value: 'moodle', label: 'Moodle' }, { value: 'virosoft', label: 'virosoft' },
    ])
  })

  it('shows the account name the templates give', () => {
    expect(accountExample('{system}.test.{partner}@tlu.ee', { system: 'moodle', partner: partnerSlug('Virosoft OÜ') })).toBe('moodle.test.virosoft@tlu.ee')
    expect(partnerSlug('AS Tallinna Vesi')).toBe('tallinna-vesi')
    expect(partnerSlug('Tartu Ülikool')).toBe('tartu-ulikool')
    expect(partnerSlug('')).toBe('partner')
    expect(partnerSlug('DevOps 68909398 Cooperation Partners OÜ')).toBe('devops-68909398')
    expect(accountExample('{firstName}.{lastName}@tlu.ee', { firstName: 'Mari', lastName: 'Kask' })).toBe('mari.kask@tlu.ee')
    expect(accountExample('', { system: 'moodle' })).toBe('')
  })
})
