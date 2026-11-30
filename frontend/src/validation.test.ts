import { isValidEmail, isValidRegistryCode } from './validation'

describe('registry code validation (same rule as the backend)', () => {
  it.each(['12345678', '10137319', '10765436', '14000009'])('accepts %s', (code) => {
    expect(isValidRegistryCode(code)).toBe(true)
  })
  it.each(['12345670', '1234567', 'abcdefgh', ''])('rejects %s', (code) => {
    expect(isValidRegistryCode(code)).toBe(false)
  })
})

describe('e-mail validation', () => {
  it('accepts a work e-mail and rejects junk', () => {
    expect(isValidEmail('mari@firma.ee')).toBe(true)
    expect(isValidEmail('mari@')).toBe(false)
  })
})
