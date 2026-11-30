/** Estonian business registry code: 8 digits with a modulus-11 check digit (same rule as the backend). */
export function isValidRegistryCode(value: string): boolean {
  if (!/^[0-9]{8}$/.test(value)) return false
  const digits = value.slice(0, 7).split('').map(Number)
  const weighted = (start: number) => digits.reduce((sum, d, i) => sum + d * (start + i), 0) % 11
  let check = weighted(1)
  if (check === 10) {
    check = weighted(3)
    if (check === 10) check = 0
  }
  return check === Number(value[7])
}

export function isValidEmail(value: string): boolean {
  return /^[^@\s]{1,64}@[^@\s]+\.[^@\s]{2,}$/.test(value.trim()) && value.length <= 254
}

/** Estonian personal code (isikukood): 11 digits, valid date part, modulus-11 check digit (same rule as the backend). */
export function isValidEstonianPersonalCode(value: string): boolean {
  if (!/^[1-6][0-9]{10}$/.test(value)) return false
  const month = Number(value.slice(3, 5))
  const day = Number(value.slice(5, 7))
  if (month < 1 || month > 12 || day < 1 || day > 31) return false
  const digits = value.slice(0, 10).split('').map(Number)
  const weighted = (weights: number[]) => digits.reduce((sum, d, i) => sum + d * weights[i], 0) % 11
  let check = weighted([1, 2, 3, 4, 5, 6, 7, 8, 9, 1])
  if (check === 10) {
    check = weighted([3, 4, 5, 6, 7, 8, 9, 1, 2, 3])
    if (check === 10) check = 0
  }
  return check === Number(value[10])
}

/** A national identifier as the backend accepts it: Estonian codes are checked, others need a plausible value. */
export function isValidNationalId(country: string, value: string): boolean {
  if (!/^[A-Z]{2}$/.test(country)) return false
  if (country === 'EE') return isValidEstonianPersonalCode(value)
  return /^[A-Z0-9-]{4,32}$/.test(value.toUpperCase())
}
