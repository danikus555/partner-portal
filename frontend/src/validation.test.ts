import { isValidEmail, isValidNationalId, isValidRegistryCode } from './validation'

describe('registry code validation (same rule as the backend)', () => {
  it.each(['12345678', '12345670', '1234567', '1234567890'])('accepts %s', (code) => {
    expect(isValidRegistryCode(code)).toBe(true)
  })
  it.each(['12345678901', 'abcdefgh', '12 34', ''])('rejects %s', (code) => {
    expect(isValidRegistryCode(code)).toBe(false)
  })
})

describe('e-mail validation', () => {
  it('accepts a work e-mail and rejects junk', () => {
    expect(isValidEmail('mari@firma.ee')).toBe(true)
    expect(isValidEmail('mari@')).toBe(false)
  })
})

describe('national identifier validation (same rule as the backend)', () => {
  it('checks Estonian personal codes digit by digit', () => {
    expect(isValidNationalId('EE', '49403136526')).toBe(true)
    expect(isValidNationalId('EE', '38001085718')).toBe(true)
    // no check digit: test codes such as 11111111111 can be typed in
    expect(isValidNationalId('EE', '49403136527')).toBe(true)
    expect(isValidNationalId('EE', '11111111111')).toBe(true)
    expect(isValidNationalId('EE', '4940313652')).toBe(false)
    expect(isValidNationalId('EE', '494031365261')).toBe(false)
    expect(isValidNationalId('EE', '4940313652A')).toBe(false)
  })
  it('accepts plausible foreign identifiers with a 2-letter country', () => {
    expect(isValidNationalId('FI', '010190-123A')).toBe(true)
    expect(isValidNationalId('FIN', '010190-123A')).toBe(false)
    expect(isValidNationalId('LV', 'a b')).toBe(false)
  })
})
